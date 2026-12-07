package tn.examflow.exam.start;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /exams/{id}/start} (section 6.2, demo step 3).
 *
 * <p>Sits in {@code start/} beside the use case rather than on {@code ExamController}: the path
 * is under {@code /exams} but the operation belongs to the session lifecycle, and the frozen
 * OpenAPI tags it {@code sessions} for that reason. Two controllers may share a base path as
 * long as the full paths differ.
 *
 * <p>The student id arrives in {@code X-Student-Id}, as on every endpoint except the SSE stream
 * (which cannot set headers from an {@code EventSource}).
 */
@RestController
@RequestMapping("/exams")
@Tag(name = "sessions")
public class StartExamController {

    private final StartExamUseCase startExam;

    public StartExamController(StartExamUseCase startExam) {
        this.startExam = startExam;
    }

    @PostMapping("/{id}/start")
    @Operation(summary = "Start the exam for this student",
            description = "One attempt per student per exam (decision 5). Safe to repeat: a"
                    + " submission still in STARTING is resumed and returns the same session id,"
                    + " never a duplicate. 503 always carries Retry-After.")
    @ApiResponse(responseCode = "201", description = "Session started")
    @ApiResponse(responseCode = "403", description = "STUDENT_NOT_ENROLLED or FEES_UNPAID",
            content = {})
    @ApiResponse(responseCode = "404", description = "EXAM_NOT_FOUND", content = {})
    @ApiResponse(responseCode = "409", description = "SESSION_ALREADY_EXISTS", content = {})
    @ApiResponse(responseCode = "422", description = "OUTSIDE_EXAM_WINDOW", content = {})
    @ApiResponse(responseCode = "503", description = "REGISTRAR_UNAVAILABLE or"
            + " SESSION_SERVICE_UNAVAILABLE", content = {})
    public ResponseEntity<StartExamResponse> start(@PathVariable UUID id,
                                                   @RequestHeader("X-Student-Id") String studentId,
                                                   HttpServletRequest request) {

        StartExamResponse body = startExam.start(id, studentId);

        // The contract's Location points at the SESSION, not at this exam:
        // /api/v1/sessions/{sid}. Built from the context path rather than hardcoded, so it stays
        // correct behind the gateway and relative like every other Location in this service.
        URI location = URI.create(request.getContextPath() + "/sessions/" + body.sessionId());
        return ResponseEntity.created(location).body(body);
    }
}
