package tn.examflow.exam.grading;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import tn.examflow.exam.exam.QuestionType;

/**
 * One question reduced to what grading needs: its type, its points and its answer key.
 *
 * <p>A record rather than the {@code Question} entity, so {@link GradingEngine} never imports
 * {@code jakarta.persistence} and can be tested without a database or a Spring context. The
 * service builds these inside its transaction, where the lazy collections are still reachable.
 */
public record GradableQuestion(
        UUID questionId,
        QuestionType type,
        BigDecimal points,
        Set<UUID> correctChoiceIds,
        Set<String> acceptedAnswers) {
}
