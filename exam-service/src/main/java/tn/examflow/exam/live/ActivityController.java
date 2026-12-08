package tn.examflow.exam.live;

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
public class ActivityController {

    private final SessionPort sessionPort;
    private final SubmissionAccess submissionAccess;

    public ActivityController(SessionPort sessionPort, SubmissionAccess submissionAccess) {
        this.sessionPort = sessionPort;
        this.submissionAccess = submissionAccess;
    }

    @PostMapping("/{sid}/activity")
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
