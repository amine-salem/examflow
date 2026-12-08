package tn.examflow.exam.integration.registrar;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import tn.examflow.exam.port.ErrorCode;

/**
 * Cached registrar eligibility decision for {@code (student_id, course_code)}.
 * Used solely as fallback when {@code registrar-service} is unreachable (decision 10).
 */
@Entity
@Table(name = "eligibility_snapshot")
@IdClass(EligibilitySnapshotId.class)
public class EligibilitySnapshot {

    @Id
    @Column(name = "student_id", nullable = false, length = 64)
    private String studentId;

    @Id
    @Column(name = "course_code", nullable = false, length = 32)
    private String courseCode;

    @Column(name = "eligible", nullable = false)
    private boolean eligible;

    @Enumerated(EnumType.STRING)
    @Column(name = "fault_code", length = 32)
    private ErrorCode faultCode;

    @Column(name = "checked_at", nullable = false)
    private Instant checkedAt;

    protected EligibilitySnapshot() {
    }

    public static EligibilitySnapshot allowed(String studentId, String courseCode, Instant checkedAt) {
        EligibilitySnapshot snapshot = new EligibilitySnapshot();
        snapshot.studentId = studentId;
        snapshot.courseCode = courseCode;
        snapshot.eligible = true;
        snapshot.faultCode = null;
        snapshot.checkedAt = checkedAt;
        return snapshot;
    }

    public static EligibilitySnapshot denied(String studentId, String courseCode,
                                             ErrorCode faultCode, Instant checkedAt) {
        EligibilitySnapshot snapshot = new EligibilitySnapshot();
        snapshot.studentId = studentId;
        snapshot.courseCode = courseCode;
        snapshot.eligible = false;
        snapshot.faultCode = faultCode;
        snapshot.checkedAt = checkedAt;
        return snapshot;
    }

    public void updateAllowed(Instant checkedAt) {
        this.eligible = true;
        this.faultCode = null;
        this.checkedAt = checkedAt;
    }

    public void updateDenied(ErrorCode faultCode, Instant checkedAt) {
        this.eligible = false;
        this.faultCode = faultCode;
        this.checkedAt = checkedAt;
    }

    public String getStudentId() {
        return studentId;
    }

    public String getCourseCode() {
        return courseCode;
    }

    public boolean isEligible() {
        return eligible;
    }

    public ErrorCode getFaultCode() {
        return faultCode;
    }

    public Instant getCheckedAt() {
        return checkedAt;
    }
}
