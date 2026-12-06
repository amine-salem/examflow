package tn.examflow.registrar.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import tn.examflow.registrar.model.PublishedGrade;

public interface PublishedGradeRepository extends JpaRepository<PublishedGrade, Long> {

    /** Spring turns this method name into SQL: WHERE exam_id = ? AND student_id = ?. */
    Optional<PublishedGrade> findByExamIdAndStudentId(String examId, String studentId);
}
