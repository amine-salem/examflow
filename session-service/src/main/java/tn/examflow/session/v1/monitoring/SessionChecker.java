package tn.examflow.session.v1.monitoring;

public interface SessionChecker {

    enum Status { UNKNOWN, OPEN, CLOSED }

    record Info(Status status, String examId, String studentId) {}

    Info check(String sessionId);
}
