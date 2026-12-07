package tn.examflow.session.v1.sessions;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;

@Document(collection = "sessions")
@CompoundIndexes({
    @CompoundIndex(name = "exam_student_idx", def = "{'examId': 1, 'studentId': 1}", unique = true),
    @CompoundIndex(name = "status_endsAt_idx", def = "{'status': 1, 'endsAt': 1}")
})
public class Session {
    @Id
    private String sessionId;
    private String examId;
    private String studentId;
    private String status; // OPEN, CLOSED
    private Instant startedAt;
    private Instant endsAt;
    private String closeReason;

    // Getters et Setters (Tu peux utiliser l'extension Lombok @Data, sinon génère-les avec Alt+Insert dans VS Code)
    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }
    public String getExamId() { return examId; }
    public void setExamId(String examId) { this.examId = examId; }
    public String getStudentId() { return studentId; }
    public void setStudentId(String studentId) { this.studentId = studentId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getEndsAt() { return endsAt; }
    public void setEndsAt(Instant endsAt) { this.endsAt = endsAt; }
    public String getCloseReason() { return closeReason; }
    public void setCloseReason(String closeReason) { this.closeReason = closeReason; }
}