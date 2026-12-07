package tn.examflow.session.v1.sessions;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.List;

@Component
public class ExpirySweeper {

    private final MongoTemplate mongoTemplate;

    public ExpirySweeper(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Scheduled(fixedDelay = 1000) // Toutes les 1 seconde
    public void sweepExpiredSessions() {
        Instant now = Instant.now();
        Query query = new Query(Criteria.where("status").is("OPEN").and("endsAt").lte(now));
        Update update = new Update().set("status", "CLOSED").set("closeReason", "EXPIRED");

        // Met à jour toutes les sessions expirées d'un coup
        mongoTemplate.updateMulti(query, update, Session.class);
        
        // (Plus tard, tu devras appeler EventBroadcaster ici pour prévenir Raid/Amine)
    }
}