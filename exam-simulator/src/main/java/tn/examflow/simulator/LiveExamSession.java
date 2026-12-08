package tn.examflow.simulator;

import com.google.protobuf.Timestamp;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tn.examflow.session.v1.ActivityEvent;
import tn.examflow.session.v1.ActivityType;
import tn.examflow.session.v1.Join;
import tn.examflow.session.v1.LiveExamRequest;
import tn.examflow.session.v1.MonitoringServiceGrpc;
import tn.examflow.session.v1.SessionEvent;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One student's bidirectional {@code MonitoringService.LiveExam} call.
 *
 * <p>Sends {@code Join} first, then heartbeats every 5 s (and cheat bursts when
 * the plan says so). Prints tick / warning / closed. On {@code UNAVAILABLE},
 * waits 5 s and reconnects until the session is closed or the runner stops.
 */
@Component
public class LiveExamSession {

    private static final Logger log = LoggerFactory.getLogger(LiveExamSession.class);

    private static final long HEARTBEAT_SEC = 5L;
    private static final long CHEAT_SEC = 8L;
    private static final long RECONNECT_SEC = 5L;

    private final Clock clock;

    @GrpcClient("session-service")
    private MonitoringServiceGrpc.MonitoringServiceStub asyncStub;

    public LiveExamSession(Clock clock) {
        this.clock = clock;
    }

    /**
     * Blocks until the server sends {@code session_closed}, the caller cancels
     * {@code running}, or the thread is interrupted.
     */
    public void runUntilClosed(String sessionId, String studentId,
                               StudentActivityPlan plan, AtomicBoolean running)
            throws InterruptedException {

        while (running.get() && !Thread.currentThread().isInterrupted()) {
            CountDownLatch streamDone = new CountDownLatch(1);
            AtomicBoolean closedByServer = new AtomicBoolean(false);
            AtomicBoolean unavailable = new AtomicBoolean(false);
            AtomicReference<StreamObserver<LiveExamRequest>> requestRef = new AtomicReference<>();

            ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "live-exam-" + studentId);
                t.setDaemon(true);
                return t;
            });

            StreamObserver<SessionEvent> responses = new StreamObserver<>() {
                @Override
                public void onNext(SessionEvent event) {
                    printEvent(studentId, event);
                    if (event.hasSessionClosed()) {
                        closedByServer.set(true);
                        StreamObserver<LiveExamRequest> req = requestRef.get();
                        if (req != null) {
                            try {
                                req.onCompleted();
                            } catch (Exception ignored) {
                                // Stream may already be half-closed.
                            }
                        }
                    }
                }

                @Override
                public void onError(Throwable t) {
                    if (isUnavailable(t)) {
                        unavailable.set(true);
                        log.warn("[{}] LiveExam UNAVAILABLE; will reconnect in {}s",
                                studentId, RECONNECT_SEC);
                    } else {
                        log.warn("[{}] LiveExam failed: {}", studentId, t.toString());
                    }
                    streamDone.countDown();
                }

                @Override
                public void onCompleted() {
                    streamDone.countDown();
                }
            };

            StreamObserver<LiveExamRequest> requests = asyncStub.liveExam(responses);
            requestRef.set(requests);

            try {
                requests.onNext(LiveExamRequest.newBuilder()
                        .setJoin(Join.newBuilder()
                                .setSessionId(sessionId)
                                .setStudentId(studentId)
                                .build())
                        .build());

                ScheduledFuture<?> heartbeat = scheduler.scheduleAtFixedRate(
                        () -> sendActivity(requests, sessionId, studentId, plan.heartbeatType()),
                        HEARTBEAT_SEC, HEARTBEAT_SEC, TimeUnit.SECONDS);

                ScheduledFuture<?> cheat = null;
                if (plan.cheater()) {
                    cheat = scheduler.scheduleAtFixedRate(
                            () -> {
                                for (ActivityType type : plan.cheatBurstTypes()) {
                                    sendActivity(requests, sessionId, studentId, type);
                                }
                            },
                            CHEAT_SEC, CHEAT_SEC, TimeUnit.SECONDS);
                }

                while (running.get() && !closedByServer.get()) {
                    if (streamDone.await(1, TimeUnit.SECONDS)) {
                        break;
                    }
                }

                heartbeat.cancel(false);
                if (cheat != null) {
                    cheat.cancel(false);
                }
                try {
                    requests.onCompleted();
                } catch (Exception ignored) {
                    // Already completed or failed.
                }
            } finally {
                scheduler.shutdownNow();
            }

            if (closedByServer.get() || !running.get()) {
                return;
            }
            if (unavailable.get()) {
                TimeUnit.SECONDS.sleep(RECONNECT_SEC);
                continue;
            }
            // Other errors: brief pause then retry so a flaky stream still demo-survives.
            TimeUnit.SECONDS.sleep(RECONNECT_SEC);
        }
    }

    private void sendActivity(StreamObserver<LiveExamRequest> requests,
                              String sessionId, String studentId, ActivityType type) {
        try {
            Instant now = Instant.now(clock);
            requests.onNext(LiveExamRequest.newBuilder()
                    .setEvent(ActivityEvent.newBuilder()
                            .setSessionId(sessionId)
                            .setStudentId(studentId)
                            .setType(type)
                            .setOccurredAt(Timestamp.newBuilder()
                                    .setSeconds(now.getEpochSecond())
                                    .setNanos(now.getNano())
                                    .build())
                            .build())
                    .build());
        } catch (Exception e) {
            log.debug("[{}] could not send {}: {}", studentId, type, e.toString());
        }
    }

    private static void printEvent(String studentId, SessionEvent event) {
        if (event.hasTimerTick()) {
            System.out.printf("[%s] tick remainingMs=%d%n",
                    studentId, event.getTimerTick().getRemainingMs());
        } else if (event.hasWarning()) {
            System.out.printf("[%s] warning kind=%s count=%d message=%s%n",
                    studentId,
                    event.getWarning().getKind(),
                    event.getWarning().getCount(),
                    event.getWarning().getMessage());
        } else if (event.hasSessionClosed()) {
            System.out.printf("[%s] closed reason=%s%n",
                    studentId, event.getSessionClosed().getReason());
        }
        // alert / presence are teacher-side; the student LiveExam may still see
        // them depending on the broadcaster — we only print the three above.
    }

    private static boolean isUnavailable(Throwable t) {
        if (t instanceof StatusRuntimeException sre) {
            return sre.getStatus().getCode() == Status.Code.UNAVAILABLE;
        }
        Throwable cause = t.getCause();
        return cause instanceof StatusRuntimeException sre
                && sre.getStatus().getCode() == Status.Code.UNAVAILABLE;
    }
}
