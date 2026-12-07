package tn.examflow.exam.port;

/**
 * 422 {@code INVALID_ANSWER}. The answer does not fit the question type.
 *
 * <p>The division of labour with 400 is worth stating, because both are "bad input":
 *
 * <ul>
 *   <li><b>400</b> - the payload is internally inconsistent and the client can fix it by looking
 *       at itself: neither {@code choiceIds} nor {@code text}, or both at once.</li>
 *   <li><b>422</b> - the payload is well formed, but it does not match <i>this</i> question:
 *       {@code text} sent for a QCM, two choices on a {@code QCM_SINGLE}, or a choice id that
 *       belongs to another question. Only the database knows.</li>
 * </ul>
 *
 * <p>Never name the valid choices in the message - that would hand out part of the answer key.
 */
public class InvalidAnswer extends ExamFlowException {

    public InvalidAnswer(String message) {
        super(ErrorCode.INVALID_ANSWER, message);
    }
}
