package tn.examflow.session.v1.monitoring;

import com.google.protobuf.Timestamp;
import io.grpc.Status;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import tn.examflow.session.v1.ActivityEvent;
import tn.examflow.session.v1.Alert;
import tn.examflow.session.v1.PresenceChanged;
import tn.examflow.session.v1.SessionEvent;
import tn.examflow.session.v1.Warning;
import tn.examflow.session.v1.monitoring.CheatPolicy.Decision;

@Service
public class ActivityProcessor {

    public record Result(int warnings, int alerts) {}

    private final SessionChecker sessions;
    private final PresenceStore store;
    private final AlertStore alertStore;
    private final CheatPolicy policy;
    private final EventBroadcaster broadcaster;
    private final Clock clock;

    public ActivityProcessor(SessionChecker sessions, PresenceStore store, AlertStore alertStore,
                             CheatPolicy policy, EventBroadcaster broadcaster, Clock clock) {
        this.sessions = sessions;
        this.store = store;
        this.alertStore = alertStore;
        this.policy = policy;
        this.broadcaster = broadcaster;
        this.clock = clock;
    }

    // Unknown = NOT_FOUND, closed = FAILED_PRECONDITION, other student = PERMISSION_DENIED
    public SessionChecker.Info validate(String sessionId, String studentId) {
        SessionChecker.Info info = sessions.check(sessionId);
        if (info.status() == SessionChecker.Status.UNKNOWN) {
            throw Status.NOT_FOUND.withDescription("unknown session").asRuntimeException();
        }
        if (info.status() == SessionChecker.Status.CLOSED) {
            throw Status.FAILED_PRECONDITION.withDescription("session closed").asRuntimeException();
        }
        if (!info.studentId().equals(studentId)) {
            throw Status.PERMISSION_DENIED.withDescription("not your session").asRuntimeException();
        }
        return info;
    }

    public Result process(ActivityEvent event) {
        SessionChecker.Info info = validate(event.getSessionId(), event.getStudentId());

        Instant now = clock.instant();
        PresenceStore.RecordResult recorded = store.record(event.getSessionId(), info.examId(),
                event.getStudentId(), event.getType(), now);
        PresenceStore.Counters c = recorded.counters();

        if (recorded.reconnected()) {
            sendPresence(event.getSessionId(), info.examId(), event.getStudentId(),
                    "CONNECTED", now);
        }

        int warnings = 0;
        int alerts = 0;
        switch (event.getType()) {
            case ACTIVITY_TYPE_TAB_HIDDEN -> {
                Decision d = policy.onTabSwitch(c.tabSwitches());
                if (d == Decision.WARNING) {
                    sendWarning(event, "TAB_SWITCH", c.tabSwitches(), now);
                    warnings++;
                } else if (d == Decision.ALERT) {
                    sendAlert(event, info.examId(), "TAB_SWITCH", c.tabSwitches(), now);
                    alerts++;
                }
            }
            case ACTIVITY_TYPE_PASTE -> {
                if (policy.onPaste(c.pastes()) == Decision.ALERT) {
                    sendAlert(event, info.examId(), "PASTE", c.pastes(), now);
                    alerts++;
                }
            }
            default -> { }
        }
        return new Result(warnings, alerts);
    }

    private void sendWarning(ActivityEvent e, String kind, int count, Instant now) {
        Warning w = Warning.newBuilder()
                .setSessionId(e.getSessionId()).setStudentId(e.getStudentId())
                .setKind(kind).setCount(count)
                .setMessage("Warning: " + kind + " x" + count)
                .setAt(ts(now)).build();
        SessionEvent ev = SessionEvent.newBuilder()
                .setSessionId(e.getSessionId()).setServerTime(ts(now)).setWarning(w).build();
        broadcaster.broadcastEvent(e.getSessionId(), ev);   // to the student
    }

    private void sendAlert(ActivityEvent e, String examId, String kind, int count, Instant now) {
        String message = "Alert: " + kind + " x" + count;
        Alert a = Alert.newBuilder()
                .setExamId(examId).setSessionId(e.getSessionId()).setStudentId(e.getStudentId())
                .setKind(kind).setLevel("CRITICAL").setCount(count)
                .setMessage(message)
                .setAt(ts(now)).build();
        SessionEvent ev = SessionEvent.newBuilder()
                .setSessionId(e.getSessionId()).setServerTime(ts(now)).setAlert(a).build();
        broadcaster.broadcastEvent(examId, ev);             // to the teacher
        alertStore.save(e.getSessionId(), examId, e.getStudentId(), kind, count, message, now);
    }

    private void sendPresence(String sessionId, String examId, String studentId,
                              String state, Instant now) {
        PresenceChanged p = PresenceChanged.newBuilder()
                .setExamId(examId).setSessionId(sessionId).setStudentId(studentId)
                .setState(state).setAt(ts(now)).build();
        SessionEvent ev = SessionEvent.newBuilder()
                .setSessionId(sessionId).setServerTime(ts(now)).setPresenceChanged(p).build();
        broadcaster.broadcastEvent(examId, ev);
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.newBuilder().setSeconds(i.getEpochSecond()).setNanos(i.getNano()).build();
    }
}
