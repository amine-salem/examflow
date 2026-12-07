package tn.examflow.exam.submission;

/**
 * The submission state machine of section 6.8.
 *
 * <pre>
 *   STARTING --- OpenSession ok ---> IN_PROGRESS --- POST submit -------> SUBMITTED
 *      ^                                  |
 *      |                                  '--- endsAt + 2 s passed ----> EXPIRED
 *      '--- a retried start reuses the same id, never a duplicate
 * </pre>
 */
public enum SubmissionStatus {

    /** The row exists and holds the session id, but session-service has not confirmed yet. */
    STARTING,

    /** The session is open and answers are accepted. */
    IN_PROGRESS,

    /** The student handed in. */
    SUBMITTED,

    /** Time ran out; the expiry job finalised it. */
    EXPIRED;

    /** Terminal states: grading has already happened, so submitting again changes nothing. */
    public boolean isFinished() {
        return this == SUBMITTED || this == EXPIRED;
    }
}
