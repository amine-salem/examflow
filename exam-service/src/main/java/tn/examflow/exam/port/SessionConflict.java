package tn.examflow.exam.port;

/**
 * 409 {@code SESSION_ALREADY_EXISTS}. Thrown by adapters on gRPC ALREADY_EXISTS: this student
 * already has a different session for this exam (decision 5, one attempt per student per exam).
 */
public class SessionConflict extends ExamFlowException {

    public SessionConflict(String message) {
        super(ErrorCode.SESSION_ALREADY_EXISTS, message);
    }

    public SessionConflict(String message, Throwable cause) {
        super(ErrorCode.SESSION_ALREADY_EXISTS, message, cause);
    }
}
