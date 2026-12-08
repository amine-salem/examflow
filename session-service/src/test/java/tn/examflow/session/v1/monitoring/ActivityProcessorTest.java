package tn.examflow.session.v1.monitoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tn.examflow.session.v1.ActivityEvent;
import tn.examflow.session.v1.ActivityType;

class ActivityProcessorTest {

    private final List<String> keys = new ArrayList<>();
    private final EventBroadcaster broadcaster = (key, event) -> keys.add(key);
    private final AlertStore alerts = (sid, exam, student, kind, count, message, at) -> { };
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneOffset.UTC);

    private static class FakeStore implements PresenceStore {
        int tabs, copies, pastes;
        @Override
        public RecordResult record(String sid, String exam, String student, ActivityType type, Instant at) {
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

    private ActivityProcessor processor(SessionChecker.Info info) {
        return new ActivityProcessor(id -> info, new FakeStore(), alerts,
                new CheatPolicy(2, 4, 1), broadcaster, clock);
    }

    private static ActivityEvent event(ActivityType type) {
        return ActivityEvent.newBuilder()
                .setSessionId("S1").setStudentId("S101").setType(type).build();
    }

    private static final SessionChecker.Info OPEN =
            new SessionChecker.Info(SessionChecker.Status.OPEN, "E1", "S101");

    @Test
    void unknownSessionIsNotFound() {
        var p = processor(new SessionChecker.Info(SessionChecker.Status.UNKNOWN, null, null));
        var e = assertThrows(StatusRuntimeException.class,
                () -> p.process(event(ActivityType.ACTIVITY_TYPE_HEARTBEAT)));
        assertEquals(Status.Code.NOT_FOUND, e.getStatus().getCode());
    }

    @Test
    void closedSessionIsFailedPrecondition() {
        var p = processor(new SessionChecker.Info(SessionChecker.Status.CLOSED, "E1", "S101"));
        var e = assertThrows(StatusRuntimeException.class,
                () -> p.process(event(ActivityType.ACTIVITY_TYPE_HEARTBEAT)));
        assertEquals(Status.Code.FAILED_PRECONDITION, e.getStatus().getCode());
    }

    @Test
    void wrongStudentIsPermissionDenied() {
        var p = processor(new SessionChecker.Info(SessionChecker.Status.OPEN, "E1", "S999"));
        var e = assertThrows(StatusRuntimeException.class,
                () -> p.process(event(ActivityType.ACTIVITY_TYPE_HEARTBEAT)));
        assertEquals(Status.Code.PERMISSION_DENIED, e.getStatus().getCode());
    }

    @Test
    void pasteRaisesAlertForTheTeacher() {
        var r = processor(OPEN).process(event(ActivityType.ACTIVITY_TYPE_PASTE));
        assertEquals(1, r.alerts());
        assertEquals(List.of("E1"), keys);      // sent with the exam id
    }

    @Test
    void secondTabSwitchRaisesWarningForTheStudent() {
        var p = processor(OPEN);
        p.process(event(ActivityType.ACTIVITY_TYPE_TAB_HIDDEN));
        var r = p.process(event(ActivityType.ACTIVITY_TYPE_TAB_HIDDEN));
        assertEquals(1, r.warnings());
        assertEquals(List.of("S1"), keys);      // sent with the session id
    }
}
