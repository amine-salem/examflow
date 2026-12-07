package tn.examflow.exam.exam;

/**
 * Where an exam is in time.
 *
 * <p>Decision 3: this is never stored. {@link Exam#statusAt(java.time.Instant)} derives it from
 * {@code opensAt} and {@code closesAt}, so there is no column to keep in step and no scheduler
 * flipping rows at midnight.
 */
public enum ExamStatus {
    PLANNED,
    OPEN,
    CLOSED
}
