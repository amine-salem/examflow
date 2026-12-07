package tn.examflow.exam.exam;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * One question, on the way out. Never carries the correct choices or the accepted answers - there
 * is no component for either.
 *
 * <p>{@code points} is a {@code double} here while {@code Question.points} is a
 * {@link java.math.BigDecimal}. That split is intentional: the contract declares
 * {@code format: double}, and a BigDecimal would both render {@code 2} as {@code 2.00} and make
 * springdoc emit {@code type: number} with no format, which is a real schema diff when the OpenAPI
 * file is exported on Day 5. Internally the exact type is kept, because every question's points
 * are summed and divided to build a grade out of 20.
 */
public record QuestionResponse(
        UUID id,
        QuestionType type,
        String text,
        double points,
        List<ChoiceResponse> choices) {

    static QuestionResponse from(Question question) {
        return new QuestionResponse(
                question.getId(),
                question.getType(),
                question.getText(),
                question.getPoints().doubleValue(),
                question.getChoices().stream()
                        .map(ChoiceResponse::from)
                        .collect(Collectors.toList()));
    }
}
