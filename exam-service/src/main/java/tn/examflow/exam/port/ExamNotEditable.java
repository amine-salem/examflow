package tn.examflow.exam.port;

import java.util.UUID;

/**
 * 409 {@code EXAM_NOT_EDITABLE}. Decision 6: an exam and its questions can only be changed while
 * the exam is still {@code PLANNED}.
 *
 * <p>409 rather than 422 because the obstacle is the resource's current state and that state
 * changes on its own as the clock passes {@code opensAt} - see {@code contracts/errors.md}
 * section 2.
 *
 * <p>The status arrives as a {@code String} so that {@code port/} does not have to import
 * {@code exam/}: the shared package stays dependency-free for the three people who compile
 * against it.
 */
public class ExamNotEditable extends ExamFlowException {

    public ExamNotEditable(UUID examId, String currentStatus) {
        super(ErrorCode.EXAM_NOT_EDITABLE,
                "Exam " + examId + " is " + currentStatus + " and can no longer be changed");
    }
}
