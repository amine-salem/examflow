package tn.examflow.registrar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A course (table "course"). */
@Entity
@Table(name = "course")
public class Course {

    @Id
    private String code;

    @Column(nullable = false)
    private String title;

    /** false = grade entry closed, so publishing a grade is refused (EXAM_PERIOD_CLOSED). */
    @Column(name = "grade_entry_open", nullable = false)
    private boolean gradeEntryOpen;

    /** Required by JPA. */
    protected Course() {
    }

    public String getCode() {
        return code;
    }

    public String getTitle() {
        return title;
    }

    public boolean isGradeEntryOpen() {
        return gradeEntryOpen;
    }
}