package tn.examflow.registrar.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tn.examflow.registrar.model.Course;

public interface CourseRepository extends JpaRepository<Course, String> {
}