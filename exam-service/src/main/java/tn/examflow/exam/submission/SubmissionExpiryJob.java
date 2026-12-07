package tn.examflow.exam.submission;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Closes the exams whose time has run out (plan section 7 item 8).
 *
 * <p>Decision 12: each service closes on its own data. session-service stops its timer and emits
 * {@code closed}, but only exam-service can grade, so this sweep is what turns "time is up" into
 * a stored grade. Without it a student who simply closes the browser is never graded.
 *
 * <p><b>Why a poll rather than reacting to session-service's {@code closed} event.</b> A pushed
 * event is lost if this service happens to be down or the stream is broken, and failure demo 6
 * has session-service stopped on purpose. A sweep over this service's own table needs nothing
 * else to be alive, which is the point of decision 12.
 *
 * <p>Each submission is finalised in its own transaction, inside its own try/catch, so one
 * poisoned row cannot stop the others from being graded. The batch is bounded so a backlog is
 * worked through over several sweeps instead of one long transaction.
 */
@Component
public class SubmissionExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(SubmissionExpiryJob.class);

    /**
     * How many to finalise per sweep.
     *
     * <p>Bounded on purpose: at 5-second intervals this clears 600 submissions a minute, far more
     * than one class sitting an exam, while keeping any single sweep short.
     */
    static final int BATCH_SIZE = 50;

    private final SubmissionRepository submissions;
    private final SubmissionFinalizer finalizer;
    private final Clock clock;

    public SubmissionExpiryJob(SubmissionRepository submissions, SubmissionFinalizer finalizer,
                               Clock clock) {
        this.submissions = submissions;
        this.finalizer = finalizer;
        this.clock = clock;
    }

    /**
     * Runs every 5 seconds, as section 7 item 8 specifies.
     *
     * <p>{@code fixedDelay}, not {@code fixedRate}: the delay is measured from the end of the
     * previous run, so a slow sweep cannot have the next one pile up behind it.
     *
     * <p>The interval is a property so a test or a demo can slow it down or switch it off
     * ({@code examflow.expiry.fixed-delay-ms}), without this class knowing about either.
     */
    @Scheduled(fixedDelayString = "${examflow.expiry.fixed-delay-ms:5000}")
    public void sweep() {
        // endsAt + 2 s has passed, i.e. endsAt <= now - 2 s. The same grace the answer window
        // uses, taken from the same constant so the two can never drift apart: an answer that
        // was accepted at endsAt + 1.9 s must still be in the sheet this job grades.
        Instant cutoff = Instant.now(clock).minus(Submission.ANSWER_GRACE);

        List<Submission> due = submissions.findExpired(cutoff, PageRequest.of(0, BATCH_SIZE));
        if (due.isEmpty()) {
            return;
        }

        int expired = 0;
        for (Submission submission : due) {
            UUID sessionId = submission.getId();
            try {
                finalizer.finalise(sessionId, SubmissionStatus.EXPIRED);
                expired++;
            } catch (RuntimeException e) {
                // One bad submission must not stop the rest of the class being graded. It stays
                // IN_PROGRESS and the next sweep picks it up again.
                log.error("could not expire submission {}; will retry on the next sweep",
                        sessionId, e);
            }
        }
        log.info("expiry sweep finalised {} of {} due submission(s)", expired, due.size());
    }
}
