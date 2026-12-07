package tn.examflow.exam.submission;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tn.examflow.exam.exam.Exam;
import tn.examflow.exam.port.EligibilityPort;

/**
 * The answer window and the section 6.8 state machine.
 *
 * <p>Both rules live on the entity precisely so they are reachable here, with no database and no
 * Spring context - a deliberate choice given this change has no integration test.
 */
class SubmissionTest {

    private static final Instant STARTED = Instant.parse("2026-12-07T09:00:00Z");
    private static final Instant ENDS_AT = Instant.parse("2026-12-07T10:30:00Z");

    private Submission submission;

    @BeforeEach
    void setUp() {
        Exam exam = new Exam("SOA mid-term", "SOA101", STARTED, ENDS_AT.plusSeconds(3600), 90);
        submission = new Submission(UUID.randomUUID(), exam, "S001", EligibilityPort.Source.LIVE);
    }

    @Nested
    @DisplayName("acceptsAnswersAt: IN_PROGRESS and now < endsAt + 2s")
    class AnswerWindow {

        @BeforeEach
        void inProgress() {
            submission.markInProgress(STARTED, ENDS_AT);
        }

        @Test
        @DisplayName("accepts before the end")
        void before() {
            assertThat(submission.acceptsAnswersAt(ENDS_AT.minusSeconds(1))).isTrue();
        }

        @Test
        @DisplayName("accepts exactly at the end, and inside the two-second grace")
        void withinGrace() {
            assertThat(submission.acceptsAnswersAt(ENDS_AT)).isTrue();
            assertThat(submission.acceptsAnswersAt(ENDS_AT.plusMillis(1999))).isTrue();
        }

        @Test
        @DisplayName("refuses once the grace is spent")
        void afterGrace() {
            // The rule is a strict "now < endsAt + 2s", so the boundary instant itself is closed.
            assertThat(submission.acceptsAnswersAt(ENDS_AT.plusSeconds(2))).isFalse();
            assertThat(submission.acceptsAnswersAt(ENDS_AT.plusSeconds(3))).isFalse();
        }

        @Test
        @DisplayName("refuses once finished, whatever the time")
        void onlyWhileInProgress() {
            submission.finish(SubmissionStatus.SUBMITTED, ENDS_AT.minusSeconds(60));
            assertThat(submission.acceptsAnswersAt(ENDS_AT.minusSeconds(30))).isFalse();
        }
    }

    @Nested
    @DisplayName("isExpiredAt, for the expiry job")
    class Expiry {

        @Test
        @DisplayName("expired only once the grace is spent and only while IN_PROGRESS")
        void expiry() {
            submission.markInProgress(STARTED, ENDS_AT);
            assertThat(submission.isExpiredAt(ENDS_AT.plusMillis(1999))).isFalse();
            assertThat(submission.isExpiredAt(ENDS_AT.plusSeconds(2))).isTrue();

            submission.finish(SubmissionStatus.SUBMITTED, ENDS_AT);
            assertThat(submission.isExpiredAt(ENDS_AT.plusSeconds(10))).isFalse();
        }

        @Test
        @DisplayName("a STARTING submission has no endsAt yet and is never expired")
        void startingHasNoEndsAt() {
            assertThat(submission.isExpiredAt(ENDS_AT.plusSeconds(10))).isFalse();
            assertThat(submission.acceptsAnswersAt(STARTED)).isFalse();
        }
    }

    @Nested
    @DisplayName("the state machine")
    class States {

        @Test
        @DisplayName("starts in STARTING, with the id it was given")
        void starts() {
            assertThat(submission.getStatus()).isEqualTo(SubmissionStatus.STARTING);
            assertThat(submission.getId()).isNotNull();
            assertThat(submission.isNew()).isTrue();
        }

        @Test
        @DisplayName("STARTING to IN_PROGRESS stores the end time")
        void inProgress() {
            submission.markInProgress(STARTED, ENDS_AT);
            assertThat(submission.getStatus()).isEqualTo(SubmissionStatus.IN_PROGRESS);
            assertThat(submission.getEndsAt()).isEqualTo(ENDS_AT);
            assertThat(submission.getStartedAt()).isEqualTo(STARTED);
        }

        @Test
        @DisplayName("SUBMITTED and EXPIRED are both finished")
        void finished() {
            assertThat(SubmissionStatus.SUBMITTED.isFinished()).isTrue();
            assertThat(SubmissionStatus.EXPIRED.isFinished()).isTrue();
            assertThat(SubmissionStatus.IN_PROGRESS.isFinished()).isFalse();
            assertThat(SubmissionStatus.STARTING.isFinished()).isFalse();
        }
    }

    @Nested
    @DisplayName("ownership")
    class Ownership {

        @Test
        @DisplayName("only its own student owns it")
        void owner() {
            assertThat(submission.isOwnedBy("S001")).isTrue();
            assertThat(submission.isOwnedBy("S002")).isFalse();
        }
    }
}
