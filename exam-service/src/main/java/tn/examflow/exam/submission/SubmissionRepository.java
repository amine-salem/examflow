package tn.examflow.exam.submission;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubmissionRepository extends JpaRepository<Submission, UUID> {

    /**
     * Just the owner's id.
     *
     * <p>A scalar projection rather than the whole entity because
     * {@code SubmissionAccess.requireOwner} runs on every student request, including every stream
     * that opens. There is nothing else on the row that an ownership check needs.
     */
    @Query("select s.studentId from Submission s where s.id = :id")
    Optional<String> findStudentIdById(@Param("id") UUID id);

    /** Just the end time, for sizing the SSE emitter and for the answer window. */
    @Query("select s.endsAt from Submission s where s.id = :id")
    Optional<Instant> findEndsAtById(@Param("id") UUID id);

    /** Decision 5: one attempt per student per exam. Used by start to resume rather than duplicate. */
    Optional<Submission> findByExamIdAndStudentId(UUID examId, String studentId);

    @EntityGraph(attributePaths = {"exam"})
    Optional<Submission> findWithExamById(UUID id);

    /**
     * The submissions whose time has run out, for the expiry job (PR 2).
     *
     * <p>Bounded by a {@link Pageable} so one sweep cannot be starved by a backlog, and served by
     * {@code ix_submission_status_ends_at}.
     */
    @Query("""
            select s from Submission s
            where s.status = tn.examflow.exam.submission.SubmissionStatus.IN_PROGRESS
              and s.endsAt <= :cutoff
            order by s.endsAt asc
            """)
    List<Submission> findExpired(@Param("cutoff") Instant cutoff, Pageable page);
}
