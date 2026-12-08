package tn.examflow.session.v1.monitoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tn.examflow.session.v1.ActivityEvent;
import tn.examflow.session.v1.ActivityType;
import tn.examflow.session.v1.SessionEvent;
import tn.examflow.session.v1.sessions.SessionLookup;

/**
 * Presence unit tests from the plan: disconnected after 15 s, nothing during
 * startup grace, back to CONNECTED after a new heartbeat. No database.
 */
class PresenceSweeperTest {

    private static final Instant T0 = Instant.parse("2026-12-08T10:00:00Z");
    private static final String SID = "S1";
    private static final String EXAM = "E1";
    private static final String STUDENT = "S101";

    private AdjustableClock clock;
    private InMemoryPresenceStore store;
    private List<SavedAlert> savedAlerts;
    private List<Broadcast> broadcasts;
    private MonitoringProperties properties;
    private SessionLookup sessionLookup;
    private PresenceSweeper sweeper;
    private ActivityProcessor processor;

    @BeforeEach
    void setUp() {
        clock = new AdjustableClock(T0);
        store = new InMemoryPresenceStore();
        savedAlerts = new ArrayList<>();
        broadcasts = new ArrayList<>();
        properties = new MonitoringProperties();
        properties.setHeartbeatTimeout(Duration.ofSeconds(15));
        properties.setStartupGrace(Duration.ofSeconds(15));
        sessionLookup = id -> true;

        AlertStore alertStore = (sid, exam, student, kind, count, message, at) ->
                savedAlerts.add(new SavedAlert(sid, exam, student, kind, count, message, at));
        EventBroadcaster broadcaster = (key, event) ->
                broadcasts.add(new Broadcast(key, (SessionEvent) event));

        sweeper = new PresenceSweeper(store, alertStore, broadcaster, sessionLookup, properties, clock);
        processor = new ActivityProcessor(
                id -> new SessionChecker.Info(SessionChecker.Status.OPEN, EXAM, STUDENT),
                store, alertStore, new CheatPolicy(2, 4, 1), broadcaster, clock);

        store.seedConnected(SID, EXAM, STUDENT, T0);
    }

    @Test
    void disconnectedAfterFifteenSecondsWithoutHeartbeat() {
        clock.advance(Duration.ofSeconds(16)); // past grace and timeout
        sweeper.sweep();

        assertEquals("DISCONNECTED", store.stateOf(SID));
        assertTrue(broadcasts.stream().anyMatch(b ->
                SID.equals(b.key()) && b.event().hasWarning()
                        && "DISCONNECTED".equals(b.event().getWarning().getKind())));
        assertTrue(broadcasts.stream().anyMatch(b ->
                EXAM.equals(b.key()) && b.event().hasAlert()
                        && "DISCONNECTED".equals(b.event().getAlert().getKind())));
        assertTrue(broadcasts.stream().anyMatch(b ->
                EXAM.equals(b.key()) && b.event().hasPresenceChanged()
                        && "DISCONNECTED".equals(b.event().getPresenceChanged().getState())));
        assertEquals(1, savedAlerts.size());
        assertEquals("DISCONNECTED", savedAlerts.get(0).kind());
    }

    @Test
    void nothingHappensDuringStartupGrace() {
        clock.advance(Duration.ofSeconds(10)); // still inside 15 s grace
        sweeper.sweep();

        assertEquals("CONNECTED", store.stateOf(SID));
        assertTrue(broadcasts.isEmpty());
        assertTrue(savedAlerts.isEmpty());
    }

    @Test
    void skipsClosedSessionWithoutDisconnectedWarningOrAlert() {
        AlertStore alertStore = (sid, exam, student, kind, count, message, at) ->
                savedAlerts.add(new SavedAlert(sid, exam, student, kind, count, message, at));
        EventBroadcaster broadcaster = (key, event) ->
                broadcasts.add(new Broadcast(key, (SessionEvent) event));
        sweeper = new PresenceSweeper(store, alertStore, broadcaster, id -> false, properties, clock);

        clock.advance(Duration.ofSeconds(16));
        sweeper.sweep();

        assertEquals("CONNECTED", store.stateOf(SID));
        assertTrue(broadcasts.isEmpty());
        assertTrue(savedAlerts.isEmpty());
    }

    @Test
    void backToConnectedAfterNewHeartbeat() {
        clock.advance(Duration.ofSeconds(16));
        sweeper.sweep();
        assertEquals("DISCONNECTED", store.stateOf(SID));
        broadcasts.clear();
        savedAlerts.clear();

        processor.process(ActivityEvent.newBuilder()
                .setSessionId(SID).setStudentId(STUDENT)
                .setType(ActivityType.ACTIVITY_TYPE_HEARTBEAT)
                .build());

        assertEquals("CONNECTED", store.stateOf(SID));
        assertTrue(broadcasts.stream().anyMatch(b ->
                EXAM.equals(b.key()) && b.event().hasPresenceChanged()
                        && "CONNECTED".equals(b.event().getPresenceChanged().getState())));
        assertFalse(broadcasts.stream().anyMatch(b -> b.event().hasAlert()));
    }

    private record Broadcast(String key, SessionEvent event) {}

    private record SavedAlert(String sessionId, String examId, String studentId,
                              String kind, int count, String message, Instant at) {}

    private static final class AdjustableClock extends Clock {
        private Instant instant;

        AdjustableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration amount) {
            instant = instant.plus(amount);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    private static final class InMemoryPresenceStore implements PresenceStore {
        private final ConcurrentMap<String, Row> rows = new ConcurrentHashMap<>();

        void seedConnected(String sessionId, String examId, String studentId, Instant at) {
            rows.put(sessionId, new Row(sessionId, examId, studentId, "CONNECTED", at, 0, 0, 0));
        }

        String stateOf(String sessionId) {
            return rows.get(sessionId).state;
        }

        @Override
        public RecordResult record(String sessionId, String examId, String studentId,
                                   ActivityType type, Instant at) {
            Row previous = rows.get(sessionId);
            String previousState = previous == null ? null : previous.state;
            int tabs = previous == null ? 0 : previous.tabSwitches;
            int copies = previous == null ? 0 : previous.copies;
            int pastes = previous == null ? 0 : previous.pastes;
            switch (type) {
                case ACTIVITY_TYPE_TAB_HIDDEN -> tabs++;
                case ACTIVITY_TYPE_COPY -> copies++;
                case ACTIVITY_TYPE_PASTE -> pastes++;
                default -> { }
            }
            Row next = new Row(sessionId, examId, studentId, "CONNECTED", at, tabs, copies, pastes);
            rows.put(sessionId, next);
            return new RecordResult(new Counters(tabs, copies, pastes), previousState, "CONNECTED");
        }

        @Override
        public List<Snapshot> findConnectedWithLastHeartbeatBefore(Instant cutoff) {
            return rows.values().stream()
                    .filter(r -> "CONNECTED".equals(r.state))
                    .filter(r -> r.lastHeartbeatAt.isBefore(cutoff))
                    .map(r -> new Snapshot(r.sessionId, r.examId, r.studentId, r.state, r.lastHeartbeatAt))
                    .toList();
        }

        @Override
        public void markDisconnected(String sessionId) {
            Row row = rows.get(sessionId);
            if (row != null) {
                rows.put(sessionId, new Row(row.sessionId, row.examId, row.studentId,
                        "DISCONNECTED", row.lastHeartbeatAt,
                        row.tabSwitches, row.copies, row.pastes));
            }
        }

        private record Row(String sessionId, String examId, String studentId, String state,
                           Instant lastHeartbeatAt, int tabSwitches, int copies, int pastes) {}
    }
}
