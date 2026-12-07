package tn.examflow.exam.exam;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * One option of a multiple-choice question, on the way in.
 *
 * <p>{@code correct} is an answer key. It is marked {@code WRITE_ONLY} so it can never be
 * serialised, but the real defence is that the response type {@link ChoiceResponse} has no such
 * component at all - there is no field for a leak to travel through. Both guards are deliberate:
 * the section 10 checklist and demo check 14 both verify that correct answers never appear in
 * {@code GET /exams/{id}}.
 */
public record ChoiceRequest(

        @NotBlank
        @Schema(example = "Loose coupling")
        String label,

        @NotNull
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(accessMode = Schema.AccessMode.WRITE_ONLY,
                description = "Accepted on create, never returned.")
        Boolean correct) {
}
