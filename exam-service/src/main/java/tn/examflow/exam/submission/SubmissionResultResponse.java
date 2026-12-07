package tn.examflow.exam.submission;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Body of {@code POST /sessions/{sid}/submit}.
 *
 * <p>{@code grade20} stays a {@link BigDecimal} rather than becoming a double, because "2
 * decimals, rounded half up" is a contract rule and a double cannot hold {@code 14.50} exactly.
 * The explicit {@code @Schema(format = "double")} is there because springdoc emits
 * {@code type: number} with no format for a BigDecimal, which would show up as a schema diff when
 * the OpenAPI file is exported on Day 5.
 */
public record SubmissionResultResponse(

        UUID sessionId,

        UUID examId,

        @Schema(description = "SUBMITTED or EXPIRED.")
        SubmissionStatus status,

        @Schema(type = "number", format = "double", example = "14.5",
                description = "Out of 20, 2 decimals, rounded half up.")
        BigDecimal grade20,

        Instant submittedAt) {
}
