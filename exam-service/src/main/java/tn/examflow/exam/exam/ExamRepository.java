package tn.examflow.exam.exam;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExamRepository extends JpaRepository<Exam, UUID> {

    /**
     * Loads an exam together with its questions and their choices in one query.
     *
     * <p>Needed because {@code spring.jpa.open-in-view} is false: by the time the controller
     * serialises a response the session is closed, so a lazy collection read would throw
     * {@code LazyInitializationException} - a 500 with no {@code code}. The mapping happens inside
     * the service transaction and the graph is fetched up front.
     *
     * <p>This is also why both collections are {@code Set}s: two un-indexed lists in one fetch
     * graph is {@code MultipleBagFetchException}.
     */
    @EntityGraph(attributePaths = {"questions", "questions.choices"})
    Optional<Exam> findWithQuestionsById(UUID id);
}
