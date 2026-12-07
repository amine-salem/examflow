package tn.examflow.exam.submission;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The student's endpoints on their own submission (section 6.2).
 *
 * <p>Shares the {@code /sessions} prefix with {@code live/SessionEventsController} (Abedorahmen's)
 * and {@code live/ActivityController} (Raid's). Several controllers under one prefix is fine as
 * long as the method paths differ, and splitting by owner is what section 4.1 asks for.
 *
 * <p>The student arrives in {@code X-Student-Id} because there is no login (decision 1). The live
 * stream is the one exception - a browser cannot set a header on an {@code EventSource}, so it
 * uses a query parameter instead.
 */
@RestController
@RequestMapping("/sessions")
@Tag(name = "sessions")
public class SubmissionController {

    private final SubmissionService submissionService;

    public SubmissionController(SubmissionService submissionService) {
        this.submissionService = submissionService;
    }

    @PutMapping("/{sid}/answers/{qid}")
    @Operation(summary = "Save or replace the answer to one question",
            description = "Upsert. Accepted only while the session is IN_PROGRESS and"
                    + " now < endsAt + 2s, otherwise 409 SESSION_CLOSED.")
    @ApiResponse(responseCode = "204", description = "Saved")
    @ApiResponse(responseCode = "409", description = "SESSION_CLOSED", content = {})
    @ApiResponse(responseCode = "422", description = "INVALID_ANSWER", content = {})
    public ResponseEntity<Void> saveAnswer(@PathVariable UUID sid,
                                           @PathVariable UUID qid,
                                           @RequestHeader("X-Student-Id") String studentId,
                                           @Valid @RequestBody SaveAnswerRequest request) {

        submissionService.saveAnswer(sid, qid, studentId, request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{sid}/submit")
    @Operation(summary = "Hand in the exam",
            description = "Safe to repeat: the second call returns exactly the same result and"
                    + " does not grade twice, which is why there is no 409 here.")
    @ApiResponse(responseCode = "200", description = "Submitted and graded")
    @ApiResponse(responseCode = "403", description = "NOT_SESSION_OWNER", content = {})
    @ApiResponse(responseCode = "404", description = "SESSION_NOT_FOUND", content = {})
    public SubmissionResultResponse submit(@PathVariable UUID sid,
                                           @RequestHeader("X-Student-Id") String studentId) {
        return submissionService.submit(sid, studentId);
    }
}
