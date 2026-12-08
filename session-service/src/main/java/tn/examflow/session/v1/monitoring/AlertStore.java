package tn.examflow.session.v1.monitoring;

import java.time.Instant;

/**
 * The {@code alerts} collection: every raised Alert is persisted (plan Day 2).
 */
public interface AlertStore {

    void save(String sessionId, String examId, String studentId,
              String kind, int count, String message, Instant at);
}
