package tn.examflow.exam.port;

import java.time.Instant;

/**
 * One live event coming from session-service, already stripped of protobuf.
 *
 * <p>These are the payloads of {@code contracts/sse-events.md} (plan section 6.5). The adapters
 * convert a protobuf {@code SessionEvent} into one of these records, and the SSE controllers turn
 * them into named browser events:
 *
 * <pre>
 *   TimerTick       -&gt; event: tick        (student)
 *   Warning         -&gt; event: warning     (student)
 *   Closed          -&gt; event: closed      (student)
 *   Alert           -&gt; event: alert       (teacher)
 *   PresenceChanged -&gt; event: presence    (teacher)
 * </pre>
 *
 * <p>Sealed, so a {@code switch} over the payload is checked by the compiler: adding a new kind
 * later makes every consumer fail to compile instead of silently ignoring it.
 */
public sealed interface SessionEvent {

    /** The session this event is about. */
    String sessionId();

    /** Server time when the event was produced. Never the browser's clock. */
    Instant serverTime();

    /** Why a session ended. */
    enum CloseReason { EXPIRED, SUBMITTED }

    /** What a warning or alert is about. */
    enum Kind { TAB_SWITCH, PASTE, DISCONNECTED }

    /** How serious it is. */
    enum Level { WARNING, ALERT }

    /** Whether the student's browser is still talking to us. */
    enum PresenceState { CONNECTED, DISCONNECTED }

    /** Sent to the student every second. The page shows this, it never counts down by itself. */
    record TimerTick(String sessionId, Instant serverTime, long remainingMs, Instant endsAt)
            implements SessionEvent { }

    /** Sent to the student when their own behaviour crosses a warning threshold. */
    record Warning(String sessionId, Instant serverTime, Kind kind, int count, String message)
            implements SessionEvent { }

    /** Sent to the student when the session ends, for any reason. */
    record Closed(String sessionId, Instant serverTime, CloseReason reason, Instant closedAt)
            implements SessionEvent { }

    /** Sent to the teacher's exam stream when a student crosses an alert threshold. */
    record Alert(String sessionId, Instant serverTime, String examId, String studentId,
                 Kind kind, Level level) implements SessionEvent { }

    /** Sent to the teacher's exam stream when a student connects or drops. */
    record PresenceChanged(String sessionId, Instant serverTime, String examId, String studentId,
                           PresenceState state) implements SessionEvent { }
}
