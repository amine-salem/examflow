package tn.examflow.exam.exam;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Body of {@code POST /exams/{id}/questions}.
 *
 * <p>{@code @Valid} on {@code choices} is load-bearing: without it the nested
 * {@code @NotBlank label} and {@code @NotNull correct} never run, and a choice with a blank label
 * would be accepted.
 *
 * <p>{@code @Size(min = 2)} skips a null collection, which is what lets a {@code SHORT} question
 * omit {@code choices} entirely; the per-type rules are {@link QuestionShapeValid}'s job.
 *
 * <p>{@code @Positive} on a boxed {@link Double} is exactly the contract's
 * {@code minimum: 0, exclusiveMinimum: true}.
 */
@QuestionShapeValid
public record CreateQuestionRequest(

        @NotNull
        QuestionType type,

        @NotBlank
        @Schema(example = "Which of these is a goal of SOA?")
        String text,

        @NotNull @Positive
        @Schema(example = "2")
        Double points,

        @Valid @Size(min = 2)
        @Schema(description = "Required for QCM types; at least 2 items, at least 1 correct.")
        List<ChoiceRequest> choices,

        @Size(min = 1)
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(accessMode = Schema.AccessMode.WRITE_ONLY,
                description = "Required for SHORT. Compared after trim, lowercase, accent removal"
                        + " and space collapsing.")
        List<@NotBlank String> acceptedAnswers) {
}
