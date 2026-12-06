package tn.examflow.exam.integration.session;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;
import tn.examflow.exam.port.*;

// Imports gRPC explicites
import tn.examflow.session.v1.OpenSessionRequest;
import tn.examflow.session.v1.GetSessionStateRequest;
import tn.examflow.session.v1.CloseSessionRequest;
import tn.examflow.session.v1.WatchRequest;
import tn.examflow.session.v1.SessionServiceGrpc;
import tn.examflow.session.v1.ActivityEvent;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
public class SessionGrpcAdapter implements SessionPort {

    @GrpcClient("session-service")
    private SessionServiceGrpc.SessionServiceBlockingStub blockingStub;

    @GrpcClient("session-service")
    private SessionServiceGrpc.SessionServiceStub asyncStub;

    @Override
    public SessionInfo open(String sessionId, String examId, String studentId, long durationSeconds, Instant windowEnd) {
        try {
            OpenSessionRequest request = OpenSessionRequest.newBuilder()
                    .setSessionId(sessionId)
                    .setExamId(examId)
                    .setStudentId(studentId)
                    .setDurationSeconds(durationSeconds)
                    .setWindowEnd(com.google.protobuf.Timestamp.newBuilder().setSeconds(windowEnd.getEpochSecond()).build())
                    .build();

            tn.examflow.session.v1.SessionInfo grpcInfo = blockingStub.withDeadlineAfter(2, TimeUnit.SECONDS).openSession(request);
            return mapToPortInfo(grpcInfo);

        } catch (StatusRuntimeException e) {
            throw mapException(e);
        }
    }

    @Override
    public SessionInfo getState(String sessionId) {
        try {
            GetSessionStateRequest request = GetSessionStateRequest.newBuilder().setSessionId(sessionId).build();
            tn.examflow.session.v1.SessionInfo grpcInfo = blockingStub.withDeadlineAfter(2, TimeUnit.SECONDS).getSessionState(request);
            return mapToPortInfo(grpcInfo);
        } catch (StatusRuntimeException e) {
            throw mapException(e);
        }
    }

    @Override
    public SessionInfo close(String sessionId) {
        try {
            CloseSessionRequest request = CloseSessionRequest.newBuilder().setSessionId(sessionId).build();
            blockingStub.withDeadlineAfter(2, TimeUnit.SECONDS).closeSession(request);
            return getState(sessionId); 
        } catch (StatusRuntimeException e) {
            throw mapException(e);
        }
    }

    @Override
    public Subscription watchSession(String sessionId, Listener listener) {
        WatchRequest request = WatchRequest.newBuilder().setSessionId(sessionId).build();
        
        StreamObserver<tn.examflow.session.v1.SessionEvent> observer = new StreamObserver<>() {
            @Override
            public void onNext(tn.examflow.session.v1.SessionEvent value) { 
                listener.onEvent(mapToPortEvent(value)); 
            }
            @Override
            public void onError(Throwable t) { listener.onError(t); }
            @Override
            public void onCompleted() { listener.onCompleted(); }
        };

        asyncStub.watchSession(request, observer);
        return () -> { };
    }

    @Override
    public Subscription watchExam(String examId, Listener listener) {
        WatchRequest request = WatchRequest.newBuilder().setExamId(examId).build();
        
        StreamObserver<tn.examflow.session.v1.SessionEvent> observer = new StreamObserver<>() {
            @Override
            public void onNext(tn.examflow.session.v1.SessionEvent value) { 
                listener.onEvent(mapToPortEvent(value)); 
            }
            @Override
            public void onError(Throwable t) { listener.onError(t); }
            @Override
            public void onCompleted() { listener.onCompleted(); }
        };

        asyncStub.watchSession(request, observer);
        return () -> { }; 
    }

    @Override
    public void sendActivity(String sessionId, String studentId, List<ActivityEvent> events) { }

    // --- MÉTHODES DE CONVERSION ---

    private SessionInfo mapToPortInfo(tn.examflow.session.v1.SessionInfo grpcInfo) {
        // On précise bien le Status d'Amine
        tn.examflow.exam.port.SessionPort.Status status = 
            grpcInfo.getStatus().equals("OPEN") ? 
            tn.examflow.exam.port.SessionPort.Status.OPEN : 
            tn.examflow.exam.port.SessionPort.Status.CLOSED;

        Instant startedAt = Instant.ofEpochSecond(grpcInfo.getStartedAt().getSeconds());
        Instant endsAt = Instant.ofEpochSecond(grpcInfo.getEndsAt().getSeconds());
        Instant serverTime = Instant.ofEpochSecond(grpcInfo.getServerTime().getSeconds());

        SessionEvent.CloseReason closeReason = null; 

        return new SessionInfo(
                grpcInfo.getSessionId(), grpcInfo.getExamId(), grpcInfo.getStudentId(),
                status, startedAt, endsAt, serverTime, grpcInfo.getRemainingMs(), closeReason
        );
    }

    private SessionEvent mapToPortEvent(tn.examflow.session.v1.SessionEvent grpcEvent) {
        Instant serverTime = Instant.ofEpochSecond(grpcEvent.getServerTime().getSeconds());
        
        if (grpcEvent.hasTimerTick()) {
            return new SessionEvent.TimerTick(
                grpcEvent.getSessionId(), 
                serverTime, 
                grpcEvent.getTimerTick().getRemainingMs(), 
                null 
            );
        } 
        else if (grpcEvent.hasWarning()) {
            return new SessionEvent.Warning(
                grpcEvent.getSessionId(), 
                serverTime, 
                null, 
                grpcEvent.getWarning().getCount(), 
                grpcEvent.getWarning().getMessage()
            );
        } 
        else if (grpcEvent.hasSessionClosed()) {
            return new SessionEvent.Closed(
                grpcEvent.getSessionId(), 
                serverTime, 
                null, 
                serverTime
            );
        }
        
        return null; 
    }

    private RuntimeException mapException(StatusRuntimeException e) {
        // On précise le Status.Code de gRPC
        io.grpc.Status.Code code = e.getStatus().getCode(); 
        String msg = e.getMessage() != null ? e.getMessage() : "Unknown gRPC error";
        
        switch (code) {
            case NOT_FOUND:
                return new SessionNotFound("unknown"); 
            case ALREADY_EXISTS:
                return new SessionConflict(msg); 
            case FAILED_PRECONDITION:
                return new SessionClosed("unknown");   
            case DEADLINE_EXCEEDED:
            case UNAVAILABLE:
                return new DependencyUnavailable(tn.examflow.exam.port.ErrorCode.SESSION_SERVICE_UNAVAILABLE, msg);    
            default:
                return new RuntimeException(e);
        }
    }
}
