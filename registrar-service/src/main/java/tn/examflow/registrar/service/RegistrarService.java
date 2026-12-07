package tn.examflow.registrar.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.examflow.registrar.exception.RegistrarException;
import tn.examflow.registrar.generated.FaultCodeType;
import tn.examflow.registrar.model.Course;
import tn.examflow.registrar.model.PublishedGrade;
import tn.examflow.registrar.model.Student;
import tn.examflow.registrar.repository.CourseRepository;
import tn.examflow.registrar.repository.PublishedGradeRepository;
import tn.examflow.registrar.repository.StudentRepository;

/** Business rules of the registrar. No SOAP and no XML in this class. */
@Service
public class RegistrarService {

    /** Result of a publication: the stored grade, and whether it was already there. */
    public record PublishResult(PublishedGrade grade, boolean replayed) {
    }

    private final StudentRepository students;
    private final CourseRepository courses;
    private final PublishedGradeRepository grades;
    private final Clock clock;

    public RegistrarService(StudentRepository students, CourseRepository courses,
                            PublishedGradeRepository grades, Clock clock) {
        this.students = students;
        this.courses = courses;
        this.grades = grades;
        this.clock = clock;
    }

    /**
     * Is the student allowed to sit an exam of this course?
     * Order of the checks: enrollment first, then fees. An unknown student or an
     * unknown course counts as "not enrolled".
     *
     * @return the instant of the check (the answer is "eligible")
     * @throws RegistrarException STUDENT_NOT_ENROLLED or FEES_UNPAID
     */
    @Transactional(readOnly = true)
    public Instant checkEligibility(String studentId, String courseCode) {
        if (!students.isEnrolled(studentId, courseCode)) {
            throw new RegistrarException(FaultCodeType.STUDENT_NOT_ENROLLED,
                    "Student " + studentId + " is not enrolled in " + courseCode);
        }
        Student student = students.findById(studentId)
                .orElseThrow(() -> new RegistrarException(FaultCodeType.STUDENT_NOT_ENROLLED,
                        "Unknown student " + studentId));
        if (!student.isFeesPaid()) {
            throw new RegistrarException(FaultCodeType.FEES_UNPAID,
                    "Student " + studentId + " has unpaid fees");
        }
        return clock.instant();
    }

    /**
     * Publishes an official grade. Idempotent: publishing the same grade again
     * succeeds with replayed = true.
     *
     * <p>Order of the rules: (1) a grade already exists: same grade = replay,
     * different grade = GRADE_ALREADY_PUBLISHED; (2) grade entry closed or unknown
     * course = EXAM_PERIOD_CLOSED; (3) otherwise store it.
     *
     * <p>Deliberately NOT @Transactional: if two identical requests arrive together,
     * the second insert is refused by UNIQUE (exam_id, student_id). In PostgreSQL a
     * transaction that hit that error is unusable, so the insert must have its own
     * short transaction, and the re-read after the error another one.
     */
    public PublishResult publishGrade(String examId, String studentId,
                                      String courseCode, BigDecimal grade) {
        Optional<PublishedGrade> existing = grades.findByExamIdAndStudentId(examId, studentId);
        if (existing.isPresent()) {
            return replayOrRefuse(existing.get(), grade);
        }

        Course course = courses.findById(courseCode).orElse(null);
        if (course == null || !course.isGradeEntryOpen()) {
            throw new RegistrarException(FaultCodeType.EXAM_PERIOD_CLOSED,
                    "Grade entry is closed for course " + courseCode);
        }

        try {
            PublishedGrade created = grades.saveAndFlush(
                    new PublishedGrade(examId, studentId, courseCode, grade, clock.instant()));
            return new PublishResult(created, false);
        } catch (DataIntegrityViolationException e) {
            // Either a concurrent twin request won the race, or the database refused
            // the value itself (for example a grade outside 0..20).
            Optional<PublishedGrade> winner = grades.findByExamIdAndStudentId(examId, studentId);
            if (winner.isPresent()) {
                return replayOrRefuse(winner.get(), grade);
            }
            throw e;
        }
    }

    /** Same grade (compareTo, so 15.5 equals 15.50) = replay; different = refusal. */
    private PublishResult replayOrRefuse(PublishedGrade stored, BigDecimal requested) {
        if (stored.getGrade().compareTo(requested) == 0) {
            return new PublishResult(stored, true);
        }
        throw new RegistrarException(FaultCodeType.GRADE_ALREADY_PUBLISHED,
                "A different grade is already published for exam " + stored.getExamId()
                        + " and student " + stored.getStudentId());
    }

    /** The published grade of this exam and student, if any. */
    @Transactional(readOnly = true)
    public Optional<PublishedGrade> findPublishedGrade(String examId, String studentId) {
        return grades.findByExamIdAndStudentId(examId, studentId);
    }
}