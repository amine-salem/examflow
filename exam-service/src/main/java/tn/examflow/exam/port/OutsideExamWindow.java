package tn.examflow.exam.port;

import java.util.UUID;

/**
 * 422 {@code OUTSIDE_EXAM_WINDOW}. The exam is {@code PLANNED} or {@code CLOSED} right now, so it
 * cannot be started.
 *
 * <p>422 and not 400: the request was understood and is perfectly consistent, it just conflicts
 * with reality (errors.md section 2).
 */
public class OutsideExamWindow extends ExamFlowException {

    public OutsideExamWindow(UUID examId, String currentStatus) {
        super(ErrorCode.OUTSIDE_EXAM_WINDOW,
                "Exam " + examId + " is " + currentStatus + " and is not open right now");
    }
}
