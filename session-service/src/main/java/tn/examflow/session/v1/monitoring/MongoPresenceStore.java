package tn.examflow.session.v1.monitoring;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;
import tn.examflow.session.v1.ActivityType;

@Component
public class MongoPresenceStore implements PresenceStore {

    @Document(collection = "presence")
    static class PresenceDoc {
        @Id String sessionId;
        String examId;
        String studentId;
        String state;
        Instant lastHeartbeatAt;
        int tabSwitches;
        int copies;
        int pastes;
    }

    private final MongoTemplate mongo;

    public MongoPresenceStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public RecordResult record(String sessionId, String examId, String studentId,
                               ActivityType type, Instant at) {
        PresenceDoc before = mongo.findById(sessionId, PresenceDoc.class);
        String previousState = before == null ? null : before.state;

        Update update = new Update()
                .set("lastHeartbeatAt", at)
                .set("state", "CONNECTED")
                .setOnInsert("examId", examId)
                .setOnInsert("studentId", studentId);
        switch (type) {
            case ACTIVITY_TYPE_TAB_HIDDEN -> update.inc("tabSwitches", 1);
            case ACTIVITY_TYPE_COPY -> update.inc("copies", 1);
            case ACTIVITY_TYPE_PASTE -> update.inc("pastes", 1);
            default -> { }
        }
        PresenceDoc d = mongo.findAndModify(
                Query.query(Criteria.where("_id").is(sessionId)), update,
                FindAndModifyOptions.options().upsert(true).returnNew(true),
                PresenceDoc.class);
        return new RecordResult(
                new Counters(d.tabSwitches, d.copies, d.pastes),
                previousState,
                d.state);
    }

    @Override
    public List<Snapshot> findConnectedWithLastHeartbeatBefore(Instant cutoff) {
        Query query = new Query(Criteria.where("state").is("CONNECTED")
                .and("lastHeartbeatAt").lt(cutoff));
        return mongo.find(query, PresenceDoc.class).stream()
                .map(d -> new Snapshot(d.sessionId, d.examId, d.studentId,
                        d.state, d.lastHeartbeatAt))
                .toList();
    }

    @Override
    public void markDisconnected(String sessionId) {
        mongo.updateFirst(
                Query.query(Criteria.where("_id").is(sessionId)),
                new Update().set("state", "DISCONNECTED"),
                PresenceDoc.class);
    }
}
