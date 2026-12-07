package tn.examflow.exam.submission;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Grades, and the seam Talel publishes through.
 *
 * <p>Section 6.7 promises him exactly four operations: {@link #findPublishable},
 * {@link #markPublished}, {@link #markRejected} and {@link #scheduleRetry}.
 *
 * <p><b>Why the three mutators are default methods that load, mutate and save, rather than
 * {@code @Modifying} bulk updates.</b> A bulk {@code UPDATE} would be fewer queries but it
 * bypasses three things that matter here:
 *
 * <ul>
 *   <li><b>{@code @Version}.</b> It is the only concurrency control on the only table two writers
 *       touch. A bulk update does not read or bump it, so two runs of the publication job could
 *       both "succeed" and the second would publish a duplicate.</li>
 *   <li><b>The state machine.</b> The transitions live on {@link Grade} so decision 8 cannot be
 *       sidestepped. A bulk update would happily move PUBLISHED back to PUBLISH_PENDING.</li>
 *   <li><b>The first-level cache,</b> which a bulk update leaves stale unless every call site
 *       remembers {@code clearAutomatically}.</li>
 * </ul>
 *
 * <p>One job over a bounded batch makes the extra read free, so correctness wins.
 */
public interface GradeRepository extends JpaRepository<Grade, UUID> {

    /**
     * Grades ready to be sent to the registrar: {@code PUBLISH_PENDING} and due.
     *
     * <p>{@code nextAttemptAt} is null for one that has never been tried, so both cases are
     * included. Bounded by a {@link Pageable} so a backlog cannot starve a sweep; served by
     * {@code ix_grade_status_next_attempt}.
     */
    @Query("""
            select g from Grade g
            where g.status = tn.examflow.exam.submission.GradeStatus.PUBLISH_PENDING
              and (g.nextAttemptAt is null or g.nextAttemptAt <= :now)
            order by g.nextAttemptAt asc nulls first
            """)
    List<Grade> findPublishable(@Param("now") Instant now, Pageable page);

    /** Convenience for the common case: up to 50 due grades. */
    default List<Grade> findPublishable(Instant now) {
        return findPublishable(now, org.springframework.data.domain.PageRequest.of(0, 50));
    }

    /** The registrar accepted it (or replayed an identical one, which decision 9 counts as success). */
    default void markPublished(UUID submissionId, Instant publishedAt) {
        findById(submissionId).ifPresent(grade -> {
            grade.markPublished(publishedAt);
            save(grade);
        });
    }

    /**
     * The registrar refused for a business reason, so there is nothing to retry.
     *
     * <p>Only for a fault such as {@code EXAM_PERIOD_CLOSED} or a different grade already
     * published - an unreachable registrar is {@link #scheduleRetry}, not a rejection.
     */
    default void markRejected(UUID submissionId, String reason) {
        findById(submissionId).ifPresent(grade -> {
            grade.markRejected(reason);
            save(grade);
        });
    }

    /** The registrar could not be reached: stay pending and come back after the backoff. */
    default void scheduleRetry(UUID submissionId, String error, Instant now) {
        findById(submissionId).ifPresent(grade -> {
            grade.scheduleRetry(error, now);
            save(grade);
        });
    }

    Optional<Grade> findByExamIdAndStudentId(UUID examId, String studentId);

    /**
     * Every grade of one student with its exam, newest exam first.
     *
     * <p>An entity join on {@code examId}: {@link Grade} holds the id as a plain column rather
     * than an association, on purpose (see {@link Grade}).
     */
    @Query("""
            select g.examId as examId, e.courseCode as courseCode, e.title as examTitle,
                   g.grade20 as grade20, g.status as gradeStatus, g.publishedAt as publishedAt
            from Grade g join tn.examflow.exam.exam.Exam e on e.id = g.examId
            where g.studentId = :studentId
            order by e.opensAt desc
            """)
    List<ResultRow> findResultsByStudent(@Param("studentId") String studentId);
}
