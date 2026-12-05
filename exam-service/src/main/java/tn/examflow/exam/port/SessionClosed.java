package tn.examflow.exam.port;

/**
 * 409 {@code SESSION_CLOSED}. Thrown by adapters on gRPC FAILED_PRECONDITION, and by
 * exam-service itself when an answer arrives after {@code endsAt + 2s}.
 */
public class SessionClosed extends ExamFlowException {

    public SessionClosed(String sessionId) {
        super(ErrorCode.SESSION_CLOSED, "Session " + sessionId + " is closed");
    }

    public SessionClosed(String sessionId, Throwable cause) {
        super(ErrorCode.SESSION_CLOSED, "Session " + sessionId + " is closed", cause);
    }
}
