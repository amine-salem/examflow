package tn.examflow.exam.exam;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * An exam (table {@code exam}).
 *
 * <p><b>There is no status column.</b> Decision 3 computes the status from the dates, which is why
 * {@link #statusAt(Instant)} takes the instant as a parameter instead of the entity holding a
 * {@link java.time.Clock}: an entity that could read the current time would be untestable without
 * mocking, and {@code CLAUDE.md} forbids {@code Instant.now()} anyway. The caller passes
 * {@code Instant.now(clock)} from its injected clock.
 */
@Entity
@Table(name = "exam")
public class Exam {

    @Id
    private UUID id;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "course_code", nullable = false, length = 32)
    private String courseCode;

    @Column(name = "opens_at", nullable = false)
    private Instant opensAt;

    @Column(name = "closes_at", nullable = false)
    private Instant closesAt;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    /**
     * A {@link Set}, not a {@link java.util.List}, and that is load-bearing.
     *
     * <p>{@code GET /exams/{id}} needs the exam, its questions and their choices in one fetch
     * graph. Hibernate refuses to fetch-join two un-indexed {@code List}s in a single query - it
     * throws {@code MultipleBagFetchException} at startup, not at request time - so if both this
     * collection and {@code Question.choices} were lists the service would not boot. A {@code Set}
     * with {@code @OrderBy} keeps the teacher's ordering without being a bag.
     */
    @OneToMany(mappedBy = "exam", cascade = CascadeType.ALL, orphanRemoval = true,
            fetch = FetchType.LAZY)
    @OrderBy("position ASC")
    private Set<Question> questions = new LinkedHashSet<>();

    /** Required by JPA. */
    protected Exam() {
    }

    public Exam(String title, String courseCode, Instant opensAt, Instant closesAt,
                int durationMinutes) {
        this.id = UUID.randomUUID();
        this.title = title;
        this.courseCode = courseCode;
        this.opensAt = opensAt;
        this.closesAt = closesAt;
        this.durationMinutes = durationMinutes;
    }

    /**
     * The status at a given instant (decision 3).
     *
     * <p>Boundaries: at exactly {@code opensAt} the exam is already {@code OPEN}, and at exactly
     * {@code closesAt} it is already {@code CLOSED}. So the open window is {@code [opensAt,
     * closesAt)} - half-open, which is what makes "before opensAt it is PLANNED, between the dates
     * OPEN, after closesAt CLOSED" total with no instant falling through.
     */
    public ExamStatus statusAt(Instant now) {
        if (now.isBefore(opensAt)) {
            return ExamStatus.PLANNED;
        }
        if (now.isBefore(closesAt)) {
            return ExamStatus.OPEN;
        }
        return ExamStatus.CLOSED;
    }

    /** Decision 6: an exam and its questions can only be changed while it is still PLANNED. */
    public boolean isEditableAt(Instant now) {
        return statusAt(now) == ExamStatus.PLANNED;
    }

    /** Adds a question and keeps both ends of the relationship in step. */
    public void addQuestion(Question question) {
        question.setExam(this);
        this.questions.add(question);
    }

    /** The position a newly added question takes, so the teacher's order is preserved. */
    public int nextQuestionPosition() {
        return questions.size();
    }

    public void update(String title, String courseCode, Instant opensAt, Instant closesAt,
                       int durationMinutes) {
        this.title = title;
        this.courseCode = courseCode;
        this.opensAt = opensAt;
        this.closesAt = closesAt;
        this.durationMinutes = durationMinutes;
    }

    public UUID getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getCourseCode() {
        return courseCode;
    }

    public Instant getOpensAt() {
        return opensAt;
    }

    public Instant getClosesAt() {
        return closesAt;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    /** In {@code position} order, as a list, because that is what the response DTO needs. */
    public List<Question> getQuestions() {
        return Collections.unmodifiableList(new ArrayList<>(questions));
    }

    /** The exam's duration in seconds, which is what {@code SessionPort.open} takes. */
    public long durationSeconds() {
        return durationMinutes * 60L;
    }
}
