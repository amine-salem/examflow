package tn.examflow.exam.integration.registrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import tn.examflow.exam.integration.registrar.RegistrarClient.PublishResponse;
import tn.examflow.exam.integration.registrar.generated.FaultCodeType;
import tn.examflow.exam.submission.Grade;
import tn.examflow.exam.submission.GradeRepository;
import tn.examflow.exam.submission.GradeStatus;

/**
 * Unit tests for {@link GradePublicationJob}: the 3 publication outcomes and exponential
 * retry backoff (5 s, 10 s, 20 s ... capped at 5 min) (plan section 8).
 */
class GradePublicationJobTest {

    private static final Instant NOW = Instant.parse("2026-12-07T14:00:00Z");

    private final GradeRepository gradeRepository = mock(GradeRepository.class);
    private final RegistrarClient registrarClient = mock(RegistrarClient.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final GradePublicationJob job =
            new GradePublicationJob(gradeRepository, registrarClient, clock);

    private static Grade pendingGrade(String courseCode) {
        Grade grade = new Grade(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "S001",
                courseCode,
                new BigDecimal("15.00"),
                new BigDecimal("20.00"),
                new BigDecimal("15.00"));
        grade.queueForPublishing(NOW);
        return grade;
    }

    @Test
    @DisplayName("success and replayed=true both call markPublished")
    void publishSuccessAndReplay() {
        Grade first = pendingGrade("SOA101");
        Grade replayed = pendingGrade("SOA101");
        Instant publishedAt = Instant.parse("2026-12-07T14:00:02Z");

        when(gradeRepository.findPublishable(NOW)).thenReturn(List.of(first, replayed));
        when(registrarClient.publishGrade(first.getExamId(), "S001", "SOA101", new BigDecimal("15.00")))
                .thenReturn(new PublishResponse(publishedAt, false));
        when(registrarClient.publishGrade(replayed.getExamId(), "S001", "SOA101", new BigDecimal("15.00")))
                .thenReturn(new PublishResponse(publishedAt, true));

        job.publishPendingGrades();

        verify(gradeRepository).markPublished(first.getSubmissionId(), publishedAt);
        verify(gradeRepository).markPublished(replayed.getSubmissionId(), publishedAt);
    }

    @Test
    @DisplayName("business faults (EXAM_PERIOD_CLOSED, GRADE_ALREADY_PUBLISHED) call markRejected")
    void businessFaultsReject() {
        Grade closed = pendingGrade("OLD100");
        Grade duplicate = pendingGrade("SOA101");

        when(gradeRepository.findPublishable(NOW)).thenReturn(List.of(closed, duplicate));
        when(registrarClient.publishGrade(closed.getExamId(), "S001", "OLD100", new BigDecimal("15.00")))
                .thenThrow(new RegistrarBusinessFaultException(
                        FaultCodeType.EXAM_PERIOD_CLOSED, "Course OLD100 closed"));
        when(registrarClient.publishGrade(duplicate.getExamId(), "S001", "SOA101", new BigDecimal("15.00")))
                .thenThrow(new RegistrarBusinessFaultException(
                        FaultCodeType.GRADE_ALREADY_PUBLISHED, "Different grade already published"));

        job.publishPendingGrades();

        verify(gradeRepository).markRejected(eq(closed.getSubmissionId()), contains("EXAM_PERIOD_CLOSED"));
        verify(gradeRepository).markRejected(eq(duplicate.getSubmissionId()), contains("GRADE_ALREADY_PUBLISHED"));
    }

    @Test
    @DisplayName("registrar unavailable calls scheduleRetry")
    void unavailableSchedulesRetry() {
        Grade grade = pendingGrade("SOA101");
        when(gradeRepository.findPublishable(NOW)).thenReturn(List.of(grade));
        when(registrarClient.publishGrade(grade.getExamId(), "S001", "SOA101", new BigDecimal("15.00")))
                .thenThrow(new RegistrarUnavailableException("CircuitBreaker is OPEN", null));

        job.publishPendingGrades();

        verify(gradeRepository).scheduleRetry(eq(grade.getSubmissionId()), contains("CircuitBreaker"), eq(NOW));
    }

    @Test
    @DisplayName("optimistic locking conflict on one grade does not abort the batch")
    void optimisticLockConflictIsolated() {
        Grade g1 = pendingGrade("SOA101");
        Grade g2 = pendingGrade("SOA101");
        Instant publishedAt = Instant.parse("2026-12-07T14:00:02Z");

        when(gradeRepository.findPublishable(NOW)).thenReturn(List.of(g1, g2));
        when(registrarClient.publishGrade(any(), any(), any(), any()))
                .thenReturn(new PublishResponse(publishedAt, false));
        doThrow(new ObjectOptimisticLockingFailureException(Grade.class, g1.getSubmissionId()))
                .when(gradeRepository).markPublished(g1.getSubmissionId(), publishedAt);

        job.publishPendingGrades();

        verify(gradeRepository).markPublished(g2.getSubmissionId(), publishedAt);
    }

    @Test
    @DisplayName("Grade retry backoff doubles from 5 s to 10 s, 20 s, ..., capped at 300 s (5 min)")
    void retryBackoffSequence() {
        Grade grade = pendingGrade("SOA101");
        long[] expectedDelays = {5, 10, 20, 40, 80, 160, 300, 300};

        for (long expectedSeconds : expectedDelays) {
            grade.scheduleRetry("registrar down", NOW);
            assertThat(grade.getStatus()).isEqualTo(GradeStatus.PUBLISH_PENDING);
            assertThat(grade.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(expectedSeconds));
        }
    }
}
