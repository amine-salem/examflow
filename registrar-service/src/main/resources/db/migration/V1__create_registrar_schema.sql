-- Registrar schema (the "old university system").
-- Never edit this file once it has been applied or pushed: Flyway checks its
-- checksum. To change the schema, add a new migration (V3__..., V4__...).

CREATE TABLE student (
    id         VARCHAR(64)  PRIMARY KEY,
    full_name  VARCHAR(100) NOT NULL,
    fees_paid  BOOLEAN      NOT NULL
);

CREATE TABLE course (
    code              VARCHAR(32)  PRIMARY KEY,
    title             VARCHAR(100) NOT NULL,
    -- false = grade entry closed: publishing a grade returns EXAM_PERIOD_CLOSED
    grade_entry_open  BOOLEAN      NOT NULL
);

CREATE TABLE enrollment (
    student_id   VARCHAR(64) NOT NULL REFERENCES student (id),
    course_code  VARCHAR(32) NOT NULL REFERENCES course (code),
    PRIMARY KEY (student_id, course_code)
);

-- Official published grades.
-- UNIQUE (exam_id, student_id) is what makes publishing idempotent: the database
-- itself refuses a second row for the same exam and student.
CREATE TABLE published_grade (
    id            BIGSERIAL    PRIMARY KEY,
    exam_id       VARCHAR(64)  NOT NULL,
    student_id    VARCHAR(64)  NOT NULL,
    course_code   VARCHAR(32)  NOT NULL,
    grade         NUMERIC(4,2) NOT NULL CHECK (grade >= 0 AND grade <= 20),
    published_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_published_grade_exam_student UNIQUE (exam_id, student_id)
);