package tn.examflow.registrar.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import tn.examflow.registrar.exception.RegistrarException;
import tn.examflow.registrar.generated.FaultCodeType;
import tn.examflow.registrar.model.Course;
import tn.examflow.registrar.model.PublishedGrade;
import tn.examflow.registrar.model.Student;
import tn.examflow.registrar.repository.CourseRepository;
import tn.examflow.registrar.repository.PublishedGradeRepository;
import tn.examflow.registrar.repository.StudentRepository;
import tn.examflow.registrar.service.RegistrarService.PublishResult;

class RegistrarServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");

    private final StudentRepository students = mock(StudentRepository.class);
    private final CourseRepository courses = mock(CourseRepository.class);
    private final PublishedGradeRepository grades = mock(PublishedGradeRepository.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final RegistrarService service = new RegistrarService(students, courses, grades, clock);

    @Nested
    @DisplayName("checkEligibility")
    class CheckEligibility {

        @Test
        @DisplayName("returns checkedAt when enrolled and fees paid")
        void eligibleStudent() {
            Student s001 = mock(Student.class);
            when(s001.isFeesPaid()).thenReturn(true);
            when(students.isEnrolled("S001", "SOA101")).thenReturn(true);
            when(students.findById("S001")).thenReturn(Optional.of(s001));

            Instant checkedAt = service.checkEligibility("S001", "SOA101");

            assertThat(checkedAt).isEqualTo(NOW);
        }

        @Test
        @DisplayName("throws STUDENT_NOT_ENROLLED when not enrolled")
        void notEnrolled() {
            when(students.isEnrolled("S003", "SOA101")).thenReturn(false);

            assertThatThrownBy(() -> service.checkEligibility("S003", "SOA101"))
                    .isInstanceOf(RegistrarException.class)
                    .extracting(e -> ((RegistrarException) e).getCode())
                    .isEqualTo(FaultCodeType.STUDENT_NOT_ENROLLED);
        }

        @Test
        @DisplayName("throws FEES_UNPAID when student has unpaid fees")
        void feesUnpaid() {
            Student s002 = mock(Student.class);
            when(s002.isFeesPaid()).thenReturn(false);
            when(students.isEnrolled("S002", "SOA101")).thenReturn(true);
            when(students.findById("S002")).thenReturn(Optional.of(s002));

            assertThatThrownBy(() -> service.checkEligibility("S002", "SOA101"))
                    .isInstanceOf(RegistrarException.class)
                    .extracting(e -> ((RegistrarException) e).getCode())
                    .isEqualTo(FaultCodeType.FEES_UNPAID);
        }
    }

    @Nested
    @DisplayName("publishGrade (idempotent)")
    class PublishGrade {

        @Test
        @DisplayName("stores grade and returns replayed=false on first publication")
        void firstPublication() {
            Course openCourse = mock(Course.class);
            when(openCourse.isGradeEntryOpen()).thenReturn(true);
            when(grades.findByExamIdAndStudentId("exam-1", "S001")).thenReturn(Optional.empty());
            when(courses.findById("SOA101")).thenReturn(Optional.of(openCourse));
            PublishedGrade saved = new PublishedGrade("exam-1", "S001", "SOA101", new BigDecimal("15.50"), NOW);
            when(grades.saveAndFlush(any(PublishedGrade.class))).thenReturn(saved);

            PublishResult result = service.publishGrade("exam-1", "S001", "SOA101", new BigDecimal("15.50"));

            assertThat(result.replayed()).isFalse();
            assertThat(result.grade().getGrade()).isEqualByComparingTo("15.50");
        }

        @Test
        @DisplayName("replays with replayed=true when same grade is published again (15.5 == 15.50)")
        void sameGradeReplay() {
            PublishedGrade existing = new PublishedGrade("exam-1", "S001", "SOA101", new BigDecimal("15.50"), NOW);
            when(grades.findByExamIdAndStudentId("exam-1", "S001")).thenReturn(Optional.of(existing));

            PublishResult result = service.publishGrade("exam-1", "S001", "SOA101", new BigDecimal("15.5"));

            assertThat(result.replayed()).isTrue();
            assertThat(result.grade()).isSameAs(existing);
            verify(grades, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("throws GRADE_ALREADY_PUBLISHED when a different grade is sent")
        void differentGradeRejected() {
            PublishedGrade existing = new PublishedGrade("exam-1", "S001", "SOA101", new BigDecimal("15.50"), NOW);
            when(grades.findByExamIdAndStudentId("exam-1", "S001")).thenReturn(Optional.of(existing));

            assertThatThrownBy(() -> service.publishGrade("exam-1", "S001", "SOA101", new BigDecimal("17.00")))
                    .isInstanceOf(RegistrarException.class)
                    .extracting(e -> ((RegistrarException) e).getCode())
                    .isEqualTo(FaultCodeType.GRADE_ALREADY_PUBLISHED);
        }

        @Test
        @DisplayName("throws EXAM_PERIOD_CLOSED when course grade entry is closed")
        void closedPeriodRejected() {
            Course closedCourse = mock(Course.class);
            when(closedCourse.isGradeEntryOpen()).thenReturn(false);
            when(grades.findByExamIdAndStudentId("exam-1", "S001")).thenReturn(Optional.empty());
            when(courses.findById("OLD100")).thenReturn(Optional.of(closedCourse));

            assertThatThrownBy(() -> service.publishGrade("exam-1", "S001", "OLD100", new BigDecimal("12.00")))
                    .isInstanceOf(RegistrarException.class)
                    .extracting(e -> ((RegistrarException) e).getCode())
                    .isEqualTo(FaultCodeType.EXAM_PERIOD_CLOSED);
        }

        @Test
        @DisplayName("handles concurrent duplicate insert by replaying when identical")
        void concurrentInsertReplay() {
            PublishedGrade winner = new PublishedGrade("exam-1", "S001", "SOA101", new BigDecimal("14.00"), NOW);
            when(grades.findByExamIdAndStudentId("exam-1", "S001"))
                    .thenReturn(Optional.empty())
                    .thenReturn(Optional.of(winner));
            Course openCourse = mock(Course.class);
            when(openCourse.isGradeEntryOpen()).thenReturn(true);
            when(courses.findById("SOA101")).thenReturn(Optional.of(openCourse));
            when(grades.saveAndFlush(any(PublishedGrade.class)))
                    .thenThrow(new DataIntegrityViolationException("unique violation"));

            PublishResult result = service.publishGrade("exam-1", "S001", "SOA101", new BigDecimal("14.00"));

            assertThat(result.replayed()).isTrue();
        }
    }
}
