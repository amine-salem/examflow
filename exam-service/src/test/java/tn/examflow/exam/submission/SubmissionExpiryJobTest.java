package tn.examflow.exam.submission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;
import tn.examflow.exam.exam.Exam;
import tn.examflow.exam.port.EligibilityPort;
import tn.examflow.exam.port.SessionNotFound;

/**
 * The sweep that grades students who never pressed submit (plan section 7 item 8).
 *
 * <p>Two things here are worth a test of their own: the cutoff arithmetic, which must agree with
 * the answer window to the millisecond, and the per-submission try/catch, without which one bad
 * row stops a whole class being graded.
 */
@DisplayName("SubmissionExpiryJob")
class SubmissionExpiryJobTest {

    private static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private SubmissionRepository submissions;
    private SubmissionFinalizer finalizer;
    private SubmissionExpiryJob job;
    private Exam exam;

    @BeforeEach
    void setUp() {
        submissions = mock(SubmissionRepository.class);
        finalizer = mock(SubmissionFinalizer.class);
        job = new SubmissionExpiryJob(submissions, finalizer, CLOCK);
        exam = new Exam("Architectures Orientees Services", "SOA401",
                Instant.parse("2026-12-07T08:00:00Z"), Instant.parse("2026-12-07T12:00:00Z"), 90);
        when(submissions.findExpired(any(), any())).thenReturn(List.of());
    }

    private Submission dueSubmission() {
        Submission submission = new Submission(UUID.randomUUID(), exam, "S001",
                EligibilityPort.Source.LIVE);
        submission.markInProgress(NOW.minusSeconds(5400), NOW.minusSeconds(10));
        return submission;
    }

    @Test
    @DisplayName("asks for submissions whose endsAt + 2s has passed, and nothing newer")
    void usesTheGracePeriodAsTheCutoff() {
        job.sweep();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(submissions).findExpired(cutoff.capture(), any());

        // endsAt + 2s <= now, i.e. endsAt <= now - 2s. Taken from Submission.ANSWER_GRACE rather
        // than written out, so the sweep and the answer window can never disagree: an answer
        // accepted at endsAt + 1.9s must still be in the sheet this job grades.
        assertThat(cutoff.getValue()).isEqualTo(NOW.minus(Submission.ANSWER_GRACE));
        assertThat(cutoff.getValue()).isEqualTo(Instant.parse("2026-12-07T08:59:58Z"));
    }

    @Test
    @DisplayName("bounds the batch so a backlog cannot make one sweep run long")
    void boundsTheBatch() {
        job.sweep();

        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(submissions).findExpired(any(), page.capture());

        assertThat(page.getValue().getPageSize()).isEqualTo(SubmissionExpiryJob.BATCH_SIZE);
        assertThat(page.getValue().getPageNumber()).isZero();
    }

    @Test
    @DisplayName("finalises each due submission as EXPIRED")
    void finalisesAsExpired() {
        Submission first = dueSubmission();
        Submission second = dueSubmission();
        when(submissions.findExpired(any(), any())).thenReturn(List.of(first, second));

        job.sweep();

        // EXPIRED, not SUBMITTED: the student never handed in, and the result must say so.
        verify(finalizer).finalise(first.getId(), SubmissionStatus.EXPIRED);
        verify(finalizer).finalise(second.getId(), SubmissionStatus.EXPIRED);
    }

    @Test
    @DisplayName("does nothing at all when nothing is due")
    void quietWhenNothingIsDue() {
        job.sweep();

        verifyNoInteractions(finalizer);
    }

    @Test
    @DisplayName("one failing submission does not stop the rest of the class")
    void keepsGoingAfterAFailure() {
        Submission poisoned = dueSubmission();
        Submission healthy = dueSubmission();
        when(submissions.findExpired(any(), any())).thenReturn(List.of(poisoned, healthy));
        when(finalizer.finalise(eq(poisoned.getId()), any()))
                .thenThrow(new SessionNotFound(poisoned.getId().toString()));

        assertThatCode(job::sweep).doesNotThrowAnyException();

        // The sweep runs every 5 seconds; letting the first bad row abort it would mean nobody
        // after it in the list is ever graded.
        verify(finalizer).finalise(healthy.getId(), SubmissionStatus.EXPIRED);
    }

    @Test
    @DisplayName("never finalises a submission as SUBMITTED")
    void neverMarksSubmitted() {
        when(submissions.findExpired(any(), any())).thenReturn(List.of(dueSubmission()));

        job.sweep();

        verify(finalizer, never()).finalise(any(), eq(SubmissionStatus.SUBMITTED));
    }
}
