package tn.examflow.exam.integration.session;

import com.google.protobuf.Timestamp;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ClientCallStreamObserver;
import io.grpc.stub.ClientResponseObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import net.devh.boot.grpc.client.inject.GrpcClient;

import tn.examflow.exam.port.DependencyUnavailable;
import tn.examflow.exam.port.ErrorCode;
import tn.examflow.exam.port.NotSessionOwner;
import tn.examflow.exam.port.SessionClosed;
import tn.examflow.exam.port.SessionConflict;
import tn.examflow.exam.port.SessionEvent;
import tn.examflow.exam.port.SessionNotFound;
import tn.examflow.exam.port.SessionPort;

import tn.examflow.session.v1.CloseSessionRequest;
import tn.examflow.session.v1.CloseSessionResponse;
import tn.examflow.session.v1.GetSessionStateRequest;
import tn.examflow.session.v1.OpenSessionRequest;
import tn.examflow.session.v1.SessionServiceGrpc;
import tn.examflow.session.v1.WatchRequest;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Speaks gRPC to session-service so that the exam-service core never has to.
 *
 * <p>Originally written by Abedorahmen (plan section 9). Repaired by Amine on Day 4; the
 * defects are listed on PR #14.
 *
 * <p>{@code @Profile("!fake-session")} is not decoration. {@code FakeSessionPort} is
 * {@code @Profile("fake-session")}, so without the negation both beans exist at once under that
 * profile and the context fails with "expected single matching bean but found 2". The two names
 * must therefore stay in lockstep: rename one and this class silently collides with it again.
 *
 * <p>Note the negated profile is {@code fake-session}, not {@code fake}. That is what lets
 * {@code fake-registrar} run this real adapter while eligibility is still faked, which is the
 * only way to demo live ticks before Talel's SOAP adapter exists.
 *
 * <p>No {@code StatusRuntimeException} may leave this class: {@code contracts/errors.md} makes
 * that the adapter's job, because the business code does not know gRPC types exist.
 */
@Component
@Profile("!fake-session")
public class SessionGrpcAdapter implements SessionPort {

    private static final Logger log = LoggerFactory.getLogger(SessionGrpcAdapter.class);

    /** Section 6.3: a 2-second deadline on unary calls, never on streams. */
    private static final long UNARY_DEADLINE_SECONDS = 2;

    // net.devh injects @GrpcClient into fields and setters, not constructor parameters,
    // so field injection here is the library's shape rather than a choice.
    @GrpcClient("session-service")
    private SessionServiceGrpc.SessionServiceBlockingStub blockingStub;

    @GrpcClient("session-service")
    private SessionServiceGrpc.SessionServiceStub asyncStub;

    // ------------------------------------------------------------------ unary calls

    @Override
    public SessionInfo open(String sessionId, String examId, String studentId,
                            long durationSeconds, Instant windowEnd) {
        OpenSessionRequest request = OpenSessionRequest.newBuilder()
                .setSessionId(sessionId)
                .setExamId(examId)
                .setStudentId(studentId)
                .setDurationSeconds(durationSeconds)
                .setWindowEnd(toTimestamp(windowEnd))
                .build();
        try {
            return toPortInfo(unary().openSession(request));
        } catch (StatusRuntimeException e) {
            throw translate(e, sessionId, studentId);
        }
    }

    @Override
    public SessionInfo getState(String sessionId) {
        GetSessionStateRequest request = GetSessionStateRequest.newBuilder()
                .setSessionId(sessionId)
                .build();
        try {
            return toPortInfo(unary().getSessionState(request));
        } catch (StatusRuntimeException e) {
            throw translate(e, sessionId, null);
        }
    }

    @Override
    public SessionInfo close(String sessionId) {
        try {
            CloseSessionResponse response = unary().closeSession(
                    CloseSessionRequest.newBuilder().setSessionId(sessionId).build());
            if (!response.getSuccess()) {
                throw new SessionConflict("session-service refused to close session " + sessionId);
            }
            // CloseSession answers only {success}, while SessionPort.close returns SessionInfo,
            // so the state has to be read back. Safe because CloseSession is idempotent and
            // GetSessionState still answers for a closed session (section 6.3).
            return getState(sessionId);
        } catch (StatusRuntimeException e) {
            throw translate(e, sessionId, null);
        }
    }

    @Override
    public void sendActivity(String sessionId, String studentId, List<ActivityEvent> events) {
        // Deliberately unimplemented, and deliberately loud about it. Section 6.3 puts
        // SendActivityEvents on MonitoringService in monitoring.proto (Raid), not on
        // SessionService, so the session stub cannot carry these events at all. Returning
        // normally here would silently discard every tab switch, paste and heartbeat while
        // the endpoint answered 204 - the anti-cheat feature would demo as working and
        // record nothing.
        throw new UnsupportedOperationException(
                "sendActivity belongs to MonitoringService in monitoring.proto (owner: Raid); "
                        + "SessionGrpcAdapter only speaks SessionService. "
                        + events.size() + " event(s) for session " + sessionId + " were not sent.");
    }

    // ----------------------------------------------------------------- server streams

    @Override
    public Subscription watchSession(String sessionId, Listener listener) {
        return watch(WatchRequest.newBuilder().setSessionId(sessionId).build(), listener, sessionId);
    }

    @Override
    public Subscription watchExam(String examId, Listener listener) {
        // One RPC with a oneof scope serves both, per session.proto.
        return watch(WatchRequest.newBuilder().setExamId(examId).build(), listener, null);
    }

    /**
     * Opens a watch stream and returns a subscription that really cancels it.
     *
     * <p>The previous implementation returned {@code () -> { }}, so every abandoned browser
     * tab left a stream open in session-service forever. Cancelling needs the
     * {@link ClientCallStreamObserver} handed to {@code beforeStart}, which is why this uses
     * {@link ClientResponseObserver} rather than a plain {@code StreamObserver}.
     */
    private Subscription watch(WatchRequest request, Listener listener, String sessionId) {
        AtomicReference<ClientCallStreamObserver<WatchRequest>> call = new AtomicReference<>();
        AtomicBoolean cancelledByUs = new AtomicBoolean(false);

        ClientResponseObserver<WatchRequest, tn.examflow.session.v1.SessionEvent> observer =
                new ClientResponseObserver<>() {

                    @Override
                    public void beforeStart(ClientCallStreamObserver<WatchRequest> requestStream) {
                        call.set(requestStream);
                    }

                    @Override
                    public void onNext(tn.examflow.session.v1.SessionEvent value) {
                        SessionEvent mapped = toPortEvent(value);
                        if (mapped != null) {
                            listener.onEvent(mapped);
                        }
                    }

                    @Override
                    public void onError(Throwable t) {
                        // Our own cancel comes back as CANCELLED. That is a normal shutdown,
                        // not a failure, so it must not reach the page as an "unavailable".
                        if (cancelledByUs.get()) {
                            listener.onCompleted();
                            return;
                        }
                        listener.onError(t instanceof StatusRuntimeException sre
                                ? translate(sre, sessionId, null)
                                : t);
                    }

                    @Override
                    public void onCompleted() {
                        listener.onCompleted();
                    }
                };

        asyncStub.watchSession(request, observer);

        return () -> {
            if (cancelledByUs.compareAndSet(false, true)) {
                ClientCallStreamObserver<WatchRequest> stream = call.get();
                if (stream != null) {
                    stream.cancel("subscriber closed the stream", null);
                }
            }
        };
    }

    // --------------------------------------------------------------------- mapping

    private SessionServiceGrpc.SessionServiceBlockingStub unary() {
        return blockingStub.withDeadlineAfter(UNARY_DEADLINE_SECONDS, TimeUnit.SECONDS);
    }

    // Package-private rather than private: SessionGrpcAdapterTest drives the mapping
    // directly, with no Spring context and no gRPC server.
    SessionInfo toPortInfo(tn.examflow.session.v1.SessionInfo info) {
        Status status = parseEnum(Status.class, info.getStatus(), "SessionInfo.status");
        return new SessionInfo(
                info.getSessionId(),
                info.getExamId(),
                info.getStudentId(),
                status == null ? Status.CLOSED : status,
                toInstant(info.getStartedAt()),
                toInstant(info.getEndsAt()),
                toInstant(info.getServerTime()),
                info.getRemainingMs(),
                parseEnum(SessionEvent.CloseReason.class, info.getCloseReason(),
                        "SessionInfo.close_reason"));
    }

    /**
     * Translates one protobuf event into the sealed {@link SessionEvent} hierarchy.
     *
     * <p>A {@code switch} <em>expression</em> over {@code PayloadCase} on purpose: it will not
     * compile if session.proto gains a sixth payload, whereas the if/else chain this replaces
     * fell through to {@code return null} and dropped {@code Alert} and {@code PresenceChanged}
     * on the floor.
     */
    SessionEvent toPortEvent(tn.examflow.session.v1.SessionEvent event) {
        String sid = event.getSessionId();
        Instant serverTime = toInstant(event.getServerTime());

        return switch (event.getPayloadCase()) {
            case TIMER_TICK -> new SessionEvent.TimerTick(
                    sid, serverTime, event.getTimerTick().getRemainingMs(),
                    // session.proto's TimerTick carries no ends_at. Adding it is additive and
                    // needs its own contract PR; until then the page keeps the endsAt it was
                    // given by POST /exams/{id}/start.
                    null);

            case WARNING -> new SessionEvent.Warning(
                    sid, serverTime,
                    parseEnum(SessionEvent.Kind.class, event.getWarning().getKind(), "Warning.kind"),
                    event.getWarning().getCount(),
                    event.getWarning().getMessage());

            case SESSION_CLOSED -> new SessionEvent.Closed(
                    sid, serverTime,
                    parseEnum(SessionEvent.CloseReason.class,
                            event.getSessionClosed().getReason(), "SessionClosed.reason"),
                    toInstant(event.getSessionClosed().getClosedAt()));

            case ALERT -> new SessionEvent.Alert(
                    sid, serverTime,
                    event.getAlert().getExamId(),
                    event.getAlert().getStudentId(),
                    parseEnum(SessionEvent.Kind.class, event.getAlert().getKind(), "Alert.kind"),
                    parseEnum(SessionEvent.Level.class, event.getAlert().getLevel(), "Alert.level"));

            case PRESENCE_CHANGED -> new SessionEvent.PresenceChanged(
                    sid, serverTime,
                    event.getPresenceChanged().getExamId(),
                    event.getPresenceChanged().getStudentId(),
                    parseEnum(SessionEvent.PresenceState.class,
                            event.getPresenceChanged().getState(), "PresenceChanged.state"));

            case PAYLOAD_NOT_SET -> {
                log.warn("session-service sent a SessionEvent with no payload for session {}", sid);
                yield null;
            }
        };
    }

    /**
     * gRPC status to domain exception, per the table in {@code contracts/errors.md}.
     *
     * <p>{@code PERMISSION_DENIED} was previously unmapped and fell through to a bare
     * {@code RuntimeException}, which leaked the gRPC type upward and produced a 500 with no
     * {@code code} where the contract requires 403 {@code NOT_SESSION_OWNER}.
     */
    RuntimeException translate(StatusRuntimeException e, String sessionId, String studentId) {
        String detail = e.getStatus().getDescription() != null
                ? e.getStatus().getDescription()
                : e.getStatus().getCode().name();

        return switch (e.getStatus().getCode()) {
            case NOT_FOUND -> new SessionNotFound(sessionId, e);
            case ALREADY_EXISTS -> new SessionConflict(detail, e);
            case FAILED_PRECONDITION -> new SessionClosed(sessionId, e);
            case PERMISSION_DENIED -> new NotSessionOwner(sessionId, studentId);
            case UNAVAILABLE, DEADLINE_EXCEEDED -> new DependencyUnavailable(
                    ErrorCode.SESSION_SERVICE_UNAVAILABLE, detail, e);
            // Anything else is still a dependency failure as far as the caller is concerned:
            // a 503 with a code beats a 500 with none, and the gRPC type stays in here.
            default -> {
                log.warn("unmapped gRPC status {} from session-service: {}",
                        e.getStatus().getCode(), detail);
                yield new DependencyUnavailable(ErrorCode.SESSION_SERVICE_UNAVAILABLE, detail, e);
            }
        };
    }

    // ------------------------------------------------------------------- primitives

    /** Keeps nanoseconds. The previous version truncated every timestamp to whole seconds. */
    static Instant toInstant(Timestamp ts) {
        if (ts == null || (ts.getSeconds() == 0 && ts.getNanos() == 0)) {
            return null;   // protobuf's unset Timestamp, not the Unix epoch
        }
        return Instant.ofEpochSecond(ts.getSeconds(), ts.getNanos());
    }

    static Timestamp toTimestamp(Instant instant) {
        if (instant == null) {
            return Timestamp.getDefaultInstance();
        }
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }

    /**
     * session.proto carries status, kind, level, state and reason as strings, so they have to
     * be parsed back into the port's enums. Blank means genuinely absent; an unrecognised value
     * is logged rather than thrown, because killing a live exam stream over one bad field would
     * be worse for the student than one missing label.
     */
    private static <E extends Enum<E>> E parseEnum(Class<E> type, String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, raw.trim());
        } catch (IllegalArgumentException ex) {
            log.warn("session-service sent an unknown value {} for {}", raw, field);
            return null;
        }
    }
}
