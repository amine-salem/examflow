package tn.examflow.session.v1.monitoring;

import java.time.Instant;
import tn.examflow.session.v1.ActivityType;

public interface PresenceStore {

    record Counters(int tabSwitches, int copies, int pastes) {}

    // Records one event and returns the totals so far for this session
    Counters record(String sessionId, String examId, String studentId,
                    ActivityType type, Instant at);
}
