package tn.examflow.session.v1.sessions;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tn.examflow.session.v1.SessionEvent;
import tn.examflow.session.v1.TimerTick;
import tn.examflow.session.v1.monitoring.EventBroadcasterImpl;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Component
public class Ticker {

    private final MongoTemplate mongoTemplate;
    private final EventBroadcasterImpl broadcaster;

    public Ticker(MongoTemplate mongoTemplate, EventBroadcasterImpl broadcaster) {
        this.mongoTemplate = mongoTemplate;
        this.broadcaster = broadcaster;
    }

    @Scheduled(cron = "* * * * * *") 
    public void sendTicks() {
        Query query = new Query(Criteria.where("status").is("OPEN"));
        List<Session> openSessions = mongoTemplate.find(query, Session.class);

        for (Session session : openSessions) {
            long remaining = Math.max(0, Duration.between(Instant.now(), session.getEndsAt()).toMillis());
            
            SessionEvent event = SessionEvent.newBuilder()
                    .setSessionId(session.getSessionId())
                    .setTimerTick(TimerTick.newBuilder().setRemainingMs(remaining).build())
                    .build();
            
            broadcaster.broadcastEvent(session.getSessionId(), event);
        }
    }
}