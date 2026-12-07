package tn.examflow.exam.submission;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.examflow.exam.exam.Choice;
import tn.examflow.exam.exam.Question;
import tn.examflow.exam.exam.QuestionRepository;
import tn.examflow.exam.grading.GradableQuestion;
import tn.examflow.exam.grading.GradingEngine;
import tn.examflow.exam.grading.GradingResult;
import tn.examflow.exam.grading.SubmittedAnswer;
import tn.examflow.exam.port.InvalidAnswer;
import tn.examflow.exam.port.NotSessionOwner;
import tn.examflow.exam.port.QuestionNotFound;
import tn.examflow.exam.port.SessionClosed;
import tn.examflow.exam.port.SessionNotFound;

/**
 * Saving answers, handing in, and reading results.
 *
 * <p><b>Where each status comes from</b> (errors.md section 2). The three "bad input" codes are
 * easy to confuse, so the split is written down rather than inferred:
 *
 * <ul>
 *   <li><b>400</b> {@code VALIDATION_FAILED} - the payload contradicts itself. Already handled by
 *       {@link AnswerPayloadValid} before this class runs.</li>
 *   <li><b>422</b> {@code INVALID_ANSWER} - a well-formed payload that does not fit <i>this</i>
 *       question: text for a QCM, two choices on a {@code QCM_SINGLE}, a choice id from another
 *       question. Only the database knows, so it is checked here.</li>
 *   <li><b>409</b> {@code SESSION_CLOSED} - nothing wrong with the payload; the session is over.
 *       The resource's state is the obstacle, and it changed on its own.</li>
 * </ul>
 */
@Service
@Transactional
public class SubmissionService {

    private final SubmissionRepository submissions;
    private final AnswerRepository answers;
    private final QuestionRepository questions;
    private final GradeRepository grades;
    private final GradingEngine gradingEngine;
    private final Clock clock;

    public SubmissionService(SubmissionRepository submissions, AnswerRepository answers,
                             QuestionRepository questions, GradeRepository grades,
                             GradingEngine gradingEngine, Clock clock) {
        this.submissions = submissions;
        this.answers = answers;
        this.questions = questions;
        this.grades = grades;
        this.gradingEngine = gradingEngine;
        this.clock = clock;
    }

    /**
     * Upsert one answer.
     *
     * <p>The window check reads <b>this service's own stored {@code endsAt}</b> and never asks
     * session-service. That is what makes failure demo 6 work: with session-service stopped the
     * student loses the live countdown but every answer still saves.
     */
    public void saveAnswer(UUID sessionId, UUID questionId, String studentId,
                           SaveAnswerRequest request) {

        Submission submission = requireOwnedSubmission(sessionId, studentId);

        if (!submission.acceptsAnswersAt(Instant.now(clock))) {
            throw new SessionClosed(sessionId.toString());
        }

        UUID examId = submission.getExam().getId();
        Question question = questions.findByIdAndExamId(questionId, examId)
                .orElseThrow(() -> new QuestionNotFound(examId, questionId));

        Answer answer = answers.findById(new AnswerId(sessionId, questionId))
                .orElseGet(() -> new Answer(sessionId, questionId));

        if (request.choiceIds() != null) {
            requireChoiceAnswer(question, request.choiceIds());
            answer.selectChoices(new HashSet<>(request.choiceIds()));
        } else {
            requireTextAnswer(question);
            answer.answerText(request.text());
        }

        answers.save(answer);
    }

    /**
     * Hand in: grade once, then keep returning the same result.
     *
     * <p>Safe to repeat, as the contract requires. A second call finds the submission already
     * finished and returns the stored grade rather than grading again - which is also why there is
     * no 409 on this endpoint.
     */
    public SubmissionResultResponse submit(UUID sessionId, String studentId) {
        Submission submission = requireOwnedSubmission(sessionId, studentId);

        if (submission.getStatus().isFinished()) {
            return storedResult(submission);
        }

        return finalise(submission, SubmissionStatus.SUBMITTED, Instant.now(clock));
    }

    /**
     * Grade a submission and park the grade for publishing.
     *
     * <p>Shared by {@code submit} and, from PR 2, by the expiry job - which is why it takes the
     * target status rather than assuming {@code SUBMITTED}. It is idempotent by the same check
     * {@code submit} makes, so a double call cannot grade twice.
     */
    SubmissionResultResponse finalise(Submission submission, SubmissionStatus target, Instant at) {
        UUID examId = submission.getExam().getId();

        List<Question> examQuestions = questions.findByExamIdOrderByPositionAsc(examId);
        List<Answer> sheet = answers.findByIdSubmissionId(submission.getId());

        GradingResult result = gradingEngine.grade(
                examQuestions.stream().map(SubmissionService::toGradable).collect(Collectors.toList()),
                sheet.stream().map(SubmissionService::toSubmitted).collect(Collectors.toList()));

        submission.finish(target, at);
        submissions.save(submission);

        Grade grade = new Grade(submission.getId(), examId, submission.getStudentId(),
                submission.getExam().getCourseCode(),
                result.score(), result.maxScore(), result.grade20());
        // COMPUTED then immediately PUBLISH_PENDING, as section 7 item 8 describes: COMPUTED
        // exists so a crash between grading and queueing is visible rather than silently
        // unpublished.
        grade.queueForPublishing(at);
        grades.save(grade);

        return new SubmissionResultResponse(submission.getId(), examId, target,
                result.grade20(), at);
    }

    @Transactional(readOnly = true)
    public List<ResultResponse> resultsFor(String studentId) {
        return grades.findResultsByStudent(studentId).stream()
                .map(ResultResponse::from)
                .collect(Collectors.toList());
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

    private Submission requireOwnedSubmission(UUID sessionId, String studentId) {
        Submission submission = submissions.findWithExamById(sessionId)
                .orElseThrow(() -> new SessionNotFound(sessionId.toString()));
        if (!submission.isOwnedBy(studentId)) {
            throw new NotSessionOwner(sessionId.toString(), studentId);
        }
        return submission;
    }

    /**
     * A QCM answer must name choices of this question, and a single-answer question takes at most
     * one. The message never lists the valid ids - that would hand out the answer key.
     */
    private void requireChoiceAnswer(Question question, List<UUID> choiceIds) {
        if (!question.getType().isMultipleChoice()) {
            throw new InvalidAnswer("question " + question.getId()
                    + " is a SHORT question and takes text, not choices");
        }
        if (question.getType() == tn.examflow.exam.exam.QuestionType.QCM_SINGLE
                && choiceIds.size() > 1) {
            throw new InvalidAnswer("question " + question.getId()
                    + " accepts a single choice");
        }
        Set<UUID> known = question.getChoices().stream()
                .map(Choice::getId)
                .collect(Collectors.toSet());
        if (!known.containsAll(choiceIds)) {
            throw new InvalidAnswer("a choice does not belong to question " + question.getId());
        }
    }

    private void requireTextAnswer(Question question) {
        if (question.getType().isMultipleChoice()) {
            throw new InvalidAnswer("question " + question.getId()
                    + " is a multiple-choice question and takes choices, not text");
        }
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
