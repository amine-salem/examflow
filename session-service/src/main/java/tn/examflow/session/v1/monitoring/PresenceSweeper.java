package tn.examflow.session.v1.monitoring;

import com.google.protobuf.Timestamp;
import java.time.Clock;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tn.examflow.session.v1.Alert;
import tn.examflow.session.v1.PresenceChanged;
import tn.examflow.session.v1.SessionEvent;
import tn.examflow.session.v1.Warning;
import tn.examflow.session.v1.sessions.SessionLookup;

/**
 * Marks students DISCONNECTED when heartbeats stop, and notifies both streams.
 *
 * <p>{@code @Scheduled(fixedDelay = 1000)} — every second after the previous run
 * finishes (plan Day 2). Does nothing during the configured startup grace so a
 * restart does not raise false disconnected alerts (demo step 6). Closed sessions
 * are skipped via {@link SessionLookup} so ending an exam does not raise a
 * DISCONNECTED warning/alert.
 */
@Component
public class PresenceSweeper {

    private final PresenceStore presenceStore;
    private final AlertStore alertStore;
    private final EventBroadcaster broadcaster;
    private final SessionLookup sessionLookup;
    private final MonitoringProperties properties;
    private final Clock clock;
    private final Instant startedAt;

    public PresenceSweeper(PresenceStore presenceStore, AlertStore alertStore,
                           EventBroadcaster broadcaster, SessionLookup sessionLookup,
                           MonitoringProperties properties, Clock clock) {
        this.presenceStore = presenceStore;
        this.alertStore = alertStore;
        this.broadcaster = broadcaster;
        this.sessionLookup = sessionLookup;
        this.properties = properties;
        this.clock = clock;
        this.startedAt = clock.instant();
    }

    @Scheduled(fixedDelay = 1000)
    public void sweep() {
        Instant now = clock.instant();
        if (now.isBefore(startedAt.plus(properties.getStartupGrace()))) {
            return;
        }

        Instant cutoff = now.minus(properties.getHeartbeatTimeout());
        for (PresenceStore.Snapshot snap : presenceStore.findConnectedWithLastHeartbeatBefore(cutoff)) {
            if (!sessionLookup.isOpen(snap.sessionId())) {
                continue;
            }
            presenceStore.markDisconnected(snap.sessionId());
            publishDisconnected(snap, now);
        }
    }

    private void publishDisconnected(PresenceStore.Snapshot snap, Instant now) {
        String kind = "DISCONNECTED";
        int count = 1;
        String message = "Student disconnected (no heartbeat)";

        Warning warning = Warning.newBuilder()
                .setSessionId(snap.sessionId()).setStudentId(snap.studentId())
                .setKind(kind).setCount(count).setMessage(message)
                .setAt(ts(now)).build();
        broadcaster.broadcastEvent(snap.sessionId(), SessionEvent.newBuilder()
                .setSessionId(snap.sessionId()).setServerTime(ts(now)).setWarning(warning).build());

        Alert alert = Alert.newBuilder()
                .setExamId(snap.examId()).setSessionId(snap.sessionId())
                .setStudentId(snap.studentId())
                .setKind(kind).setLevel("ALERT").setCount(count).setMessage(message)
                .setAt(ts(now)).build();
        broadcaster.broadcastEvent(snap.examId(), SessionEvent.newBuilder()
                .setSessionId(snap.sessionId()).setServerTime(ts(now)).setAlert(alert).build());
        alertStore.save(snap.sessionId(), snap.examId(), snap.studentId(),
                kind, count, message, now);

        PresenceChanged presence = PresenceChanged.newBuilder()
                .setExamId(snap.examId()).setSessionId(snap.sessionId())
                .setStudentId(snap.studentId())
                .setState("DISCONNECTED").setAt(ts(now)).build();
        broadcaster.broadcastEvent(snap.examId(), SessionEvent.newBuilder()
                .setSessionId(snap.sessionId()).setServerTime(ts(now))
                .setPresenceChanged(presence).build());
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.newBuilder().setSeconds(i.getEpochSecond()).setNanos(i.getNano()).build();
    }
}
