package tn.examflow.exam.grading;

import java.util.Set;
import java.util.UUID;

/**
 * What the student put down for one question.
 *
 * <p>An empty {@code choiceIds} with a null {@code text} is a real, meaningful value: the student
 * opened the question and ticked nothing. It scores zero, exactly like a question with no
 * {@code SubmittedAnswer} at all - the distinction matters for storage, not for the grade.
 */
public record SubmittedAnswer(UUID questionId, Set<UUID> choiceIds, String text) {
}
