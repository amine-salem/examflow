-- Eligibility snapshot cache (owner: Talel, plan section 8 item 6 & decision 10).
-- Updated on every definite answer from registrar-service (eligibility or business fault).
-- Read ONLY when registrar-service is unreachable, if checked_at is under 24 h old.

CREATE TABLE eligibility_snapshot (
    student_id   VARCHAR(64) NOT NULL,
    course_code  VARCHAR(32) NOT NULL,
    eligible     BOOLEAN     NOT NULL,
    fault_code   VARCHAR(32),
    checked_at   TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (student_id, course_code),
    CONSTRAINT ck_eligibility_snapshot_fault
        CHECK ((eligible = TRUE AND fault_code IS NULL)
            OR (eligible = FALSE AND fault_code IN ('STUDENT_NOT_ENROLLED', 'FEES_UNPAID')))
);
