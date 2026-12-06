-- Test data for the demo (plan section 6.9).

INSERT INTO course (code, title, grade_entry_open) VALUES
    ('SOA101', 'Service Oriented Architecture', TRUE),   -- normal publishing
    ('OLD100', 'Archived course',                FALSE);  -- EXAM_PERIOD_CLOSED

INSERT INTO student (id, full_name, fees_paid) VALUES
    ('S001', 'Student S001', TRUE),    -- normal student
    ('S002', 'Student S002', FALSE),   -- fees unpaid -> FEES_UNPAID (demo step 2)
    ('S003', 'Student S003', TRUE),    -- not enrolled in SOA101 -> STUDENT_NOT_ENROLLED
    ('S101', 'Student S101', TRUE),    -- simulator students
    ('S102', 'Student S102', TRUE),
    ('S103', 'Student S103', TRUE);

-- S003 is deliberately absent: not enrolled in SOA101.
INSERT INTO enrollment (student_id, course_code) VALUES
    ('S001', 'SOA101'),
    ('S002', 'SOA101'),
    ('S101', 'SOA101'),
    ('S102', 'SOA101'),
    ('S103', 'SOA101');