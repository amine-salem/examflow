package tn.examflow.exam.submission;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /students/{id}/results} (demo step 7).
 *
 * <p>Note the path variable is a <b>plain string</b>, not a UUID: student ids are registrar ids
 * like {@code S001}, and this is the one {@code {id}} in the whole contract that is not a UUID.
 *
 * <p>An unknown student is an empty list, not a 404 - the contract declares no error responses
 * here, and "this student has no grades yet" is a perfectly good answer.
 */
@RestController
@RequestMapping("/students")
@Validated
@Tag(name = "results")
public class ResultsController {

    private final SubmissionService submissionService;

    public ResultsController(SubmissionService submissionService) {
        this.submissionService = submissionService;
    }

    @GetMapping("/{id}/results")
    @Operation(summary = "Every grade of one student")
    @ApiResponse(responseCode = "200", description = "OK, empty when there are no grades")
    public List<ResultResponse> results(@PathVariable @Size(min = 1, max = 64) String id) {
        return submissionService.resultsFor(id);
    }
}
