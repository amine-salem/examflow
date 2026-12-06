package tn.examflow.session.v1.sessions;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class SessionService {

    private final SessionRepository repository;
    private final MongoTemplate mongoTemplate;

    public SessionService(SessionRepository repository, MongoTemplate mongoTemplate) {
        this.repository = repository;
        this.mongoTemplate = mongoTemplate;
    }

    public Session openSession(String sessionId, String examId, String studentId, long durationSeconds, Instant windowEnd) {
        // 1. Vérifier si elle existe déjà
        return repository.findById(sessionId).orElseGet(() -> {
            Instant now = Instant.now();
            // 2. Calculer la fin (le minimum entre maintenant + durée, et la fermeture de l'examen)
            Instant calculatedEnd = now.plus(durationSeconds, ChronoUnit.SECONDS);
            Instant endsAt = calculatedEnd.isBefore(windowEnd) ? calculatedEnd : windowEnd;

            if (endsAt.isBefore(now)) {
                throw new RuntimeException("FAILED_PRECONDITION: Exam window is already closed");
            }

            Session newSession = new Session();
            newSession.setSessionId(sessionId);
            newSession.setExamId(examId);
            newSession.setStudentId(studentId);
            newSession.setStatus("OPEN");
            newSession.setStartedAt(now);
            newSession.setEndsAt(endsAt);
            return repository.save(newSession);
        });
    }

    public Session closeSession(String sessionId, String reason) {
        Query query = new Query(Criteria.where("_id").is(sessionId).and("status").is("OPEN"));
        Update update = new Update().set("status", "CLOSED").set("closeReason", reason);

        // findAndModify garantit qu'un seul thread peut fermer la session
        Session closedSession = mongoTemplate.findAndModify(query, update, org.springframework.data.mongodb.core.FindAndModifyOptions.options().returnNew(true), Session.class);
        
        if (closedSession == null) {
            // Soit n'existe pas, soit déjà fermée
            return repository.findById(sessionId).orElseThrow(() -> new RuntimeException("NOT_FOUND"));
        }
        return closedSession;
    }

    public Session getSessionState(String sessionId) {
        return repository.findById(sessionId).orElseThrow(() -> new RuntimeException("NOT_FOUND"));
    }
}