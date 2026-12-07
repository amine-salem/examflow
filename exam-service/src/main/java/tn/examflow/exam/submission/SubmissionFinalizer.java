package tn.examflow.exam.submission;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tn.examflow.exam.exam.Choice;
import tn.examflow.exam.exam.Question;
import tn.examflow.exam.exam.QuestionRepository;
import tn.examflow.exam.grading.GradableQuestion;
import tn.examflow.exam.grading.GradingEngine;
import tn.examflow.exam.grading.GradingResult;
import tn.examflow.exam.grading.SubmittedAnswer;
import tn.examflow.exam.port.SessionNotFound;
import tn.examflow.exam.port.SessionPort;

/**
 * Finishing an exam, from either direction (plan section 7 item 8).
 *
 * <p>Two callers, one path: {@code POST /sessions/{sid}/submit} when the student hands in, and
 * {@link SubmissionExpiryJob} when the clock runs out. Both end up here so grading, the grade
 * record and closing the session happen identically either way - the only difference is the
 * target status, {@code SUBMITTED} or {@code EXPIRED}.
 *
 * <p><b>Named {@code finalise}, not {@code finalize}.</b> The plan writes {@code finalize(sid,
 * reason)}, but {@code finalize} is inherited from {@link Object}; a method of that name here
 * would be a confusing overload of a deprecated hook. The spelling is the only change.
 *
 * <p><b>Why the claim is a guarded update.</b> See
 * {@link SubmissionRepository#finishIfInProgress}. In short: submit and the expiry job can race,
 * and a status check in Java lets both grade, which breaks on the {@code Grade} primary key.
 *
 * <p><b>Why closing the session happens after the commit.</b> {@code sessionPort.close} is a gRPC
 * call. Inside the transaction it would hold a database connection for up to its 2-second
 * deadline, and a failure would roll back a grade that is otherwise perfectly good. After the
 * commit the grade is durable, so a failed close is only logged: session-service expires the
 * session on its own, and the student's result does not depend on it.
 */
@Service
public class SubmissionFinalizer {

    private static final Logger log = LoggerFactory.getLogger(SubmissionFinalizer.class);

    private final SubmissionRepository submissions;
    private final AnswerRepository answers;
    private final QuestionRepository questions;
    private final GradeRepository grades;
    private final GradingEngine gradingEngine;
    private final SessionPort sessionPort;
    private final Clock clock;

    public SubmissionFinalizer(SubmissionRepository submissions, AnswerRepository answers,
                               QuestionRepository questions, GradeRepository grades,
                               GradingEngine gradingEngine, SessionPort sessionPort, Clock clock) {
        this.submissions = submissions;
        this.answers = answers;
        this.questions = questions;
        this.grades = grades;
        this.gradingEngine = gradingEngine;
        this.sessionPort = sessionPort;
        this.clock = clock;
    }

    /**
     * Grades a submission, parks the grade for publishing and closes the session.
     *
     * <p>Safe to repeat: the second call returns the same result without grading again, which is
     * what section 7 item 8 means by "submit is safe to repeat".
     *
     * @param target {@code SUBMITTED} when the student handed in, {@code EXPIRED} when time ran
     *               out - the "reason" the plan names
     * @throws SessionNotFound no such submission, or it never got past {@code STARTING}
     */
    @Transactional
    public SubmissionResultResponse finalise(UUID sessionId, SubmissionStatus target) {
        Instant at = Instant.now(clock);

        // The atomic step. Everything below assumes exactly one caller won.
        int claimed = submissions.finishIfInProgress(sessionId, target, at);

        Submission submission = submissions.findWithExamById(sessionId)
                .orElseThrow(() -> new SessionNotFound(sessionId.toString()));

        if (claimed == 0) {
            if (!submission.getStatus().isFinished()) {
                // Still STARTING: sessionPort.open never succeeded, so no session exists to
                // finish. 404 rather than 409 because errors.md allows submit only 403 and 404 -
                // and it is the truthful answer. It also leaves the row resumable, so an
                // unlucky 503 during start does not strand the student at 0/20.
                throw new SessionNotFound(sessionId.toString());
            }
            // Already SUBMITTED or EXPIRED: somebody else finalised it. Hand back what they
            // computed instead of grading a second time.
            return storedResult(submission);
        }

        UUID examId = submission.getExam().getId();
        List<Question> examQuestions = questions.findByExamIdOrderByPositionAsc(examId);
        List<Answer> sheet = answers.findByIdSubmissionId(sessionId);

        GradingResult result = gradingEngine.grade(
                examQuestions.stream().map(SubmissionFinalizer::toGradable)
                        .collect(Collectors.toList()),
                sheet.stream().map(SubmissionFinalizer::toSubmitted).collect(Collectors.toList()));

        Grade grade = new Grade(sessionId, examId, submission.getStudentId(),
                submission.getExam().getCourseCode(),
                result.score(), result.maxScore(), result.grade20());
        // COMPUTED then immediately PUBLISH_PENDING (section 7 item 8). COMPUTED exists so that a
        // crash between grading and queueing is visible as an un-queued grade rather than a
        // silently unpublished one.
        grade.queueForPublishing(at);
        grades.save(grade);

        closeSessionAfterCommit(sessionId);

        return new SubmissionResultResponse(sessionId, examId, target, result.grade20(), at);
    }

    /**
     * Registers the gRPC close for after the commit.
     *
     * <p>When no transaction is in play - a plain unit test, say - there is nothing to wait for,
     * so the call is made straight away rather than silently skipped.
     */
    private void closeSessionAfterCommit(UUID sessionId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            closeSession(sessionId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                closeSession(sessionId);
            }
        });
    }

    private void closeSession(UUID sessionId) {
        try {
            sessionPort.close(sessionId.toString());
        } catch (RuntimeException e) {
            // Deliberately swallowed. The grade is committed; session-service closes the session
            // on its own when the timer runs out, and nothing the student sees depends on this.
            log.warn("could not close session {} after finalising it ({}); session-service will "
                    + "close it on its own", sessionId, e.toString());
        }
    }

    private SubmissionResultResponse storedResult(Submission submission) {
        return grades.findById(submission.getId())
                .map(grade -> new SubmissionResultResponse(submission.getId(),
                        submission.getExam().getId(), submission.getStatus(),
                        grade.getGrade20(), submission.getSubmittedAt()))
                .orElseGet(() -> new SubmissionResultResponse(submission.getId(),
                        submission.getExam().getId(), submission.getStatus(),
                        null, submission.getSubmittedAt()));
    }

    /** Entity to grading record. Runs inside the transaction, where the collections are live. */
    private static GradableQuestion toGradable(Question question) {
        return new GradableQuestion(
                question.getId(),
                question.getType(),
                question.getPoints(),
                question.getChoices().stream()
                        .filter(Choice::isCorrect)
                        .map(Choice::getId)
                        .collect(Collectors.toSet()),
                new HashSet<>(question.getAcceptedAnswers()));
    }

    private static SubmittedAnswer toSubmitted(Answer answer) {
        return new SubmittedAnswer(answer.getQuestionId(),
                new HashSet<>(answer.getChoiceIds()), answer.getText());
    }
}
