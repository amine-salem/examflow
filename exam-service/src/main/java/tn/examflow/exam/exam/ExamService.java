package tn.examflow.exam.exam;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.examflow.exam.port.ExamNotEditable;
import tn.examflow.exam.port.ExamNotFound;
import tn.examflow.exam.port.ValidationFailed;

/**
 * Exam and question CRUD (section 7 item 5).
 *
 * <p>Two rules live here rather than in Bean Validation, and for different reasons:
 *
 * <ul>
 *   <li><b>{@code opensAt} must be in the future</b> - needs the current time. {@code @Future}
 *       would read it from system time, which {@code CLAUDE.md} forbids, so it is checked against
 *       the injected {@link Clock} and raised as 400 {@code VALIDATION_FAILED} to match
 *       errors.md.</li>
 *   <li><b>the exam must still be PLANNED</b> (decision 6) - needs the stored dates, so it is a
 *       409 {@code EXAM_NOT_EDITABLE}: the obstacle is the resource's current state, and that
 *       state changes on its own as the clock passes {@code opensAt}.</li>
 * </ul>
 *
 * <p>Every method that returns data maps to a DTO <b>inside</b> its transaction.
 * {@code open-in-view} is false, so handing an entity to a controller would make serialisation
 * touch a closed session and throw {@code LazyInitializationException} - a 500 with no
 * {@code code}.
 */
@Service
@Transactional
public class ExamService {

    private final ExamRepository exams;
    private final QuestionRepository questions;
    private final Clock clock;

    public ExamService(ExamRepository exams, QuestionRepository questions, Clock clock) {
        this.exams = exams;
        this.questions = questions;
        this.clock = clock;
    }

    public ExamResponse create(CreateExamRequest request) {
        Instant now = Instant.now(clock);
        requireFutureOpening(request, now);

        Exam exam = new Exam(request.title(), request.courseCode(), request.opensAt(),
                request.closesAt(), request.durationMinutes());
        return ExamResponse.from(exams.save(exam), now);
    }

    @Transactional(readOnly = true)
    public ExamResponse find(UUID examId) {
        Exam exam = exams.findWithQuestionsById(examId)
                .orElseThrow(() -> new ExamNotFound(examId));
        return ExamResponse.from(exam, Instant.now(clock));
    }

    public ExamResponse update(UUID examId, CreateExamRequest request) {
        Instant now = Instant.now(clock);
        Exam exam = requireEditable(examId, now);
        requireFutureOpening(request, now);

        exam.update(request.title(), request.courseCode(), request.opensAt(),
                request.closesAt(), request.durationMinutes());
        return ExamResponse.from(exam, now);
    }

    public void delete(UUID examId) {
        Exam exam = requireEditable(examId, Instant.now(clock));
        exams.delete(exam);
    }

    /**
     * Adds a question, with its choices or its accepted answers.
     *
     * <p>The per-type shape was already checked by {@link QuestionShapeValid}, so by the time we
     * get here a QCM has choices and a SHORT has accepted answers, and nothing else needs
     * defending.
     */
    public QuestionResponse addQuestion(UUID examId, CreateQuestionRequest request) {
        Instant now = Instant.now(clock);
        Exam exam = requireEditable(examId, now);

        Question question = new Question(request.type(), request.text(),
                BigDecimal.valueOf(request.points()), exam.nextQuestionPosition());

        if (request.type().isMultipleChoice()) {
            List<ChoiceRequest> choices = request.choices();
            for (int position = 0; position < choices.size(); position++) {
                ChoiceRequest choice = choices.get(position);
                question.addChoice(new Choice(choice.label(),
                        Boolean.TRUE.equals(choice.correct()), position));
            }
        } else {
            request.acceptedAnswers().forEach(question::addAcceptedAnswer);
        }

        exam.addQuestion(question);
        exams.save(exam);
        return QuestionResponse.from(question);
    }

    /** Loads an exam and refuses if it has left PLANNED (decision 6). */
    private Exam requireEditable(UUID examId, Instant now) {
        Exam exam = exams.findWithQuestionsById(examId)
                .orElseThrow(() -> new ExamNotFound(examId));
        if (!exam.isEditableAt(now)) {
            throw new ExamNotEditable(examId, exam.statusAt(now).name());
        }
        return exam;
    }

    /**
     * The clock-dependent half of the window rule. {@link ExamWindowValid} has already proved
     * {@code opensAt < closesAt}, so only "in the future" is left.
     */
    private void requireFutureOpening(CreateExamRequest request, Instant now) {
        if (!request.opensAt().isAfter(now)) {
            // No value in the message: the message reaches the client in a ProblemDetail, and
            // echoing input into error bodies is a habit that eventually echoes an answer key.
            throw new ValidationFailed("opensAt must be in the future");
        }
    }

    /** Lets the controller build a Location header without exposing the entity. */
    @Transactional(readOnly = true)
    public boolean exists(UUID examId) {
        return exams.existsById(examId);
    }
}
