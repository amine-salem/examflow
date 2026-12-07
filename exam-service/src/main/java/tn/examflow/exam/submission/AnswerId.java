package tn.examflow.exam.submission;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * The key of an {@link Answer}: submission plus question (section 7 item 4).
 *
 * <p>An {@code @EmbeddedId} rather than an {@code @IdClass} because the key is a real pair the
 * code passes around - {@code answerRepository.findById(new AnswerId(sid, qid))} - and an
 * {@code @IdClass} would force the two fields to be duplicated on the entity as well.
 *
 * <p>This being the primary key is what makes saving an answer an upsert: a second PUT for the
 * same question replaces the row instead of adding one.
 */
@Embeddable
public class AnswerId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "submission_id", nullable = false)
    private UUID submissionId;

    @Column(name = "question_id", nullable = false)
    private UUID questionId;

    /** Required by JPA. */
    protected AnswerId() {
    }

    public AnswerId(UUID submissionId, UUID questionId) {
        this.submissionId = submissionId;
        this.questionId = questionId;
    }

    public UUID getSubmissionId() {
        return submissionId;
    }

    public UUID getQuestionId() {
        return questionId;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof AnswerId that)) {
            return false;
        }
        return Objects.equals(submissionId, that.submissionId)
                && Objects.equals(questionId, that.questionId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(submissionId, questionId);
    }

    @Override
    public String toString() {
        return submissionId + "/" + questionId;
    }
}
