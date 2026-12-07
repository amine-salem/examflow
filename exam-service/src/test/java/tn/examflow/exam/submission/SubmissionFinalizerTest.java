package tn.examflow.exam.submission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tn.examflow.exam.exam.Choice;
import tn.examflow.exam.exam.Exam;
import tn.examflow.exam.exam.Question;
import tn.examflow.exam.exam.QuestionRepository;
import tn.examflow.exam.exam.QuestionType;
import tn.examflow.exam.grading.GradingEngine;
import tn.examflow.exam.port.EligibilityPort;
import tn.examflow.exam.port.ErrorCode;
import tn.examflow.exam.port.ExamFlowException;
import tn.examflow.exam.port.SessionPort;

/**
 * Finishing an exam: the idempotence section 7 item 8 demands, and the two rules that are easy to
 * get wrong - who may be finalised, and what happens when closing the session fails.
 *
 * <p>The {@link GradingEngine} is the real one, not a mock: it has no Spring and no JPA inside, so
 * using it keeps these tests honest about the grade that actually reaches the database.
 */
@DisplayName("SubmissionFinalizer")
class SubmissionFinalizerTest {

    private static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final UUID SID = UUID.fromString("9b1c77aa-0f2d-4a66-8f31-20b5c6d8e912");
    private static final String STUDENT = "S001";

    private SubmissionRepository submissions;
    private AnswerRepository answers;
    private QuestionRepository questions;
    private GradeRepository grades;
    private SessionPort sessionPort;
    private SubmissionFinalizer finalizer;

    private Exam exam;

    @BeforeEach
    void setUp() {
        submissions = mock(SubmissionRepository.class);
        answers = mock(AnswerRepository.class);
        questions = mock(QuestionRepository.class);
        grades = mock(GradeRepository.class);
        sessionPort = mock(SessionPort.class);

        finalizer = new SubmissionFinalizer(submissions, answers, questions, grades,
                new GradingEngine(), sessionPort, CLOCK);

        exam = new Exam("Architectures Orientees Services", "SOA401",
                Instant.parse("2026-12-07T08:00:00Z"), Instant.parse("2026-12-07T12:00:00Z"), 90);

        when(answers.findByIdSubmissionId(any())).thenReturn(List.of());
        when(questions.findByExamIdOrderByPositionAsc(any())).thenReturn(List.of());
        when(grades.findById(any())).thenReturn(Optional.empty());
        when(grades.save(any(Grade.class))).thenAnswer(call -> call.getArgument(0));
    }

    /** A submission in the state the claim expects, already flipped as the update would leave it. */
    private Submission claimed(SubmissionStatus target) {
        Submission submission = new Submission(SID, exam, STUDENT, EligibilityPort.Source.LIVE);
        submission.markInProgress(NOW.minusSeconds(3600), NOW.minusSeconds(10));
        submission.finish(target, NOW);
        when(submissions.findWithExamById(SID)).thenReturn(Optional.of(submission));
        return submission;
    }

    private void claimSucceeds(SubmissionStatus target) {
        when(submissions.finishIfInProgress(eq(SID), eq(target), any())).thenReturn(1);
    }

    private void claimFails() {
        when(submissions.finishIfInProgress(any(), any(), any())).thenReturn(0);
    }

    @Nested
    @DisplayName("when it wins the claim")
    class Claimed {

        @Test
        @DisplayName("grades the sheet and reports the status it was asked for")
        void gradesAndReports() {
            claimSucceeds(SubmissionStatus.SUBMITTED);
            claimed(SubmissionStatus.SUBMITTED);

            SubmissionResultResponse result =
                    finalizer.finalise(SID, SubmissionStatus.SUBMITTED);

            assertThat(result.sessionId()).isEqualTo(SID);
            assertThat(result.status()).isEqualTo(SubmissionStatus.SUBMITTED);
            assertThat(result.submittedAt()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("an empty sheet scores 0.00 rather than failing on maxScore 0")
        void emptySheetScoresZero() {
            claimSucceeds(SubmissionStatus.EXPIRED);
            claimed(SubmissionStatus.EXPIRED);

            SubmissionResultResponse result = finalizer.finalise(SID, SubmissionStatus.EXPIRED);

            // A student who never answered is the normal case for the expiry job, so the
            // divide-by-zero guard in grade20 is on the hot path, not an edge case.
            assertThat(result.grade20()).isEqualByComparingTo(new BigDecimal("0.00"));
        }

        @Test
        @DisplayName("a correct answer is graded, not just recorded")
        void gradesARealAnswer() {
            claimSucceeds(SubmissionStatus.SUBMITTED);
            claimed(SubmissionStatus.SUBMITTED);

            Question question = new Question(QuestionType.QCM_SINGLE, "2 + 2 ?",
                    new BigDecimal("5.00"), 1);
            Choice right = new Choice("4", true, 1);
            Choice wrong = new Choice("5", false, 2);
            question.addChoice(right);
            question.addChoice(wrong);
            when(questions.findByExamIdOrderByPositionAsc(exam.getId()))
                    .thenReturn(List.of(question));

            Answer answer = new Answer(SID, question.getId());
            answer.selectChoices(Set.of(right.getId()));
            when(answers.findByIdSubmissionId(SID)).thenReturn(List.of(answer));

            SubmissionResultResponse result = finalizer.finalise(SID, SubmissionStatus.SUBMITTED);

            assertThat(result.grade20()).isEqualByComparingTo(new BigDecimal("20.00"));
        }

        @Test
        @DisplayName("parks the grade as PUBLISH_PENDING for Talel's publisher")
        void queuesTheGrade() {
            claimSucceeds(SubmissionStatus.SUBMITTED);
            claimed(SubmissionStatus.SUBMITTED);

            finalizer.finalise(SID, SubmissionStatus.SUBMITTED);

            ArgumentCaptor<Grade> saved = ArgumentCaptor.forClass(Grade.class);
            verify(grades).save(saved.capture());
            Grade grade = saved.getValue();
            assertThat(grade.getSubmissionId()).isEqualTo(SID);
            assertThat(grade.getStudentId()).isEqualTo(STUDENT);
            assertThat(grade.getCourseCode()).isEqualTo("SOA401");
            // Nothing else moves a grade out of COMPUTED, so a grade left there would never be
            // published at all.
            assertThat(grade.getStatus()).isEqualTo(GradeStatus.PUBLISH_PENDING);
        }

        @Test
        @DisplayName("closes the session")
        void closesTheSession() {
            claimSucceeds(SubmissionStatus.SUBMITTED);
            claimed(SubmissionStatus.SUBMITTED);

            finalizer.finalise(SID, SubmissionStatus.SUBMITTED);

            // No transaction is active in a unit test, so the call happens inline rather than on
            // afterCommit - which is exactly what makes it observable here.
            verify(sessionPort).close(SID.toString());
        }

        @Test
        @DisplayName("a failing close does not lose the grade")
        void survivesAFailingClose() {
            claimSucceeds(SubmissionStatus.SUBMITTED);
            claimed(SubmissionStatus.SUBMITTED);
            doThrow(new RuntimeException("session-service is down"))
                    .when(sessionPort).close(anyString());

            // The grade is already saved by this point. Letting a gRPC failure escape would turn
            // a graded exam into a 500 and - inside a transaction - roll the grade back.
            assertThatCode(() -> finalizer.finalise(SID, SubmissionStatus.SUBMITTED))
                    .doesNotThrowAnyException();
            verify(grades).save(any(Grade.class));
        }
    }

    @Nested
    @DisplayName("when it loses the claim")
    class NotClaimed {

        @Test
        @DisplayName("returns the stored result instead of grading twice")
        void returnsTheStoredResult() {
            claimFails();
            Submission submission = claimed(SubmissionStatus.SUBMITTED);
            Grade existing = new Grade(SID, exam.getId(), STUDENT, "SOA401",
                    new BigDecimal("5.00"), new BigDecimal("5.00"), new BigDecimal("20.00"));
            when(grades.findById(SID)).thenReturn(Optional.of(existing));

            SubmissionResultResponse result = finalizer.finalise(SID, SubmissionStatus.SUBMITTED);

            assertThat(result.grade20()).isEqualByComparingTo(new BigDecimal("20.00"));
            assertThat(result.status()).isEqualTo(submission.getStatus());
            // The point of the guarded update: the loser must not write a second grade, which
            // would collide on the primary key.
            verify(grades, never()).save(any(Grade.class));
            verify(sessionPort, never()).close(anyString());
        }

        @Test
        @DisplayName("a repeated submit returns the same answer both times")
        void repeatedSubmitIsStable() {
            claimSucceeds(SubmissionStatus.SUBMITTED);
            claimed(SubmissionStatus.SUBMITTED);

            SubmissionResultResponse first = finalizer.finalise(SID, SubmissionStatus.SUBMITTED);

            // Second call: the row is no longer IN_PROGRESS, so the claim finds nothing.
            claimFails();
            Grade saved = new Grade(SID, exam.getId(), STUDENT, "SOA401",
                    BigDecimal.ZERO, BigDecimal.ZERO, first.grade20());
            when(grades.findById(SID)).thenReturn(Optional.of(saved));

            SubmissionResultResponse second = finalizer.finalise(SID, SubmissionStatus.SUBMITTED);

            assertThat(second.grade20()).isEqualByComparingTo(first.grade20());
            assertThat(second.status()).isEqualTo(first.status());
        }

        @Test
        @DisplayName("404 SESSION_NOT_FOUND while still STARTING, so the attempt stays resumable")
        void startingIsNotFinishable() {
            claimFails();
            Submission starting = new Submission(SID, exam, STUDENT, EligibilityPort.Source.LIVE);
            when(submissions.findWithExamById(SID)).thenReturn(Optional.of(starting));

            // STARTING means sessionPort.open never succeeded, so there is no session to finish.
            // 404 and not 409 because errors.md allows submit only 403 and 404 - and finalising
            // it would lock the student at 0/20 instead of letting start resume the row.
            assertThatThrownBy(() -> finalizer.finalise(SID, SubmissionStatus.SUBMITTED))
                    .isInstanceOf(ExamFlowException.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.SESSION_NOT_FOUND);

            assertThat(starting.getStatus()).isEqualTo(SubmissionStatus.STARTING);
            verify(grades, never()).save(any(Grade.class));
        }

        @Test
        @DisplayName("404 SESSION_NOT_FOUND for an unknown submission")
        void unknownSubmission() {
            claimFails();
            when(submissions.findWithExamById(SID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> finalizer.finalise(SID, SubmissionStatus.SUBMITTED))
                    .isInstanceOf(ExamFlowException.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.SESSION_NOT_FOUND);
        }
    }
}
