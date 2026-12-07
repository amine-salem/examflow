package tn.examflow.session.v1.monitoring;

import org.springframework.stereotype.Component;
import tn.examflow.session.v1.sessions.SessionRepository;

@Component
public class MongoSessionChecker implements SessionChecker {

    private final SessionRepository repository;

    public MongoSessionChecker(SessionRepository repository) {
        this.repository = repository;
    }

    @Override
    public Info check(String sessionId) {
        return repository.findById(sessionId)
                .map(s -> new Info(
                        "OPEN".equals(s.getStatus()) ? Status.OPEN : Status.CLOSED,
                        s.getExamId(), s.getStudentId()))
                .orElse(new Info(Status.UNKNOWN, null, null));
    }
}
