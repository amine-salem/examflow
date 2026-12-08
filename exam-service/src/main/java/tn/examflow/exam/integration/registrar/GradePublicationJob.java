package tn.examflow.exam.integration.registrar;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tn.examflow.exam.integration.registrar.RegistrarClient.PublishResponse;
import tn.examflow.exam.submission.Grade;
import tn.examflow.exam.submission.GradeRepository;

/**
 * Polls due {@code PUBLISH_PENDING} grades and publishes them to {@code registrar-service}
 * over SOAP (plan section 8 item 7, diagram 11.3).
 *
 * <p>Deliberately NOT {@code @Transactional}: SOAP calls must never hold a database transaction
 * open. Each state transition goes through {@link GradeRepository}, whose methods run in their
 * own short transactions with {@code @Version} optimistic locking.
 */
@Component
@Profile("!fake-registrar")
public class GradePublicationJob {

    private static final Logger log = LoggerFactory.getLogger(GradePublicationJob.class);
    private static final int MAX_ERROR_LENGTH = 500;

    private final GradeRepository gradeRepository;
    private final RegistrarClient registrarClient;
    private final Clock clock;

    public GradePublicationJob(GradeRepository gradeRepository,
                               RegistrarClient registrarClient,
                               Clock clock) {
        this.gradeRepository = gradeRepository;
        this.registrarClient = registrarClient;
        this.clock = clock;
    }

    // fixedDelayString, not fixedDelay: a literal cannot be slowed down or parked, and the
    // REST integration test has to park the scheduled jobs or they mutate rows mid-test.
    // Mirrors SubmissionExpiryJob's examflow.expiry.fixed-delay-ms.
    @Scheduled(fixedDelayString = "${examflow.publication.fixed-delay-ms:5000}")
    public void publishPendingGrades() {
        Instant now = clock.instant();
        List<Grade> due = gradeRepository.findPublishable(now);
        for (Grade grade : due) {
            publishOne(grade);
        }
    }

    void publishOne(Grade grade) {
        try {
            PublishResponse response = registrarClient.publishGrade(
                    grade.getExamId(),
                    grade.getStudentId(),
                    grade.getCourseCode(),
                    grade.getGrade20());
            gradeRepository.markPublished(grade.getSubmissionId(), response.publishedAt());
            log.info("Published grade for submission {} (exam={}, student={}, replayed={})",
                    grade.getSubmissionId(), grade.getExamId(),
                    grade.getStudentId(), response.replayed());
        } catch (RegistrarBusinessFaultException fault) {
            String reason = formatFaultReason(fault);
            gradeRepository.markRejected(grade.getSubmissionId(), reason);
            log.warn("Registrar rejected grade for submission {}: {}",
                    grade.getSubmissionId(), reason);
        } catch (RegistrarUnavailableException unavailable) {
            String error = truncateError(unavailable);
            gradeRepository.scheduleRetry(grade.getSubmissionId(), error, clock.instant());
            log.warn("Registrar unreachable for submission {}; scheduled retry: {}",
                    grade.getSubmissionId(), error);
        } catch (ObjectOptimisticLockingFailureException conflict) {
            log.debug("Concurrent update detected for grade {}; skipping this cycle",
                    grade.getSubmissionId(), conflict);
        }
    }

    private static String formatFaultReason(RegistrarBusinessFaultException fault) {
        String code = fault.getFaultCode().name();
        String message = fault.getMessage();
        String combined = (message == null || message.isBlank()) ? code : code + ": " + message;
        return combined.length() <= MAX_ERROR_LENGTH ? combined : combined.substring(0, MAX_ERROR_LENGTH);
    }

    private static String truncateError(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            message = error.getClass().getSimpleName();
        }
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
    }
}
