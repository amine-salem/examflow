package tn.examflow.exam.port;

/** 404 {@code SESSION_NOT_FOUND}. Thrown by adapters on gRPC NOT_FOUND. */
public class SessionNotFound extends ExamFlowException {

    public SessionNotFound(String sessionId) {
        super(ErrorCode.SESSION_NOT_FOUND, "No session with id " + sessionId);
    }

    public SessionNotFound(String sessionId, Throwable cause) {
        super(ErrorCode.SESSION_NOT_FOUND, "No session with id " + sessionId, cause);
    }
}
