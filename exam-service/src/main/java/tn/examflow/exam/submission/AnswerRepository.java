package tn.examflow.exam.submission;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Answers, keyed by submission + question.
 *
 * <p>There is deliberately no {@code @OneToMany} collection of answers on {@link Submission}:
 * saving one answer must not load the whole sheet. Grading reads them all in one go through
 * {@link #findByIdSubmissionId(UUID)}.
 */
public interface AnswerRepository extends JpaRepository<Answer, AnswerId> {

    List<Answer> findByIdSubmissionId(UUID submissionId);
}
