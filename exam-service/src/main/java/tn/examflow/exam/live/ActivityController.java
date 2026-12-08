package tn.examflow.exam.live;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import tn.examflow.exam.port.SessionPort;
import tn.examflow.exam.port.SubmissionAccess;

import java.time.Instant;
import java.util.List;

/**
 * The student's activity batch: {@code POST /api/v1/sessions/{sid}/activity}.
 *
 * <p>Owned by Raid (plan section 8). The page reports heartbeats, tab changes and copy/paste;
 * this controller checks ownership locally, then hands the batch to {@link SessionPort#sendActivity}
 * which the gRPC adapter forwards as {@code SendActivityEvents} (decision 11).
 *
 * <p>The student arrives in {@code X-Student-Id}, as on every endpoint except the SSE stream.
 */
@RestController
@RequestMapping("/sessions")
@Tag(name = "sessions")
public class ActivityController {

    private final SessionPort sessionPort;
    private final SubmissionAccess submissionAccess;

    public ActivityController(SessionPort sessionPort, SubmissionAccess submissionAccess) {
        this.sessionPort = sessionPort;
        this.submissionAccess = submissionAccess;
    }

    @PostMapping("/{sid}/activity")
    @Operation(summary = "Report a batch of activity events",
            description = "Heartbeats, tab changes and copy/paste for one sitting, at most 50 "
                    + "per call. Forwarded to session-service as the client-streaming "
                    + "`MonitoringService.SendActivityEvents`, which is what raises `warning` "
                    + "and `alert` on the live streams. Answers 204 only once session-service "
                    + "has accepted the batch.")
    @ApiResponse(responseCode = "204", description = "Accepted", content = {})
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = {})
    @ApiResponse(responseCode = "403", description = "NOT_SESSION_OWNER", content = {})
    @ApiResponse(responseCode = "404", description = "SESSION_NOT_FOUND", content = {})
    @ApiResponse(responseCode = "409", description = "SESSION_CLOSED", content = {})
    @ApiResponse(responseCode = "503", description = "SESSION_SERVICE_UNAVAILABLE", content = {})
    public ResponseEntity<Void> reportActivity(@PathVariable String sid,
                                               @RequestHeader("X-Student-Id") String studentId,
                                               @Valid @RequestBody ActivityRequest request) {

        // Ownership first: a local indexed read that yields 403 or 404 before any remote call.
        submissionAccess.requireOwner(sid, studentId);

        List<SessionPort.ActivityEvent> events = request.events().stream()
                .map(e -> new SessionPort.ActivityEvent(e.type(), e.at()))
                .toList();

        sessionPort.sendActivity(sid, studentId, events);
        return ResponseEntity.noContent().build();
    }

    /**
     * Body shape from the OpenAPI {@code ActivityRequest}: one to fifty browser events.
     *
     * <p>JSON uses {@code at}; the port record uses {@code occurredAt}. Mapping happens above so
     * the request DTO can stay faithful to the wire contract.
     */
    public record ActivityRequest(
            @NotEmpty @Size(max = 50) @Valid
            List<ActivityItem> events) { }

    public record ActivityItem(
            @NotNull SessionPort.ActivityType type,
            @NotNull Instant at) { }
}
