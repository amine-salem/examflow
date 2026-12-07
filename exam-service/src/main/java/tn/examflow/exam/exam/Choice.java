package tn.examflow.exam.exam;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * One option of a multiple-choice question (table {@code choice}).
 *
 * <p><b>{@link #isCorrect()} is an answer key.</b> It is accepted on create and must never reach a
 * response: the response DTO {@code ChoiceResponse} simply has no such field, and the request DTO
 * marks it write-only. Both guards are deliberate - the section 10 checklist and demo check 14
 * both test that correct answers never appear in {@code GET /exams/{id}}.
 */
@Entity
@Table(name = "choice")
public class Choice {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "question_id", nullable = false)
    private Question question;

    @Column(name = "label", nullable = false)
    private String label;

    @Column(name = "correct", nullable = false)
    private boolean correct;

    /** Preserves the order the teacher typed the options in. */
    @Column(name = "position", nullable = false)
    private int position;

    /** Required by JPA. */
    protected Choice() {
    }

    public Choice(String label, boolean correct, int position) {
        this.id = UUID.randomUUID();
        this.label = label;
        this.correct = correct;
        this.position = position;
    }

    public UUID getId() {
        return id;
    }

    public Question getQuestion() {
        return question;
    }

    /** Called by {@link Question#addChoice(Choice)}, which owns both sides of the link. */
    void setQuestion(Question question) {
        this.question = question;
    }

    public String getLabel() {
        return label;
    }

    public boolean isCorrect() {
        return correct;
    }

    public int getPosition() {
        return position;
    }
}
