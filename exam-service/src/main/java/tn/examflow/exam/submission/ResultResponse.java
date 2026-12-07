package tn.examflow.exam.submission;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One entry of {@code GET /students/{id}/results}. */
public record ResultResponse(

        UUID examId,

        String courseCode,

        String examTitle,

        @Schema(type = "number", format = "double")
        BigDecimal grade20,

        @Schema(description = "Where the grade is in its publishing lifecycle (decision 8).")
        GradeStatus gradeStatus,

        @Schema(nullable = true)
        Instant publishedAt) {

    static ResultResponse from(ResultRow row) {
        return new ResultResponse(
                row.getExamId(),
                row.getCourseCode(),
                row.getExamTitle(),
                row.getGrade20(),
                row.getGradeStatus(),
                row.getPublishedAt());
    }
}
