package tn.examflow.registrar.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tn.examflow.registrar.model.Student;

public interface StudentRepository extends JpaRepository<Student, String> {

    /**
     * Is this student enrolled in this course? The "enrollment" table has a composite
     * key and is only read here, so a native query is simpler than a dedicated entity.
     */
    @Query(value = "select exists (select 1 from enrollment "
            + "where student_id = :studentId and course_code = :courseCode)",
            nativeQuery = true)
    boolean isEnrolled(@Param("studentId") String studentId,
                       @Param("courseCode") String courseCode);
}