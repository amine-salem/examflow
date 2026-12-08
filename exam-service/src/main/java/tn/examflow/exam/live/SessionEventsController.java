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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import tn.examflow.exam.port.DependencyUnavailable;
import tn.examflow.exam.port.SessionEvent;
import tn.examflow.exam.port.SessionPort;
import tn.examflow.exam.port.SubmissionAccess;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * The student's live stream: {@code GET /api/v1/sessions/{sid}/events}.
 *
 * <p>Originally written by Abedorahmen (plan section 9). Payload shapes corrected by Amine on
 * Day 4 to match section 6.5, and the ownership check added by Amine once the domain landed; the
 * lifecycle wiring below was already right.
 *
 * <p>The student id arrives as a query parameter rather than the {@code X-Student-Id} header
 * every other endpoint uses, because a browser cannot set headers on an {@code EventSource}
 * (decision 1, and it is written into the OpenAPI contract).
 *
 * <p>Event names and payloads come from section 6.5 and must stay JSON: the page does
 * {@code JSON.parse(e.data)} on each one.
 */
@Controller
@RequestMapping("/sessions")
@Tag(name = "sessions")
public class SessionEventsController {

    private static final Logger log = LoggerFactory.getLogger(SessionEventsController.class);

    /** How long after {@code endsAt} the stream stays open, so the last tick can arrive. */
    private static final Duration STREAM_GRACE = Duration.ofSeconds(60);

    /**
     * Floor for the emitter timeout.
     *
     * <p>Not cosmetic: {@code new SseEmitter(0L)} means "never time out" and a negative value is
     * worse, so an already-expired session must still get a short-lived stream rather than an
     * immortal or broken one. It needs to live long enough to deliver the {@code closed} event.
     */
    private static final long MIN_TIMEOUT_MS = 5_000L;

    private final SessionPort sessionPort;
    private final SubmissionAccess submissionAccess;
    private final Clock clock;

    public SessionEventsController(SessionPort sessionPort, SubmissionAccess submissionAccess,
                                   Clock clock) {
        this.sessionPort = sessionPort;
        this.submissionAccess = submissionAccess;
        this.clock = clock;
    }

    @GetMapping(value = "/{sid}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @ResponseBody
    @Operation(summary = "Stream a sitting's live events",
            description = "Server-Sent Events: `tick` once a second, plus `warning`, `closed` "
                    + "and `unavailable` (payloads in `contracts/sse-events.md`). The student "
                    + "id is a query parameter, not the `X-Student-Id` header every other "
                    + "operation uses, because a browser cannot set headers on an "
                    + "`EventSource`. A browser does not retry after a 503, so the page reads "
                    + "`Retry-After` and reconnects itself.")
    @ApiResponse(responseCode = "200", description = "The stream, text/event-stream")
    @ApiResponse(responseCode = "403", description = "NOT_SESSION_OWNER", content = {})
    @ApiResponse(responseCode = "404", description = "SESSION_NOT_FOUND", content = {})
    @ApiResponse(responseCode = "503", description = "SESSION_SERVICE_UNAVAILABLE", content = {})
    public SseEmitter streamEvents(@PathVariable String sid, @RequestParam String studentId) {

        // Ownership first, and the order is the point. This is a local indexed read that yields
        // 403 NOT_SESSION_OWNER or 404 SESSION_NOT_FOUND (section 6.2). The probe below is a
        // remote call that can yield 503. Probing first would mean an unauthorised caller
        // triggers a gRPC call, and while session-service is down a 503 would mask the 403 the
        // contract requires.
        submissionAccess.requireOwner(sid, studentId);

        // Then probe the session. Those three statuses can only be sent while the status line is
        // still open: once the first event is written the response is 200 forever. getState
        // throws SessionNotFound or DependencyUnavailable, which the advice turns into 404 or 503.
        sessionPort.getState(sid);

        // Size the emitter from the submission's own endsAt, as SubmissionAccess.endsAt
        // documents, instead of a flat four hours: Tomcat otherwise cuts the stream early, and an
        // exam-length timeout leaks a thread for hours after a student has finished.
        Instant endsAt = submissionAccess.endsAt(sid);
        long timeoutMs = Math.max(MIN_TIMEOUT_MS,
                Duration.between(Instant.now(clock), endsAt.plus(STREAM_GRACE)).toMillis());

        SseEmitter emitter = new SseEmitter(timeoutMs);

        SessionPort.Subscription subscription =
                sessionPort.watchSession(sid, new SessionPort.Listener() {

                    @Override
                    public void onEvent(SessionEvent event) {
                        try {
                            send(emitter, event, endsAt);
                        } catch (IOException e) {
                            // The browser is gone. Completing triggers onCompletion below,
                            // which cancels the gRPC stream.
                            //
                            // complete(), NOT completeWithError(e), and the difference is
                            // visible in the log. completeWithError re-dispatches the
                            // exception through the container to the exception resolvers, so
                            // it reached ApiExceptionHandler's catch-all and printed a full
                            // AsyncRequestNotUsableException stack trace at ERROR - once per
                            // student closing a tab - while trying to write a 500 body to a
                            // socket that had already gone. There is nobody left to report an
                            // error to: the debug line above is the whole truth, and
                            // onCompletion still releases the gRPC subscription either way.
                            log.debug("stream for session {} closed by the client", sid);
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
                });

        // Whatever ends the stream, stop the gRPC call behind it.
        emitter.onCompletion(subscription::close);
        emitter.onTimeout(subscription::close);
        emitter.onError(ex -> subscription.close());

        return emitter;
    }

    /**
     * Section 6.5 payloads. Alert and presence belong to the teacher stream, not this one.
     *
     * <p>An if/else chain rather than a {@code switch} over the sealed type, because type
     * patterns in {@code switch} are a preview feature on Java 17 and the stack is pinned to
     * 17. That means the compiler cannot prove this handles every {@code SessionEvent}, so the
     * final {@code else} logs anything unrecognised instead of dropping it quietly - the
     * cheapest substitute for the exhaustiveness check Java 21 would give for free.
     */
    private static void send(SseEmitter emitter, SessionEvent event, Instant endsAt)
            throws IOException {
        if (event instanceof SessionEvent.TimerTick tick) {
            // Section 6.5 wants endsAt on every tick, but session.proto's TimerTick carries only
            // remaining_ms, so the adapter can only pass null. No contract change is needed to
            // fix that: endsAt is this service's own stored value, which is exactly why section
            // 6.7 put endsAt(sid) on SubmissionAccess. Prefer the event's value if a later
            // contract adds one.
            Instant tickEndsAt = tick.endsAt() != null ? tick.endsAt() : endsAt;
            emitter.send(SseEmitter.event()
                    .name("tick")
                    .data(new Tick(tick.remainingMs(), tickEndsAt, tick.serverTime()),
                            MediaType.APPLICATION_JSON));

        } else if (event instanceof SessionEvent.Warning warning) {
            emitter.send(SseEmitter.event()
                    .name("warning")
                    .data(new Warning(warning.kind(), warning.count(), warning.message()),
                            MediaType.APPLICATION_JSON));

        } else if (event instanceof SessionEvent.Closed closed) {
            emitter.send(SseEmitter.event()
                    .name("closed")
                    .data(new Closed(closed.reason(), closed.closedAt()),
                            MediaType.APPLICATION_JSON));
            emitter.complete();

        } else if (event instanceof SessionEvent.Alert
                || event instanceof SessionEvent.PresenceChanged) {
            // Expected and ignored: these are the teacher's exam-wide events, carried by
            // ExamMonitorController (owner Raid), never by a student's own stream.

        } else {
            log.warn("unhandled SessionEvent kind {} on the student stream for session {}",
                    event.getClass().getSimpleName(), event.sessionId());
        }
    }

    private record Tick(long remainingMs, Instant endsAt, Instant serverTime) { }

    private record Warning(SessionEvent.Kind kind, int count, String message) { }

    private record Closed(SessionEvent.CloseReason reason, Instant closedAt) { }

    private record Unavailable(long retryAfterSec) { }
}
