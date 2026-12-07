package tn.examflow.exam.exam;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Decision 3: the status is computed from the dates, never stored. */
class ExamTest {

    private static final Instant OPENS = Instant.parse("2026-12-07T09:00:00Z");
    private static final Instant CLOSES = Instant.parse("2026-12-07T12:00:00Z");

    private final Exam exam = new Exam("SOA mid-term", "SOA101", OPENS, CLOSES, 90);

    @Nested
    @DisplayName("statusAt")
    class StatusAt {

        @Test
        @DisplayName("before opensAt it is PLANNED")
        void before() {
            assertThat(exam.statusAt(OPENS.minusSeconds(1))).isEqualTo(ExamStatus.PLANNED);
        }

        @Test
        @DisplayName("between the dates it is OPEN")
        void between() {
            assertThat(exam.statusAt(Instant.parse("2026-12-07T10:30:00Z")))
                    .isEqualTo(ExamStatus.OPEN);
        }

        @Test
        @DisplayName("after closesAt it is CLOSED")
        void after() {
            assertThat(exam.statusAt(CLOSES.plusSeconds(1))).isEqualTo(ExamStatus.CLOSED);
        }

        @Test
        @DisplayName("exactly at opensAt it is already OPEN")
        void atOpening() {
            // The window is half-open, [opensAt, closesAt), so no instant falls through the gap
            // between two statuses.
            assertThat(exam.statusAt(OPENS)).isEqualTo(ExamStatus.OPEN);
        }

        @Test
        @DisplayName("exactly at closesAt it is already CLOSED")
        void atClosing() {
            assertThat(exam.statusAt(CLOSES)).isEqualTo(ExamStatus.CLOSED);
        }
    }

    @Nested
    @DisplayName("isEditableAt (decision 6)")
    class Editable {

        @Test
        @DisplayName("editable only while PLANNED")
        void onlyWhilePlanned() {
            assertThat(exam.isEditableAt(OPENS.minusSeconds(1))).isTrue();
            assertThat(exam.isEditableAt(OPENS)).isFalse();
            assertThat(exam.isEditableAt(CLOSES.plusSeconds(1))).isFalse();
        }
    }

    @Test
    @DisplayName("durationSeconds is what SessionPort.open takes")
    void durationSeconds() {
        assertThat(exam.durationSeconds()).isEqualTo(5400L);
    }

    @Test
    @DisplayName("questions keep the order they were added in")
    void questionPositions() {
        assertThat(exam.nextQuestionPosition()).isZero();
        exam.addQuestion(new Question(QuestionType.SHORT, "q1", new java.math.BigDecimal("1"), 0));
        assertThat(exam.nextQuestionPosition()).isEqualTo(1);
    }
}
