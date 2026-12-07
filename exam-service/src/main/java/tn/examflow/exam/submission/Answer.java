package tn.examflow.exam.submission;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * What one student answered for one question (table {@code answer}).
 *
 * <p>Keyed by submission + question, so {@code PUT /sessions/{sid}/answers/{qid}} is an upsert:
 * sending it again replaces the previous answer rather than adding a second one.
 *
 * <p>A QCM answer uses {@link #getChoiceIds()} and a SHORT answer uses {@link #getText()}; the
 * contract allows exactly one of the two. The ticked choices live in their own table, which is
 * what lets <b>"answered, but nothing selected"</b> exist as a real state - a row with an empty
 * set. The contract is explicit that an empty {@code choiceIds} array is valid and means no
 * answer, and that is different from never having answered at all.
 */
@Entity
@Table(name = "answer")
public class Answer {

    @EmbeddedId
    private AnswerId id;

    @Column(name = "text")
    private String text;

    // referencedColumnName is not decoration. A multi-column joinColumns list is matched
    // POSITIONALLY against the owner's key columns, and Hibernate 6 orders an embeddable's
    // attributes alphabetically - so AnswerId's key reads (question_id, submission_id) even
    // though the class declares submissionId first. Without the two referencedColumnName
    // values below, the pair is bound swapped: every insert writes the question id into
    // submission_id and fails on fk_answer_choice_answer. Naming both ends makes the binding
    // independent of attribute order, and ddl-auto: validate cannot catch the mistake because
    // both columns are uuid.
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "answer_choice", joinColumns = {
            @JoinColumn(name = "submission_id", referencedColumnName = "submission_id",
                    nullable = false),
            @JoinColumn(name = "question_id", referencedColumnName = "question_id",
                    nullable = false)
    })
    @Column(name = "choice_id", nullable = false)
    private Set<UUID> choiceIds = new LinkedHashSet<>();

    /** Required by JPA. */
    protected Answer() {
    }

    public Answer(UUID submissionId, UUID questionId) {
        this.id = new AnswerId(submissionId, questionId);
    }

    /** Replaces the ticked choices and clears any text, so the two never both hold a value. */
    public void selectChoices(Set<UUID> selected) {
        this.choiceIds.clear();
        if (selected != null) {
            this.choiceIds.addAll(selected);
        }
        this.text = null;
    }

    /** Replaces the free text and clears any ticked choices. */
    public void answerText(String value) {
        this.text = value;
        this.choiceIds.clear();
    }

    public AnswerId getId() {
        return id;
    }

    public UUID getSubmissionId() {
        return id.getSubmissionId();
    }

    public UUID getQuestionId() {
        return id.getQuestionId();
    }

    public String getText() {
        return text;
    }

    public Set<UUID> getChoiceIds() {
        return Collections.unmodifiableSet(choiceIds);
    }
}
