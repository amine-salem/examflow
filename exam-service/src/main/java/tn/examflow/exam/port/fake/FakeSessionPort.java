package tn.examflow.exam.port.fake;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tn.examflow.exam.port.SessionClosed;
import tn.examflow.exam.port.SessionConflict;
import tn.examflow.exam.port.SessionEvent;
import tn.examflow.exam.port.SessionNotFound;
import tn.examflow.exam.port.SessionPort;

/**
 * Stand-in for Abedorahmen's gRPC adapter, so start, submit and finalize can be built from Day 1.
 *
 * <p>Active under the {@code fake-session} Spring profile, which {@code fake} also pulls in
 * (see {@code spring.profiles.group} in {@code application.yml}). It keeps sessions in memory
 * and applies
 * the rules the real service applies, so the swap on Day 3 changes nothing for callers:
 * {@code endsAt = min(now + duration, windowEnd)} (decision 4), {@code open} and {@code close}
 * are safe to repeat, and {@code remainingMs} is never negative.
 *
 * <p>The streams are deliberately inert: they accept a listener and return a subscription that
 * can be cancelled, but no ticks arrive. Ticks are session-service's job, and the page's live
 * parts are built against the real thing.
 *
 * <p><b>That inertness is why this bean has a profile of its own.</b> While it shared
 * {@code fake} with {@link FakeEligibilityPort}, any run that faked the registrar also faked
 * sessions, so the live page was silent and the demo had nothing to show. Pick
 * {@code fake-registrar} to keep real gRPC sessions, or {@code fake} for a run that needs no
 * network at all - which is what the unit tests and the REST integration test use.
 */
@Component
@Profile("fake-session")
public class FakeSessionPort implements SessionPort {

    private final Clock clock;
    private final Map<String, SessionInfo> sessions = new ConcurrentHashMap<>();

    public FakeSessionPort(Clock clock) {
        this.clock = clock;
    }

    @Override
    public SessionInfo open(String sessionId, String examId, String studentId,
                            long durationSeconds, Instant windowEnd) {
        SessionInfo existing = sessions.get(sessionId);
        if (existing != null) {
            return existing;                       // same id twice returns the same session
        }
        boolean takenByAnotherId = sessions.values().stream()
                .anyMatch(s -> s.examId().equals(examId) && s.studentId().equals(studentId));
        if (takenByAnotherId) {
            throw new SessionConflict(
                    "Student " + studentId + " already has a session for exam " + examId);
        }

        Instant now = Instant.now(clock);
        Instant endsAt = now.plusSeconds(durationSeconds);
        if (windowEnd != null && windowEnd.isBefore(endsAt)) {
            endsAt = windowEnd;                    // decision 4: min(start + duration, closesAt)
        }
        if (!endsAt.isAfter(now)) {
            throw new SessionClosed(sessionId);
        }

        SessionInfo info = new SessionInfo(sessionId, examId, studentId, Status.OPEN,
                now, endsAt, now, millisBetween(now, endsAt), null);
        sessions.put(sessionId, info);
        return info;
    }

    @Override
    public SessionInfo getState(String sessionId) {
        SessionInfo stored = required(sessionId);
        Instant now = Instant.now(clock);
        if (stored.status() == Status.OPEN && !now.isBefore(stored.endsAt())) {
            return closeNow(stored, now, SessionEvent.CloseReason.EXPIRED);
        }
        return withServerTime(stored, now);
    }

    @Override
    public SessionInfo close(String sessionId) {
        SessionInfo stored = required(sessionId);
        Instant now = Instant.now(clock);
        if (stored.status() == Status.CLOSED) {
            return withServerTime(stored, now);    // closing twice is not an error
        }
        return closeNow(stored, now, SessionEvent.CloseReason.SUBMITTED);
    }

    @Override
    public Subscription watchSession(String sessionId, Listener listener) {
        required(sessionId);
        return inertSubscription(listener);
    }

    @Override
    public Subscription watchExam(String examId, Listener listener) {
        return inertSubscription(listener);
    }

    @Override
    public void sendActivity(String sessionId, String studentId, List<ActivityEvent> events) {
        SessionInfo stored = required(sessionId);
        if (!stored.studentId().equals(studentId)) {
            throw new tn.examflow.exam.port.NotSessionOwner(sessionId, studentId);
        }
        if (stored.status() == Status.CLOSED) {
            throw new SessionClosed(sessionId);
        }
        // Nothing to do: counters and alerts are Raid's monitoring service.
    }

    /** Test helper: forget everything. */
    public void reset() {
        sessions.clear();
    }

    private SessionInfo required(String sessionId) {
        SessionInfo stored = sessions.get(sessionId);
        if (stored == null) {
            throw new SessionNotFound(sessionId);
        }
        return stored;
    }

    private SessionInfo closeNow(SessionInfo stored, Instant now,
                                 SessionEvent.CloseReason reason) {
        SessionInfo closed = new SessionInfo(stored.sessionId(), stored.examId(),
                stored.studentId(), Status.CLOSED, stored.startedAt(), stored.endsAt(), now,
                0L, reason);
        sessions.put(closed.sessionId(), closed);
        return closed;
    }

    private SessionInfo withServerTime(SessionInfo stored, Instant now) {
        return new SessionInfo(stored.sessionId(), stored.examId(), stored.studentId(),
                stored.status(), stored.startedAt(), stored.endsAt(), now,
                stored.status() == Status.OPEN ? millisBetween(now, stored.endsAt()) : 0L,
                stored.closeReason());
    }

    private static long millisBetween(Instant from, Instant to) {
        return Math.max(0L, java.time.Duration.between(from, to).toMillis());
    }

    private static Subscription inertSubscription(Listener listener) {
        return new Subscription() {
            private boolean cancelled;

            @Override
            public void close() {
                if (!cancelled) {
                    cancelled = true;
                    listener.onCompleted();
                }
            }
        };
    }
}
