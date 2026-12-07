package tn.examflow.exam.submission;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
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

    /**
     * Claims a submission for finalisation: {@code IN_PROGRESS -> SUBMITTED | EXPIRED}, but only
     * if it really is still {@code IN_PROGRESS}. Returns the number of rows changed, so
     * <b>0 means somebody else got there first</b>.
     *
     * <p><b>Why a guarded update rather than read-check-write.</b> {@code POST /submit} and
     * {@link SubmissionExpiryJob} can fire on the same submission at the same moment. A status
     * check in Java lets both through, and both then <i>insert</i> a {@code Grade} keyed on
     * {@code submission_id} - the second insert hits the primary key and surfaces as a 500. The
     * row count makes claiming the submission the atomic step instead, so exactly one caller
     * grades it and the other returns the stored result.
     *
     * <p>Note this is the opposite call from {@code GradeRepository}, whose mutators are
     * deliberately load-mutate-save: {@code Grade} carries {@code @Version} and a four-state
     * machine that a bulk update would bypass. Here the transition is a single step and its guard
     * fits in the {@code where} clause, which is exactly when a bulk update is the right tool.
     *
     * <p>{@code clearAutomatically} matters: without it the persistence context would still hold
     * the pre-update {@code Submission} and the caller would read a stale status.
     * {@link Submission#finish(SubmissionStatus, Instant)} remains the entity-level statement of
     * the same transition (section 6.8) and is what the entity's own tests drive.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Submission s
               set s.status = :target, s.submittedAt = :at
             where s.id = :id
               and s.status = tn.examflow.exam.submission.SubmissionStatus.IN_PROGRESS
            """)
    int finishIfInProgress(@Param("id") UUID id,
                           @Param("target") SubmissionStatus target,
                           @Param("at") Instant at);
}
