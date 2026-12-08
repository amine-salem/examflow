package tn.examflow.exam.integration.registrar;

import java.io.Serializable;
import java.util.Objects;

/** Composite primary key for {@link EligibilitySnapshot}. */
public class EligibilitySnapshotId implements Serializable {

    private String studentId;
    private String courseCode;

    protected EligibilitySnapshotId() {
    }

    public EligibilitySnapshotId(String studentId, String courseCode) {
        this.studentId = studentId;
        this.courseCode = courseCode;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof EligibilitySnapshotId that)) {
            return false;
        }
        return Objects.equals(studentId, that.studentId)
                && Objects.equals(courseCode, that.courseCode);
    }

    @Override
    public int hashCode() {
        return Objects.hash(studentId, courseCode);
    }
}
