package tn.examflow.exam.port;

import java.util.UUID;

/**
 * 404 {@code QUESTION_NOT_FOUND}. No question with that id <b>in that exam</b>.
 *
 * <p>The exam matters: a real question id borrowed from another exam is a 404 here, not a
 * successfully saved answer against the wrong paper.
 */
public class QuestionNotFound extends ExamFlowException {

    public QuestionNotFound(UUID examId, UUID questionId) {
        super(ErrorCode.QUESTION_NOT_FOUND,
                "No question with id " + questionId + " in exam " + examId);
    }
}
