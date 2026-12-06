package tn.examflow.session.v1;

import io.grpc.ManagedChannel;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.testing.GrpcCleanupRule;
import org.junit.Rule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tn.examflow.session.v1.sessions.SessionServiceImpl;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class SessionIntegrationTest {

    @Rule
    public final GrpcCleanupRule grpcCleanup = new GrpcCleanupRule();

    @Autowired
    private SessionServiceImpl sessionService; // Ton implémentation

    private ManagedChannel channel;
    private SessionServiceGrpc.SessionServiceBlockingStub blockingStub;

    @BeforeEach
    void setUp() throws Exception {
        String serverName = InProcessServerBuilder.generateName();
        
        // Démarre le serveur en mémoire avec ton service
        grpcCleanup.register(InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(sessionService)
                .build().start());

        // Crée le client en mémoire
        channel = grpcCleanup.register(InProcessChannelBuilder.forName(serverName).directExecutor().build());
        blockingStub = SessionServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        if (channel != null) {
            channel.shutdown().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void testOpenSessionAndGetState() {
        // 1. OpenSession
        OpenSessionRequest request = OpenSessionRequest.newBuilder()
                .setSessionId("test-session-1")
                .setExamId("exam-1")
                .setStudentId("student-1")
                .setDurationSeconds(3600)
                .setWindowEnd(com.google.protobuf.Timestamp.newBuilder().setSeconds(System.currentTimeMillis() / 1000 + 7200))
                .build();

        SessionInfo response = blockingStub.openSession(request);
        assertEquals("test-session-1", response.getSessionId());
        assertEquals("OPEN", response.getStatus());

        // 2. GetSessionState
        GetSessionStateRequest getReq = GetSessionStateRequest.newBuilder().setSessionId("test-session-1").build();
        SessionInfo state = blockingStub.getSessionState(getReq);
        assertEquals("test-session-1", state.getSessionId());
    }

    @Test
    void testNotFound() {
        GetSessionStateRequest getReq = GetSessionStateRequest.newBuilder().setSessionId("invalid-id").build();
        // On s'attend à une exception (NOT_FOUND géré par ton GrpcExceptionHandler)
        assertThrows(io.grpc.StatusRuntimeException.class, () -> blockingStub.getSessionState(getReq));
    }
}