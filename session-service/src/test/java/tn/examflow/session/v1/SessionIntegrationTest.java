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
import tn.examflow.session.v1.sessions.SessionRepository;
import tn.examflow.session.v1.sessions.SessionServiceImpl;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class SessionIntegrationTest {

    @Rule
    public final GrpcCleanupRule grpcCleanup = new GrpcCleanupRule();

    @Autowired
    private SessionServiceImpl sessionService; // Ton implémentation

    @Autowired
    private SessionRepository sessions;

    private ManagedChannel channel;
    private SessionServiceGrpc.SessionServiceBlockingStub blockingStub;

    /**
     * A fresh id per run, and the reason matters.
     *
     * <p>This test talks to the developer's real MongoDB, so anything it leaves behind is
     * seen by the next run. With the original hardcoded ids that bit twice over:
     *
     * <ul>
     *   <li>the first run left a document; an hour later {@code ExpirySweeper} marked it
     *       CLOSED; and because {@code OpenSession} is idempotent every later run got that
     *       stale CLOSED session back and failed with
     *       {@code expected: <OPEN> but was: <CLOSED>} - permanently, until someone found and
     *       deleted the document by hand;</li>
     *   <li>and {@code exam_student_idx} is <strong>unique</strong> on
     *       {@code (examId, studentId)}, so merely changing the session id was not enough -
     *       the second run hit a duplicate key and the call failed with gRPC
     *       {@code UNKNOWN}.</li>
     * </ul>
     *
     * <p>Hence all three ids are per-run, and {@link #tearDown()} removes what was created.
     */
    private final String runId = UUID.randomUUID().toString();
    private final String sessionId = "test-session-" + runId;
    private final String examId = "exam-" + runId;
    private final String studentId = "student-" + runId;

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
        // Leave the database as it was found; see the note on runId.
        sessions.deleteById(sessionId);
    }

    @Test
    void testOpenSessionAndGetState() {
        // 1. OpenSession
        OpenSessionRequest request = OpenSessionRequest.newBuilder()
                .setSessionId(sessionId)
                .setExamId(examId)
                .setStudentId(studentId)
                .setDurationSeconds(3600)
                .setWindowEnd(com.google.protobuf.Timestamp.newBuilder().setSeconds(System.currentTimeMillis() / 1000 + 7200))
                .build();

        SessionInfo response = blockingStub.openSession(request);
        assertEquals(sessionId, response.getSessionId());
        assertEquals("OPEN", response.getStatus());

        // 2. GetSessionState
        GetSessionStateRequest getReq = GetSessionStateRequest.newBuilder().setSessionId(sessionId).build();
        SessionInfo state = blockingStub.getSessionState(getReq);
        assertEquals(sessionId, state.getSessionId());
    }

    @Test
    void testNotFound() {
        GetSessionStateRequest getReq = GetSessionStateRequest.newBuilder().setSessionId("invalid-id").build();
        // On s'attend à une exception (NOT_FOUND géré par ton GrpcExceptionHandler)
        assertThrows(io.grpc.StatusRuntimeException.class, () -> blockingStub.getSessionState(getReq));
    }
}