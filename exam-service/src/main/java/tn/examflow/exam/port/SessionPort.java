package tn.examflow.exam.port;

import java.time.Instant;
import java.util.List;

/**
 * The clock of the system, as exam-service sees it.
 *
 * <p><b>Implemented by Abedorahmen</b> over gRPC, in {@code integration/session/}.
 * <b>Used by Amine</b> (start and finalize), <b>Abedorahmen</b> (student stream) and
 * <b>Raid</b> (activity and teacher stream). Until the real adapter is merged, callers run
 * against {@code port.fake.FakeSessionPort} under the {@code fake-session} Spring profile (or
 * {@code fake}, which includes it).
 *
 * <p>Nothing here mentions gRPC. The adapter sets the 2-second deadline on the unary calls
 * ({@link #open}, {@link #getState}, {@link #close}), never on the streams, and maps every
 * status to the exceptions in this package.
 */
public interface SessionPort {

    /**
     * Opens a session. Safe to repeat: the same {@code sessionId} returns the same session.
     *
     * @param sessionId       chosen by exam-service; also the submission id (decision 2)
     * @param durationSeconds how long the student has
     * @param windowEnd       the exam's {@code closesAt}; session-service stores
     *                        {@code endsAt = min(now + duration, windowEnd)} (decision 4)
     * @throws SessionConflict       a different session already exists for this student and exam
     * @throws SessionClosed         the computed end time is already in the past
     * @throws DependencyUnavailable session-service unreachable, deadline exceeded, circuit open
     */
    SessionInfo open(String sessionId, String examId, String studentId,
                     long durationSeconds, Instant windowEnd);

    /**
     * @throws SessionNotFound       no session with that id
     * @throws DependencyUnavailable session-service unreachable
     */
    SessionInfo getState(String sessionId);

    /**
     * Closes a session. Safe to repeat: closing an already closed session returns it.
     *
     * @throws SessionNotFound       no session with that id
     * @throws DependencyUnavailable session-service unreachable
     */
    SessionInfo close(String sessionId);

    /**
     * Streams {@code TimerTick}, {@code Warning} and {@code Closed} for one session.
     * Used by the student's SSE endpoint.
     *
     * <p>Cancel the returned {@link Subscription} when the browser goes away, otherwise the gRPC
     * stream is leaked.
     */
    Subscription watchSession(String sessionId, Listener listener);

    /**
     * Streams {@code Alert} and {@code PresenceChanged} for every student of one exam.
     * Used by the teacher's SSE endpoint.
     */
    Subscription watchExam(String examId, Listener listener);

    /**
     * Forwards what the browser reported (decision 11). One batch, 1 to 50 events.
     *
     * @throws SessionNotFound       unknown session
     * @throws SessionClosed         the session is closed
     * @throws NotSessionOwner       the events belong to another student
     * @throws DependencyUnavailable session-service unreachable
     */
    void sendActivity(String sessionId, String studentId, List<ActivityEvent> events);

    /** Lifecycle of a session, as session-service reports it. */
    enum Status { OPEN, CLOSED }

    /** What the browser can report. */
    enum ActivityType { HEARTBEAT, TAB_HIDDEN, TAB_VISIBLE, COPY, PASTE }

    /**
     * One reported browser action.
     *
     * @param occurredAt when it happened, as the browser saw it
     */
    record ActivityEvent(ActivityType type, Instant occurredAt) { }

    /**
     * The state of a session.
     *
     * @param endsAt      {@code min(start + duration, closesAt)}, computed and stored by
     *                    session-service - exam-service never recomputes it
     * @param remainingMs never negative
     * @param closeReason null while the session is open
     */
    record SessionInfo(String sessionId, String examId, String studentId, Status status,
                       Instant startedAt, Instant endsAt, Instant serverTime,
                       long remainingMs, SessionEvent.CloseReason closeReason) { }

    /** Receives events from a stream. Implementations must tolerate calls from another thread. */
    interface Listener {

        void onEvent(SessionEvent event);

        /**
         * The stream failed. The SSE controller sends an {@code unavailable} event carrying
         * {@code retryAfterSec} and completes, so the page reconnects itself.
         */
        void onError(Throwable error);

        /** The stream ended normally. */
        void onCompleted();
    }

    /** A running stream. Closing it cancels the underlying gRPC call. */
    interface Subscription extends AutoCloseable {

        /** Cancels the stream. Safe to call more than once. */
        @Override
        void close();
    }
}
