package tn.examflow.session.v1.monitoring;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.stereotype.Component;

@Component
public class MongoAlertStore implements AlertStore {

    @Document(collection = "alerts")
    static class AlertDoc {
        @Id String id;
        String sessionId;
        String examId;
        String studentId;
        String kind;
        int count;
        String message;
        Instant at;
    }

    private final MongoTemplate mongo;

    public MongoAlertStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void save(String sessionId, String examId, String studentId,
                     String kind, int count, String message, Instant at) {
        AlertDoc doc = new AlertDoc();
        doc.sessionId = sessionId;
        doc.examId = examId;
        doc.studentId = studentId;
        doc.kind = kind;
        doc.count = count;
        doc.message = message;
        doc.at = at;
        mongo.save(doc);
    }
}
