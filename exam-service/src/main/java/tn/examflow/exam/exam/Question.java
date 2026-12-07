package tn.examflow.exam.exam;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * One question of an exam (table {@code question}).
 *
 * <p>A question carries its own answer keys: {@link Choice#isCorrect()} for the QCM kinds and
 * {@link #getAcceptedAnswers()} for {@link QuestionType#SHORT}. Neither is ever serialised - see
 * {@code QuestionResponse}.
 *
 * <p>{@code points} is a {@link BigDecimal} rather than a double because the points of every
 * question are summed and then divided to produce a grade out of 20, and that arithmetic has to be
 * exact (decision 7).
 */
@Entity
@Table(name = "question")
public class Question {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "exam_id", nullable = false)
    private Exam exam;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 16)
    private QuestionType type;

    @Column(name = "text", nullable = false)
    private String text;

    @Column(name = "points", nullable = false, precision = 6, scale = 2)
    private BigDecimal points;

    @Column(name = "position", nullable = false)
    private int position;

    /** A {@link Set} for the same reason as {@code Exam.questions}: two bags in one fetch
     * graph is {@code MultipleBagFetchException} at startup. */
    @OneToMany(mappedBy = "question", cascade = CascadeType.ALL, orphanRemoval = true,
            fetch = FetchType.LAZY)
    @OrderBy("position ASC")
    private Set<Choice> choices = new LinkedHashSet<>();

    /**
     * The accepted answers of a SHORT question. A child table rather than a single column, so the
     * list stays queryable and a question can accept several spellings.
     */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "accepted_answer",
            joinColumns = @JoinColumn(name = "question_id", nullable = false))
    @Column(name = "answer", nullable = false)
    private Set<String> acceptedAnswers = new LinkedHashSet<>();

    /** Required by JPA. */
    protected Question() {
    }

    public Question(QuestionType type, String text, BigDecimal points, int position) {
        this.id = UUID.randomUUID();
        this.type = type;
        this.text = text;
        this.points = points;
        this.position = position;
    }

    /** Adds an option and keeps both ends of the relationship in step. */
    public void addChoice(Choice choice) {
        choice.setQuestion(this);
        this.choices.add(choice);
    }

    public void addAcceptedAnswer(String answer) {
        this.acceptedAnswers.add(answer);
    }

    public UUID getId() {
        return id;
    }

    public Exam getExam() {
        return exam;
    }

    /** Called by {@link Exam#addQuestion(Question)}, which owns both sides of the link. */
    void setExam(Exam exam) {
        this.exam = exam;
    }

    public QuestionType getType() {
        return type;
    }

    public String getText() {
        return text;
    }

    public BigDecimal getPoints() {
        return points;
    }

    public int getPosition() {
        return position;
    }

    /** In {@code position} order, as a list, because that is what the response DTO needs. */
    public List<Choice> getChoices() {
        return Collections.unmodifiableList(new ArrayList<>(choices));
    }

    public Set<String> getAcceptedAnswers() {
        return Collections.unmodifiableSet(acceptedAnswers);
    }
}
