package tn.examflow.session.v1.sessions;

import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.Optional;

public interface SessionRepository extends MongoRepository<Session, String> {
    Optional<Session> findByExamIdAndStudentId(String examId, String studentId);
}