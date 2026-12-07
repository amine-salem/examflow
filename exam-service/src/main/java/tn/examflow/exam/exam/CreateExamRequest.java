package tn.examflow.exam.exam;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Body of {@code POST /exams} and {@code PUT /exams/{id}} (the contract reuses one schema for
 * both).
 *
 * <p>{@code durationMinutes} is a boxed {@link Integer} on purpose: with an {@code int}, a missing
 * JSON field silently deserialises to {@code 0} and {@code @NotNull} can never fire, so the
 * request would be accepted and then fail a check constraint in the database as a 500.
 */
@ExamWindowValid
@Schema(description = "A new or updated exam. Status is computed from the dates, never sent.")
public record CreateExamRequest(

        @NotBlank @Size(max = 200)
        @Schema(example = "SOA mid-term")
        String title,

        @NotBlank @Size(max = 32)
        @Schema(example = "SOA101", description = "Must match a course known to the registrar.")
        String courseCode,

        @NotNull
        @Schema(example = "2026-12-07T09:00:00Z",
                description = "Must be in the future and before closesAt.")
        Instant opensAt,

        @NotNull
        @Schema(example = "2026-12-07T12:00:00Z")
        Instant closesAt,

        @NotNull @Min(1) @Max(480)
        @Schema(example = "90", description = "How long one student has, once started.")
        Integer durationMinutes) {
}
