package tn.examflow.registrar.service;

import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.examflow.registrar.exception.RegistrarException;
import tn.examflow.registrar.generated.FaultCodeType;
import tn.examflow.registrar.model.Student;
import tn.examflow.registrar.repository.StudentRepository;

/** Business rules of the registrar. No SOAP and no XML in this class. */
@Service
public class RegistrarService {

    private final StudentRepository students;
    private final Clock clock;

    public RegistrarService(StudentRepository students, Clock clock) {
        this.students = students;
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
}