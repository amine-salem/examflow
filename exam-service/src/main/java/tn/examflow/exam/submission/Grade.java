package tn.examflow.exam.submission;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/**
 * A computed grade, waiting to be published to the registrar (table {@code grade}).
 *
 * <p><b>Shared with Talel.</b> Section 6.7 promises him this entity plus
 * {@link GradeRepository}; his publication job is the only thing that moves a grade out of
 * {@code PUBLISH_PENDING}. The transition methods live here so the state machine of decision 8
 * cannot be sidestepped by setting a field.
 *
 * <p>{@link Version} is the reason two runs of that job can never both publish: the second commit
 * fails with an optimistic-locking error instead of sending a duplicate SOAP call. The repository's
 * conditional updates are the other half of that guarantee.
 *
 * <p>{@code grade20} is a {@link BigDecimal} with 2 decimals. A double would make 14.5 unprintable
 * exactly and the SOAP contract pins {@code fractionDigits=2}.
 */
@Entity
@Table(name = "grade")
public class Grade implements Persistable<UUID> {

    /** The submission id, which is also the session id (decision 2). One grade per attempt. */
    @Id
    @Column(name = "submission_id")
    private UUID submissionId;

    @Column(name = "exam_id", nullable = false)
    private UUID examId;

    @Column(name = "student_id", nullable = false, length = 64)
    private String studentId;

    @Column(name = "course_code", nullable = false, length = 32)
    private String courseCode;

    @Column(name = "score", nullable = false, precision = 8, scale = 2)
    private BigDecimal score;

    @Column(name = "max_score", nullable = false, precision = 8, scale = 2)
    private BigDecimal maxScore;

    @Column(name = "grade20", nullable = false, precision = 4, scale = 2)
    private BigDecimal grade20;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private GradeStatus status;

    /** How many times publishing has been tried, for the 5 s / 10 s / 20 s ... backoff. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Why this class implements {@link Persistable}.
     *
     * <p>The id is assigned, not generated. Spring Data's {@code save()} decides between
     * {@code persist} and {@code merge} by asking whether the id is null, so with an assigned id it
     * always chooses {@code merge} - one wasted SELECT before every insert, and a silent no-op if
     * the row is gone. Telling it explicitly that a freshly built instance is new restores
     * {@code persist}. {@link Submission} does the same thing for the same reason.
     *
     * <p>Not serialised: {@code @Transient} is the JPA annotation, so the field is neither a column
     * nor part of the entity state.
     */
    @Transient
    private boolean isNew = true;

    @Override
    public UUID getId() {
        return submissionId;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    /** After a load or an insert the row exists, so later saves must be updates. */
    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    /** Required by JPA. */
    protected Grade() {
    }

    /**
     * A freshly computed grade.
     *
     * <p>It is created {@code COMPUTED} and handed straight to {@code PUBLISH_PENDING} by the
     * finalizer, as section 7 item 8 describes - {@code COMPUTED} exists so that a crash between
     * grading and queueing is visible rather than silently unpublished.
     */
    public Grade(UUID submissionId, UUID examId, String studentId, String courseCode,
                 BigDecimal score, BigDecimal maxScore, BigDecimal grade20) {
        this.submissionId = submissionId;
        this.examId = examId;
        this.studentId = studentId;
        this.courseCode = courseCode;
        this.score = score;
        this.maxScore = maxScore;
        this.grade20 = grade20;
        this.status = GradeStatus.COMPUTED;
        this.attempts = 0;
    }

    /** COMPUTED -> PUBLISH_PENDING: ready for Talel's job to pick up. */
    public void queueForPublishing(Instant now) {
        this.status = GradeStatus.PUBLISH_PENDING;
        this.nextAttemptAt = now;
    }

    /** PUBLISH_PENDING -> PUBLISHED. Re-publishing the same grade counts as success (decision 9). */
    public void markPublished(Instant publishedAt) {
        this.status = GradeStatus.PUBLISHED;
        this.publishedAt = publishedAt;
        this.lastError = null;
        this.nextAttemptAt = null;
    }

    /**
     * PUBLISH_PENDING -> PUBLISH_REJECTED: the registrar refused for a business reason, so there
     * is nothing to retry.
     */
    public void markRejected(String reason) {
        this.status = GradeStatus.PUBLISH_REJECTED;
        this.lastError = reason;
        this.nextAttemptAt = null;
        this.publishedAt = null;
        this.attempts = this.attempts + 1;
    }

    /**
     * Stays PUBLISH_PENDING and comes back later: the registrar could not be reached.
     *
     * <p>Backoff doubles from 5 s and is capped at 5 minutes, as section 11.3 specifies.
     */
    public void scheduleRetry(String error, Instant now) {
        this.attempts = this.attempts + 1;
        this.lastError = error;
        this.nextAttemptAt = now.plusSeconds(backoffSeconds(this.attempts));
    }

    /** 5, 10, 20, 40 ... seconds, never more than 5 minutes. */
    static long backoffSeconds(int attempts) {
        long seconds = 5L << Math.min(Math.max(attempts - 1, 0), 10);
        return Math.min(seconds, 300L);
    }

    public UUID getSubmissionId() {
        return submissionId;
    }

    public UUID getExamId() {
        return examId;
    }

    public String getStudentId() {
        return studentId;
    }

    public String getCourseCode() {
        return courseCode;
    }

    public BigDecimal getScore() {
        return score;
    }

    public BigDecimal getMaxScore() {
        return maxScore;
    }

    public BigDecimal getGrade20() {
        return grade20;
    }

    public GradeStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public long getVersion() {
        return version;
    }
}
