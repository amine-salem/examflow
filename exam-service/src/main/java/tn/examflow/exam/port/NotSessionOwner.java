package tn.examflow.exam.port;

/**
 * 403 {@code NOT_SESSION_OWNER}. The {@code X-Student-Id} header (or {@code studentId} query
 * parameter on a stream) does not match the student who owns the session. Also thrown by
 * adapters on gRPC PERMISSION_DENIED.
 */
public class NotSessionOwner extends ExamFlowException {

    public NotSessionOwner(String sessionId, String studentId) {
        super(ErrorCode.NOT_SESSION_OWNER,
                "Session " + sessionId + " does not belong to student " + studentId);
    }
}
