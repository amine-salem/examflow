package tn.examflow.session.v1.monitoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tn.examflow.session.v1.ActivityEvent;
import tn.examflow.session.v1.ActivitySummary;
import tn.examflow.session.v1.ActivityType;
import tn.examflow.session.v1.Join;
import tn.examflow.session.v1.LiveExamRequest;
import tn.examflow.session.v1.MonitoringServiceGrpc;
import tn.examflow.session.v1.SessionEvent;

/**
 * In-process gRPC integration of the monitoring stack (no network, no MongoDB).
 *
 * <p>Real: {@link CheatPolicy}, {@link ActivityProcessor}, {@link EventBroadcasterImpl},
 * {@link MonitoringServiceImpl}. Fake: {@link SessionChecker}, {@link PresenceStore},
 * {@link AlertStore}.
 */
class MonitoringServiceIntegrationTest {

    private static final String OPEN_SESSION = "sess-open";
    private static final String CLOSED_SESSION = "sess-closed";
    private static final String EXAM_ID = "exam-1";
    private static final String STUDENT_ID = "student-1";
    private static final String OTHER_STUDENT = "student-other";

    private Server server;
    private ManagedChannel channel;
    private MonitoringServiceGrpc.MonitoringServiceStub stub;

    @BeforeEach
    void setUp() throws IOException {
        FakeSessionChecker sessions = new FakeSessionChecker();
        sessions.put(OPEN_SESSION,
                new SessionChecker.Info(SessionChecker.Status.OPEN, EXAM_ID, STUDENT_ID));
        sessions.put(CLOSED_SESSION,
                new SessionChecker.Info(SessionChecker.Status.CLOSED, EXAM_ID, STUDENT_ID));

        EventBroadcasterImpl broadcaster = new EventBroadcasterImpl();
        CheatPolicy policy = new CheatPolicy(2, 4, 1);
        Clock clock = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneOffset.UTC);
        ActivityProcessor processor = new ActivityProcessor(
                sessions, new FakePresenceStore(), new FakeAlertStore(),
                policy, broadcaster, clock);
        MonitoringServiceImpl service = new MonitoringServiceImpl(processor, broadcaster);

        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name)
                .directExecutor()
                .addService(service)
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        stub = MonitoringServiceGrpc.newStub(channel);
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        if (channel != null) {
            channel.shutdownNow();
            channel.awaitTermination(5, TimeUnit.SECONDS);
        }
        if (server != null) {
            server.shutdownNow();
            server.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void sendActivityEvents_openSession_returnsSummary() throws Exception {
        ActivitySummary summary = sendEventsAndAwaitSummary(List.of(
                activity(OPEN_SESSION, STUDENT_ID, ActivityType.ACTIVITY_TYPE_HEARTBEAT)));

        assertEquals(1, summary.getEventsReceived());
        assertEquals(0, summary.getWarningsRaised());
        assertEquals(0, summary.getAlertsRaised());
    }

    @Test
    void sendActivityEvents_closedSession_failedPrecondition() throws Exception {
        Status status = sendEventsAndAwaitError(List.of(
                activity(CLOSED_SESSION, STUDENT_ID, ActivityType.ACTIVITY_TYPE_HEARTBEAT)));

        assertEquals(Status.Code.FAILED_PRECONDITION, status.getCode());
    }

    @Test
    void sendActivityEvents_wrongStudent_permissionDenied() throws Exception {
        Status status = sendEventsAndAwaitError(List.of(
                activity(OPEN_SESSION, OTHER_STUDENT, ActivityType.ACTIVITY_TYPE_HEARTBEAT)));

        assertEquals(Status.Code.PERMISSION_DENIED, status.getCode());
    }

    @Test
    void liveExam_twoTabHidden_receivesWarning() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        List<SessionEvent> received = new ArrayList<>();
        AtomicReference<Throwable> error = new AtomicReference<>();

        StreamObserver<LiveExamRequest> requests = stub.liveExam(new StreamObserver<>() {
            @Override
            public void onNext(SessionEvent value) {
                received.add(value);
            }

            @Override
            public void onError(Throwable t) {
                error.set(t);
                done.countDown();
            }

            @Override
            public void onCompleted() {
                done.countDown();
            }
        });

        requests.onNext(LiveExamRequest.newBuilder()
                .setJoin(Join.newBuilder()
                        .setSessionId(OPEN_SESSION)
                        .setStudentId(STUDENT_ID)
                        .build())
                .build());
        requests.onNext(LiveExamRequest.newBuilder()
                .setEvent(activity(OPEN_SESSION, STUDENT_ID, ActivityType.ACTIVITY_TYPE_TAB_HIDDEN))
                .build());
        requests.onNext(LiveExamRequest.newBuilder()
                .setEvent(activity(OPEN_SESSION, STUDENT_ID, ActivityType.ACTIVITY_TYPE_TAB_HIDDEN))
                .build());
        requests.onCompleted();

        assertTrue(done.await(5, TimeUnit.SECONDS), "LiveExam did not complete");
        assertEquals(null, error.get());
        assertTrue(received.stream().anyMatch(SessionEvent::hasWarning),
                "expected a Warning on the LiveExam stream, got: " + received);
    }

    private ActivitySummary sendEventsAndAwaitSummary(List<ActivityEvent> events)
            throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<ActivitySummary> summary = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();

        StreamObserver<ActivityEvent> requests = stub.sendActivityEvents(new StreamObserver<>() {
            @Override
            public void onNext(ActivitySummary value) {
                summary.set(value);
            }

            @Override
            public void onError(Throwable t) {
                error.set(t);
                done.countDown();
            }

            @Override
            public void onCompleted() {
                done.countDown();
            }
        });

        for (ActivityEvent event : events) {
            requests.onNext(event);
        }
        requests.onCompleted();

        assertTrue(done.await(5, TimeUnit.SECONDS), "SendActivityEvents did not complete");
        if (error.get() != null) {
            throw new AssertionError("unexpected error", error.get());
        }
        return summary.get();
    }

    private Status sendEventsAndAwaitError(List<ActivityEvent> events) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> error = new AtomicReference<>();

        StreamObserver<ActivityEvent> requests = stub.sendActivityEvents(new StreamObserver<>() {
            @Override
            public void onNext(ActivitySummary value) { }

            @Override
            public void onError(Throwable t) {
                error.set(t);
                done.countDown();
            }

            @Override
            public void onCompleted() {
                done.countDown();
            }
        });

        for (ActivityEvent event : events) {
            requests.onNext(event);
        }
        requests.onCompleted();

        assertTrue(done.await(5, TimeUnit.SECONDS), "SendActivityEvents did not finish");
        Throwable t = error.get();
        assertTrue(t instanceof StatusRuntimeException, "expected StatusRuntimeException, got " + t);
        return ((StatusRuntimeException) t).getStatus();
    }

    private static ActivityEvent activity(String sessionId, String studentId, ActivityType type) {
        return ActivityEvent.newBuilder()
                .setSessionId(sessionId)
                .setStudentId(studentId)
                .setType(type)
                .build();
    }

    private static final class FakeSessionChecker implements SessionChecker {
        private final Map<String, Info> byId = new ConcurrentHashMap<>();

        void put(String sessionId, Info info) {
            byId.put(sessionId, info);
        }

        @Override
        public Info check(String sessionId) {
            return byId.getOrDefault(sessionId,
                    new Info(SessionChecker.Status.UNKNOWN, null, null));
        }
    }

    private static final class FakePresenceStore implements PresenceStore {
        private int tabs;
        private int copies;
        private int pastes;

        @Override
        public RecordResult record(String sessionId, String examId, String studentId,
                                   ActivityType type, Instant at) {
            switch (type) {
                case ACTIVITY_TYPE_TAB_HIDDEN -> tabs++;
                case ACTIVITY_TYPE_COPY -> copies++;
                case ACTIVITY_TYPE_PASTE -> pastes++;
                default -> { }
            }
            return new RecordResult(new Counters(tabs, copies, pastes), null, "CONNECTED");
        }

        @Override
        public List<Snapshot> findConnectedWithLastHeartbeatBefore(Instant cutoff) {
            return List.of();
        }

        @Override
        public void markDisconnected(String sessionId) { }
    }

    private static final class FakeAlertStore implements AlertStore {
        @Override
        public void save(String sessionId, String examId, String studentId,
                         String kind, int count, String message, Instant at) { }
    }
}
