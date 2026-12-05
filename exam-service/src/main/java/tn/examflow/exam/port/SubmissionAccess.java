package tn.examflow.exam.port;

import java.time.Instant;

/**
 * The one way into a submission for code outside {@code submission/}.
 *
 * <p>This port points the other way to the other two: <b>Amine implements it</b> and
 * <b>Abedorahmen and Raid use it</b>, so their controllers can check ownership and read the end
 * time without reaching into the submission package. A port is not "outbound" - it is the agreed
 * seam between two owners.
 */
public interface SubmissionAccess {

    /**
     * Checks that this session exists and belongs to this student. Call it first in every
     * student endpoint, before doing anything else.
     *
     * @throws SessionNotFound no submission with that id (404)
     * @throws NotSessionOwner it belongs to another student (403)
     */
    void requireOwner(String sessionId, String studentId);

    /**
     * When the session ends: {@code min(start + duration, closesAt)}, as stored at start.
     *
     * <p>Used by the student SSE endpoint to size the emitter timeout
     * ({@code endsAt + 60 s}), because Tomcat otherwise cuts the stream after 30 seconds.
     *
     * @throws SessionNotFound no submission with that id
     */
    Instant endsAt(String sessionId);
}
