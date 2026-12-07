package tn.examflow.exam.port;

import java.util.UUID;

/** 404 {@code EXAM_NOT_FOUND}. No exam with that id. */
public class ExamNotFound extends ExamFlowException {

    public ExamNotFound(UUID examId) {
        super(ErrorCode.EXAM_NOT_FOUND, "No exam with id " + examId);
    }
}
