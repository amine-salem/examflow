package tn.examflow.exam.exam;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QuestionRepository extends JpaRepository<Question, UUID> {

    /**
     * Every question of an exam with its choices and accepted answers, for grading.
     *
     * <p>The answer keys are needed here and only here. {@code GradingEngine} is handed plain
     * records built from these, so it never touches an entity.
     */
    @EntityGraph(attributePaths = {"choices", "acceptedAnswers"})
    List<Question> findByExamIdOrderByPositionAsc(UUID examId);

    /** Used to reject {@code {qid}} values that belong to a different exam (404). */
    @EntityGraph(attributePaths = {"choices", "acceptedAnswers"})
    java.util.Optional<Question> findByIdAndExamId(UUID id, UUID examId);
}
