package tn.examflow.session.v1.sessions;

import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import net.devh.boot.grpc.server.service.GrpcService;
import tn.examflow.session.v1.*;
import tn.examflow.session.v1.monitoring.EventBroadcasterImpl;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Consumer;

@GrpcService
public class SessionServiceImpl extends SessionServiceGrpc.SessionServiceImplBase {

    private final SessionService sessionService;
    private final EventBroadcasterImpl broadcaster;

    public SessionServiceImpl(SessionService sessionService, EventBroadcasterImpl broadcaster) {
        this.sessionService = sessionService;
        this.broadcaster = broadcaster;
    }

    @Override
    public void openSession(OpenSessionRequest request, StreamObserver<SessionInfo> responseObserver) {
        try {
            Session session = sessionService.openSession(
                    request.getSessionId(), request.getExamId(), request.getStudentId(),
                    request.getDurationSeconds(), Instant.ofEpochSecond(request.getWindowEnd().getSeconds())
            );
            responseObserver.onNext(mapToSessionInfo(session));
            responseObserver.onCompleted();
        } catch (Exception e) {
            responseObserver.onError(e); 
        }
    }

    @Override
    public void getSessionState(GetSessionStateRequest request, StreamObserver<SessionInfo> responseObserver) {
        try {
            Session session = sessionService.getSessionState(request.getSessionId());
            responseObserver.onNext(mapToSessionInfo(session));
            responseObserver.onCompleted();
        } catch (Exception e) {
            responseObserver.onError(e);
        }
    }

    @Override
    public void closeSession(CloseSessionRequest request, StreamObserver<CloseSessionResponse> responseObserver) {
        try {
            sessionService.closeSession(request.getSessionId(), "SUBMITTED");
            responseObserver.onNext(CloseSessionResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            responseObserver.onError(e);
        }
    }

    @Override
    public void watchSession(WatchRequest request, StreamObserver<tn.examflow.session.v1.SessionEvent> responseObserver) {
        // WatchRequest carries a `oneof scope { session_id = 1; exam_id = 2; }`. Reading
        // getSessionId() unconditionally returns "" for an exam-scoped watch, so the
        // teacher's stream used to register under the empty key and never receive the
        // alerts that ActivityProcessor and PresenceSweeper broadcast under the exam id.
        String key = request.getScopeCase() == WatchRequest.ScopeCase.EXAM_ID
                ? request.getExamId()
                : request.getSessionId();

        // On crée l'auditeur avec le nom complet pour éviter le conflit
        Consumer<tn.examflow.session.v1.SessionEvent> listener = event -> {
            synchronized (responseObserver) {
                responseObserver.onNext(event);
            }
        };

        // On l'enregistre
        broadcaster.register(key, listener);

        // Quand le client se déconnecte, on nettoie
        if (responseObserver instanceof ServerCallStreamObserver) {
            ((ServerCallStreamObserver<tn.examflow.session.v1.SessionEvent>) responseObserver).setOnCancelHandler(() -> {
                broadcaster.unregister(key, listener);
            });
        }
    }

    private SessionInfo mapToSessionInfo(Session session) {
        long remainingMs = Math.max(0, Duration.between(Instant.now(), session.getEndsAt()).toMillis());
        return SessionInfo.newBuilder()
                .setSessionId(session.getSessionId())
                .setExamId(session.getExamId())
                .setStudentId(session.getStudentId())
                .setStatus(session.getStatus())
                .setStartedAt(com.google.protobuf.Timestamp.newBuilder().setSeconds(session.getStartedAt().getEpochSecond()).build())
                .setEndsAt(com.google.protobuf.Timestamp.newBuilder().setSeconds(session.getEndsAt().getEpochSecond()).build())
                .setServerTime(com.google.protobuf.Timestamp.newBuilder().setSeconds(Instant.now().getEpochSecond()).build())
                .setRemainingMs(remainingMs)
                .setCloseReason(session.getCloseReason() != null ? session.getCloseReason() : "")
                .build();
    }
}