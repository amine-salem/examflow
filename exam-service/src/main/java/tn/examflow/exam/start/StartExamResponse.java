package tn.examflow.exam.start;

import java.time.Instant;
import java.util.UUID;

/**
 * The body of {@code POST /exams/{id}/start}, matching the frozen {@code StartExamResponse}
 * schema field for field.
 *
 * @param sessionId  also the submission id (decision 2)
 * @param endsAt     {@code min(start + duration, closesAt)} - computed by session-service
 *                   (decision 4), never by this service
 * @param serverTime so the page can show the clock without trusting the device clock
 */
public record StartExamResponse(UUID sessionId, Instant endsAt, Instant serverTime) {
}
