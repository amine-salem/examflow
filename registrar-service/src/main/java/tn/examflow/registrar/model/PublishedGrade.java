package tn.examflow.registrar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * An official published grade (table "published_grade").
 * The database enforces UNIQUE (exam_id, student_id), so one student can never
 * have two published grades for the same exam.
 */
@Entity
@Table(name = "published_grade")
public class PublishedGrade {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "exam_id", nullable = false)
    private String examId;

    @Column(name = "student_id", nullable = false)
    private String studentId;

    @Column(name = "course_code", nullable = false)
    private String courseCode;

    /** BigDecimal, never double: grades are exact decimals out of 20. */
    @Column(nullable = false, precision = 4, scale = 2)
    private BigDecimal grade;

    @Column(name = "published_at", nullable = false)
    private Instant publishedAt;

    /** Required by JPA. */
    protected PublishedGrade() {
    }

    public PublishedGrade(String examId, String studentId, String courseCode,
                          BigDecimal grade, Instant publishedAt) {
        this.examId = examId;
        this.studentId = studentId;
        this.courseCode = courseCode;
        this.grade = grade;
        this.publishedAt = publishedAt;
    }

    public Long getId() {
        return id;
    }

    public String getExamId() {
        return examId;
    }

    public String getStudentId() {
        return studentId;
    }

    public String getCourseCode() {
        return courseCode;
    }

    public BigDecimal getGrade() {
        return grade;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}