package tn.examflow.exam.exam;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The teacher's endpoints (section 6.2, demo step 1).
 *
 * <p>The mapping is {@code /exams}, not {@code /api/v1/exams}: the prefix is the service's
 * {@code server.servlet.context-path}, because the frozen OpenAPI declares both of its servers
 * ending in {@code /api/v1}. Repeating it here would serve everything at
 * {@code /api/v1/api/v1/...}.
 */
@RestController
@RequestMapping("/exams")
@Tag(name = "exams")
public class ExamController {

    private final ExamService examService;

    public ExamController(ExamService examService) {
        this.examService = examService;
    }

    @PostMapping
    @Operation(summary = "Create an exam",
            description = "The exam has no stored status: it is computed from the dates.")
    @ApiResponse(responseCode = "201", description = "Created")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = {})
    public ResponseEntity<ExamResponse> create(@Valid @RequestBody CreateExamRequest request,
                                               HttpServletRequest httpRequest) {
        ExamResponse created = examService.create(request);
        return ResponseEntity.created(location(httpRequest, created.id())).body(created);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Read an exam with its questions",
            description = "Never returns the correct choices or the accepted answers.")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "404", description = "EXAM_NOT_FOUND", content = {})
    public ExamResponse get(@PathVariable UUID id) {
        return examService.find(id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an exam", description = "Allowed only while PLANNED.")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "409", description = "EXAM_NOT_EDITABLE", content = {})
    public ExamResponse update(@PathVariable UUID id,
                               @Valid @RequestBody CreateExamRequest request) {
        return examService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an exam", description = "Allowed only while PLANNED.")
    @ApiResponse(responseCode = "204", description = "Deleted")
    @ApiResponse(responseCode = "409", description = "EXAM_NOT_EDITABLE", content = {})
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        examService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/questions")
    @Operation(summary = "Add a question to an exam",
            description = "Allowed only while PLANNED. QCM types need at least 2 choices and at"
                    + " least 1 correct; SHORT needs at least 1 accepted answer and no choices.")
    @ApiResponse(responseCode = "201", description = "Created")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = {})
    public ResponseEntity<QuestionResponse> addQuestion(
            @PathVariable UUID id,
            @Valid @RequestBody CreateQuestionRequest request,
            HttpServletRequest httpRequest) {

        QuestionResponse created = examService.addQuestion(id, request);
        return ResponseEntity.created(location(httpRequest, created.id())).body(created);
    }

    /**
     * Builds the {@code Location} header from the request path.
     *
     * <p>Relative and derived from the request, not absolute. {@code ServletUriComponentsBuilder
     * .fromCurrentRequest()} would produce {@code http://localhost:8081/api/v1/...}, which is
     * wrong for a browser that reached us through the gateway on 8080. The relative form also
     * matches the contract's example exactly, and it needs no hardcoded {@code /api/v1} - the
     * context path is already in {@code getRequestURI()}.
     */
    private static URI location(HttpServletRequest request, UUID id) {
        return URI.create(request.getRequestURI() + "/" + id);
    }
}
