package tn.examflow.exam.port;

/**
 * Every error code exam-service can return, with the HTTP status it maps to.
 *
 * <p>This enum is the executable copy of {@code contracts/errors.md} (plan section 6.6).
 * The {@code @RestControllerAdvice} reads the status and the name straight from here, so the
 * document and the code cannot drift apart.
 *
 * <p><b>Contract.</b> Adding a constant is allowed. Renaming or removing one is not, because
 * clients branch on these names.
 */
public enum ErrorCode {

    /** 400 - the request body or parameters are invalid. */
    VALIDATION_FAILED(400),

    /** 403 - SOAP fault: the student is not enrolled in the course. */
    STUDENT_NOT_ENROLLED(403),
    /** 403 - SOAP fault: the student has not paid the fees. */
    FEES_UNPAID(403),
    /** 403 - wrong {@code X-Student-Id}, or gRPC PERMISSION_DENIED. */
    NOT_SESSION_OWNER(403),

    /** 404 - no exam with that id. */
    EXAM_NOT_FOUND(404),
    /** 404 - no question with that id in that exam. */
    QUESTION_NOT_FOUND(404),
    /** 404 - no session with that id, or gRPC NOT_FOUND. */
    SESSION_NOT_FOUND(404),

    /** 409 - the exam has left PLANNED, so it can no longer be changed. */
    EXAM_NOT_EDITABLE(409),
    /** 409 - gRPC ALREADY_EXISTS: another session exists for this student and exam. */
    SESSION_ALREADY_EXISTS(409),
    /** 409 - gRPC FAILED_PRECONDITION: the session is closed. */
    SESSION_CLOSED(409),

    /** 422 - the exam is PLANNED or CLOSED right now. */
    OUTSIDE_EXAM_WINDOW(422),
    /** 422 - the answer does not fit the question type. */
    INVALID_ANSWER(422),

    /** 503 - registrar-service unreachable and no usable cached answer. */
    REGISTRAR_UNAVAILABLE(503),
    /** 503 - session-service unreachable, or the circuit is open. */
    SESSION_SERVICE_UNAVAILABLE(503);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
