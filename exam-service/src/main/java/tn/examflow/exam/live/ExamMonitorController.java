package tn.examflow.exam.live;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import tn.examflow.exam.exam.ExamRepository;
import tn.examflow.exam.port.DependencyUnavailable;
import tn.examflow.exam.port.ExamNotFound;
import tn.examflow.exam.port.SessionEvent;
import tn.examflow.exam.port.SessionPort;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The teacher's live stream: {@code GET /api/v1/exams/{id}/events}.
 *
 * <p>Owned by Raid (plan section 8). Relays {@code alert} and {@code presence} for every student
 * of the exam, plus a {@code : keep-alive} comment every 15 seconds (decision 15, and
 * {@code contracts/sse-events.md}).
 *
 * <p>Event names and payloads come from section 6.5 and must stay JSON: the page does
 * {@code JSON.parse(e.data)} on each one.
 */
@Controller
@RequestMapping("/exams")
@Tag(name = "exams")
public class ExamMonitorController {

    private static final Logger log = LoggerFactory.getLogger(ExamMonitorController.class);

    /** Teacher monitors can run for a whole exam sitting; two hours matches the plan. */
    private static final long TIMEOUT_MS = Duration.ofHours(2).toMillis();

    private static final long KEEP_ALIVE_SEC = 15L;

    private final SessionPort sessionPort;
    private final ExamRepository exams;

    public ExamMonitorController(SessionPort sessionPort, ExamRepository exams) {
        this.sessionPort = sessionPort;
        this.exams = exams;
    }

    @GetMapping(value = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @ResponseBody
    @Operation(summary = "Stream an exam's live monitoring events",
            description = "Server-Sent Events for the whole exam: `alert` and `presence` for "
                    + "every student sitting it, plus `unavailable`, and a `: keep-alive` "
                    + "comment every 15 seconds (payloads in `contracts/sse-events.md`). "
                    + "`tick`, `warning` and `closed` belong to a student's own session "
                    + "stream and never appear here.")
    @ApiResponse(responseCode = "200", description = "The stream, text/event-stream")
    @ApiResponse(responseCode = "404", description = "EXAM_NOT_FOUND", content = {})
    @ApiResponse(responseCode = "503", description = "SESSION_SERVICE_UNAVAILABLE", content = {})
    public SseEmitter streamExamEvents(@PathVariable UUID id) {

        // Check the exam exists BEFORE the first byte goes out. Once an event is written the
        // response is 200 forever, so this is the only moment a 404 can still be sent - and
        // contracts/errors.md requires EXAM_NOT_FOUND here. Without it a mistyped id produced a
        // silent, permanently empty 200 stream, which during a demo is indistinguishable from
        // "the monitoring is broken". An indexed existsById is cheap enough to run per connect.
        if (!exams.existsById(id)) {
            throw new ExamNotFound(id);
        }

        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);

        // The subscription is created last but referenced by the cleanup registered first, so it
        // has to travel through a holder. See the comment above the watchExam call below.
        AtomicReference<SessionPort.Subscription> subscription = new AtomicReference<>();

        ScheduledExecutorService keepAlive = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "exam-monitor-keepalive-" + id);
            t.setDaemon(true);
            return t;
        });
        ScheduledFuture<?> keepAliveFuture = keepAlive.scheduleAtFixedRate(() -> {
            try {
                // Leading space so the wire form is ": keep-alive" (contracts/sse-events.md).
                emitter.send(SseEmitter.event().comment(" keep-alive"));
            } catch (Exception e) {
                // complete(), not completeWithError(): a dead client surfaces here as an
                // IOException, and completeWithError re-dispatches it through the container to
                // the exception resolvers, where it is logged as an unhandled 500.
                emitter.complete();
            }
        }, KEEP_ALIVE_SEC, KEEP_ALIVE_SEC, TimeUnit.SECONDS);

        AtomicBoolean cleaned = new AtomicBoolean();
        Runnable cleanup = () -> {
            if (cleaned.compareAndSet(false, true)) {
                keepAliveFuture.cancel(false);
                keepAlive.shutdown();
                SessionPort.Subscription open = subscription.get();
                if (open != null) {
                    open.close();
                }
            }
        };

        // Register the callbacks BEFORE opening the gRPC stream. If the listener completes
        // synchronously - which it does when session-service is already down - then
        // ResponseBodyEmitter.initialize takes its already-complete branch and never invokes a
        // callback registered afterwards. The old order therefore leaked the gRPC subscription
        // and a daemon thread on every such connection.
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());

        subscription.set(
                sessionPort.watchExam(id.toString(), new SessionPort.Listener() {

                    @Override
                    public void onEvent(SessionEvent event) {
                        try {
                            send(emitter, event);
                        } catch (IOException e) {
                            // The browser is gone. Completing triggers onCompletion below,
                            // which cancels the gRPC stream and the keep-alive.
                            log.debug("stream for exam {} closed by the client", id);
                            // complete(), not completeWithError() - see the keep-alive above.
                            emitter.complete();
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        // Section 6.5: after the stream is open a failure cannot change the
                        // status code, so it is reported as an 'unavailable' event and the
                        // stream ends. The page reconnects on its own.
                        long retryAfterSec = error instanceof DependencyUnavailable unavailable
                                ? unavailable.retryAfterSeconds()
                                : DependencyUnavailable.DEFAULT_RETRY_AFTER.toSeconds();
                        try {
                            emitter.send(SseEmitter.event()
                                    .name("unavailable")
                                    .data(new Unavailable(retryAfterSec), MediaType.APPLICATION_JSON));
                        } catch (Exception ignored) {
                            // Connection already gone; nothing useful left to say.
                        }
                        // complete(), not completeWithError(): the response is already 200 and
                        // the page has been told what to do.
                        emitter.complete();
                    }

                    @Override
                    public void onCompleted() {
                        emitter.complete();
                    }
                }));

        // A listener that failed synchronously already ran cleanup through onError above, so the
        // subscription it just stored is closed here rather than left dangling.
        if (cleaned.get()) {
            SessionPort.Subscription open = subscription.getAndSet(null);
            if (open != null) {
                open.close();
            }
        }

        return emitter;
    }

    /**
     * Section 6.5 payloads. Tick, warning and closed belong to the student stream, not this one.
     *
     * <p>An if/else chain rather than a {@code switch} over the sealed type, because type
     * patterns in {@code switch} are a preview feature on Java 17 and the stack is pinned to
     * 17. That means the compiler cannot prove this handles every {@code SessionEvent}, so the
     * final {@code else} logs anything unrecognised instead of dropping it quietly - the
     * cheapest substitute for the exhaustiveness check Java 21 would give for free.
     */
    private static void send(SseEmitter emitter, SessionEvent event) throws IOException {
        if (event instanceof SessionEvent.Alert alert) {
            emitter.send(SseEmitter.event()
                    .name("alert")
                    .data(new Alert(alert.sessionId(), alert.studentId(), alert.kind(),
                                    alert.level(), alert.serverTime()),
                            MediaType.APPLICATION_JSON));

        } else if (event instanceof SessionEvent.PresenceChanged presence) {
            emitter.send(SseEmitter.event()
                    .name("presence")
                    .data(new Presence(presence.sessionId(), presence.studentId(), presence.state()),
                            MediaType.APPLICATION_JSON));

        } else if (event instanceof SessionEvent.TimerTick
                || event instanceof SessionEvent.Warning
                || event instanceof SessionEvent.Closed) {
            // Expected and ignored: these are the student's own-session events, carried by
            // SessionEventsController (owner Abedorahmen), never by the exam-wide stream.

        } else {
            log.warn("unhandled SessionEvent kind {} on the teacher stream for session {}",
                    event.getClass().getSimpleName(), event.sessionId());
        }
    }

    /**
     * Wire name {@code at} is section 6.5; the port field is {@code serverTime}. The record
     * component is named {@code at} so Jackson writes the contract field without a rename.
     */
    private record Alert(String sessionId, String studentId, SessionEvent.Kind kind,
                         SessionEvent.Level level, Instant at) { }

    private record Presence(String sessionId, String studentId, SessionEvent.PresenceState state) { }

    private record Unavailable(long retryAfterSec) { }
}
