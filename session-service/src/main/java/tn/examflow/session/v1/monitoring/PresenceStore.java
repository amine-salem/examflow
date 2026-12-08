package tn.examflow.session.v1.monitoring;

import java.time.Instant;
import java.util.List;
import tn.examflow.session.v1.ActivityType;

public interface PresenceStore {

    record Counters(int tabSwitches, int copies, int pastes) {}

    /**
     * @param previousState state before this write ({@code null} on first insert)
     */
    record RecordResult(Counters counters, String previousState, String newState) {

        public boolean reconnected() {
            return "DISCONNECTED".equals(previousState) && "CONNECTED".equals(newState);
        }
    }

    record Snapshot(String sessionId, String examId, String studentId,
                    String state, Instant lastHeartbeatAt) {}

    // Records one event and returns the totals so far for this session
    RecordResult record(String sessionId, String examId, String studentId,
                        ActivityType type, Instant at);

    /** CONNECTED rows whose last heartbeat is strictly before {@code cutoff}. */
    List<Snapshot> findConnectedWithLastHeartbeatBefore(Instant cutoff);

    void markDisconnected(String sessionId);
}
