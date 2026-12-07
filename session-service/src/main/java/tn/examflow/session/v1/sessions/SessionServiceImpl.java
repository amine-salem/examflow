package tn.examflow.session.v1.sessions;

import io.grpc.stub.StreamObserver;
import net.devh.boot.grpc.server.service.GrpcService;
import tn.examflow.session.v1.*;
import tn.examflow.session.v1.monitoring.EventBroadcasterImpl;

import java.time.Duration;
import java.time.Instant;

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
            responseObserver.onError(e); // L'erreur sera gérée par le @GrpcAdvice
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
    public void watchSession(WatchRequest request, StreamObserver<SessionEvent> responseObserver) {
        String sessionId = request.getSessionId();
        
        // On s'enregistre pour recevoir les événements du Ticker
        broadcaster.register(sessionId, event -> {
            synchronized (responseObserver) {
                responseObserver.onNext(event); // ENVOI SYNCHRONISÉ (Règle d'or du PDF)
            }
        });

        // Quand le client se déconnecte, on nettoie
        if (responseObserver instanceof io.grpc.stub.ServerCallStreamObserver) {
            ((io.grpc.stub.ServerCallStreamObserver<SessionEvent>) responseObserver).setOnCancelHandler(() -> {
                broadcaster.unregister(sessionId);
            });
        }
    }

    // Méthode utilitaire pour transformer notre classe Session en objet gRPC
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