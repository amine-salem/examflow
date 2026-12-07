package tn.examflow.exam.submission;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.examflow.exam.port.NotSessionOwner;
import tn.examflow.exam.port.SessionNotFound;
import tn.examflow.exam.port.SubmissionAccess;

/**
 * The implementation of {@link SubmissionAccess}, which Abedorahmen and Raid have been waiting on
 * (section 6.7, handoff "Day 2, 18:00").
 *
 * <p>The interface stays in {@code port/} because that is the seam they compile against; the
 * implementation lives here because it needs {@link SubmissionRepository}, which is internal to
 * {@code submission/}. Keeping those apart is the whole point of the port - their controllers can
 * check ownership without reaching into this package.
 *
 * <p>Both methods read a single column rather than loading the entity.
 * {@code requireOwner} runs on every student request and on every stream that opens, and nothing
 * else on the row is relevant to it.
 */
@Service
@Transactional(readOnly = true)
public class JpaSubmissionAccess implements SubmissionAccess {

    private final SubmissionRepository submissions;

    public JpaSubmissionAccess(SubmissionRepository submissions) {
        this.submissions = submissions;
    }

    @Override
    public void requireOwner(String sessionId, String studentId) {
        UUID id = parse(sessionId);
        String owner = submissions.findStudentIdById(id)
                .orElseThrow(() -> new SessionNotFound(sessionId));
        if (!owner.equals(studentId)) {
            throw new NotSessionOwner(sessionId, studentId);
        }
    }

    @Override
    public Instant endsAt(String sessionId) {
        return submissions.findEndsAtById(parse(sessionId))
                .orElseThrow(() -> new SessionNotFound(sessionId));
    }

    /**
     * Turns the id into a UUID, or a 404.
     *
     * <p>The port takes a {@code String} because the gRPC side speaks strings, so a junk
     * {@code sid} really does arrive here. Without this guard
     * {@code UUID.fromString} would throw {@code IllegalArgumentException}, which the advice can
     * only treat as a 500 - where the honest answer is "no session with that id".
     */
    private static UUID parse(String sessionId) {
        try {
            return UUID.fromString(sessionId);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SessionNotFound(sessionId);
        }
    }
}
