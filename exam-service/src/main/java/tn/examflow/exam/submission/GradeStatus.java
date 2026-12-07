package tn.examflow.exam.submission;

/**
 * The grade publishing lifecycle of decision 8.
 *
 * <pre>
 *   COMPUTED --> PUBLISH_PENDING --- ok ------> PUBLISHED
 *                      ^         '-- refused -> PUBLISH_REJECTED
 *                      '-- retry later (5 s, 10 s, 20 s ... up to 5 min)
 * </pre>
 *
 * <p>exam-service computes the grade and parks it in {@code PUBLISH_PENDING}; Talel's publication
 * job moves it out. "Refused" means the registrar answered with a business fault
 * ({@code EXAM_PERIOD_CLOSED}, or a different grade already published), not that it was
 * unreachable - an unreachable registrar is a retry, not a rejection.
 */
public enum GradeStatus {
    COMPUTED,
    PUBLISH_PENDING,
    PUBLISHED,
    PUBLISH_REJECTED
}
