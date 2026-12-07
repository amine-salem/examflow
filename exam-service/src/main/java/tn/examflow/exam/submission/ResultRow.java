package tn.examflow.exam.submission;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of {@code GET /students/{id}/results}: a grade joined to its exam.
 *
 * <p>A Spring Data interface projection, so the query selects six columns instead of loading two
 * entity graphs. It also keeps {@link Grade} free of a {@code @ManyToOne Exam}, which matters
 * because Talel's publication job reads grades in its own transaction and must not drag exam
 * graphs into it.
 */
public interface ResultRow {

    UUID getExamId();

    String getCourseCode();

    String getExamTitle();

    BigDecimal getGrade20();

    GradeStatus getGradeStatus();

    Instant getPublishedAt();
}
