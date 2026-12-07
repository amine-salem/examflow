package tn.examflow.exam.exam;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * An exam, on the way out.
 *
 * <p>{@code status} is computed here from the instant the caller passes in, never read from a
 * column - decision 3.
 *
 * <p>{@code questions} is always a list, never null: a freshly created exam serialises
 * {@code "questions": []}. The schema makes the field optional either way, and a client that can
 * iterate unconditionally is worth more than a byte saved.
 */
public record ExamResponse(
        UUID id,
        String title,
        String courseCode,
        Instant opensAt,
        Instant closesAt,
        int durationMinutes,
        ExamStatus status,
        List<QuestionResponse> questions) {

    /**
     * Maps an exam to its response.
     *
     * <p>Must be called inside the transaction that loaded the exam: {@code open-in-view} is
     * false, so touching {@code getQuestions()} after the session closes would throw
     * {@code LazyInitializationException} - a 500 with no {@code code}.
     */
    public static ExamResponse from(Exam exam, Instant now) {
        return new ExamResponse(
                exam.getId(),
                exam.getTitle(),
                exam.getCourseCode(),
                exam.getOpensAt(),
                exam.getClosesAt(),
                exam.getDurationMinutes(),
                exam.statusAt(now),
                exam.getQuestions().stream()
                        .map(QuestionResponse::from)
                        .collect(Collectors.toList()));
    }
}
