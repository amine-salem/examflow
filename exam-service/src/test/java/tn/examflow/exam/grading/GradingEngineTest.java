package tn.examflow.exam.grading;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tn.examflow.exam.exam.QuestionType;

/**
 * The cases section 7 names: single, multi right, multi with an extra choice, short with accents,
 * an empty sheet, and the rounding.
 *
 * <p>No Spring and no database, because {@code GradingEngine} is a plain class - which is the
 * whole reason the grading rules are provable in this change at all.
 */
class GradingEngineTest {

    private static final BigDecimal TWO = new BigDecimal("2");

    private final GradingEngine engine = new GradingEngine();

    private static GradableQuestion qcm(QuestionType type, BigDecimal points,
                                        UUID... correctChoices) {
        return new GradableQuestion(UUID.randomUUID(), type, points, Set.of(correctChoices),
                Set.of());
    }

    private static GradableQuestion shortQuestion(BigDecimal points, String... accepted) {
        return new GradableQuestion(UUID.randomUUID(), QuestionType.SHORT, points, Set.of(),
                Set.of(accepted));
    }

    @Nested
    @DisplayName("QCM_SINGLE")
    class Single {

        @Test
        @DisplayName("the right choice scores the full points")
        void right() {
            UUID correct = UUID.randomUUID();
            GradableQuestion question = qcm(QuestionType.QCM_SINGLE, TWO, correct);

            GradingResult result = engine.grade(List.of(question),
                    List.of(new SubmittedAnswer(question.questionId(), Set.of(correct), null)));

            assertThat(result.score()).isEqualByComparingTo("2");
            assertThat(result.grade20()).isEqualByComparingTo("20.00");
        }

        @Test
        @DisplayName("a wrong choice scores nothing")
        void wrong() {
            GradableQuestion question = qcm(QuestionType.QCM_SINGLE, TWO, UUID.randomUUID());

            GradingResult result = engine.grade(List.of(question), List.of(
                    new SubmittedAnswer(question.questionId(), Set.of(UUID.randomUUID()), null)));

            assertThat(result.score()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("ticking the right box and a wrong one scores nothing")
        void rightPlusWrong() {
            UUID correct = UUID.randomUUID();
            GradableQuestion question = qcm(QuestionType.QCM_SINGLE, TWO, correct);

            GradingResult result = engine.grade(List.of(question), List.of(new SubmittedAnswer(
                    question.questionId(), Set.of(correct, UUID.randomUUID()), null)));

            assertThat(result.score()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("an empty selection scores nothing")
        void empty() {
            GradableQuestion question = qcm(QuestionType.QCM_SINGLE, TWO, UUID.randomUUID());

            GradingResult result = engine.grade(List.of(question),
                    List.of(new SubmittedAnswer(question.questionId(), Set.of(), null)));

            assertThat(result.score()).isEqualByComparingTo("0");
        }
    }

    @Nested
    @DisplayName("QCM_MULTI: all or nothing")
    class Multi {

        private final UUID first = UUID.randomUUID();
        private final UUID second = UUID.randomUUID();
        private final UUID distractor = UUID.randomUUID();

        @Test
        @DisplayName("exactly the correct set scores the full points")
        void exactSet() {
            GradableQuestion question = qcm(QuestionType.QCM_MULTI, TWO, first, second);

            GradingResult result = engine.grade(List.of(question), List.of(
                    new SubmittedAnswer(question.questionId(), Set.of(second, first), null)));

            assertThat(result.score()).isEqualByComparingTo("2");
        }

        @Test
        @DisplayName("one correct choice missing scores nothing")
        void subset() {
            GradableQuestion question = qcm(QuestionType.QCM_MULTI, TWO, first, second);

            GradingResult result = engine.grade(List.of(question),
                    List.of(new SubmittedAnswer(question.questionId(), Set.of(first), null)));

            assertThat(result.score()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("an extra choice scores nothing, even with every correct one ticked")
        void superset() {
            GradableQuestion question = qcm(QuestionType.QCM_MULTI, TWO, first, second);

            GradingResult result = engine.grade(List.of(question), List.of(new SubmittedAnswer(
                    question.questionId(), Set.of(first, second, distractor), null)));

            assertThat(result.score()).isEqualByComparingTo("0");
        }
    }

    @Nested
    @DisplayName("SHORT")
    class Short {

        @Test
        @DisplayName("matches after trim, case, accents and spacing are normalised")
        void normalisedMatch() {
            GradableQuestion question = shortQuestion(TWO, "décomposé");

            GradingResult result = engine.grade(List.of(question), List.of(
                    new SubmittedAnswer(question.questionId(), Set.of(), "  DeCompose  ")));

            assertThat(result.score()).isEqualByComparingTo("2");
        }

        @Test
        @DisplayName("matches any of several accepted answers")
        void severalAccepted() {
            GradableQuestion question = shortQuestion(TWO, "soa", "service oriented architecture");

            GradingResult result = engine.grade(List.of(question), List.of(
                    new SubmittedAnswer(question.questionId(), Set.of(),
                            "Service  Oriented   Architecture")));

            assertThat(result.score()).isEqualByComparingTo("2");
        }

        @Test
        @DisplayName("blank and null text score nothing")
        void blank() {
            GradableQuestion question = shortQuestion(TWO, "soa");

            assertThat(engine.grade(List.of(question),
                    List.of(new SubmittedAnswer(question.questionId(), Set.of(), "   ")))
                    .score()).isEqualByComparingTo("0");
            assertThat(engine.grade(List.of(question),
                    List.of(new SubmittedAnswer(question.questionId(), Set.of(), null)))
                    .score()).isEqualByComparingTo("0");
        }
    }

    @Nested
    @DisplayName("the sheet as a whole")
    class Sheet {

        @Test
        @DisplayName("an unanswered question scores nothing but still counts in maxScore")
        void unansweredStillCounts() {
            GradableQuestion answered = qcm(QuestionType.QCM_SINGLE, TWO, UUID.randomUUID());
            GradableQuestion ignored = qcm(QuestionType.QCM_SINGLE, TWO, UUID.randomUUID());

            GradingResult result = engine.grade(List.of(answered, ignored), List.of());

            assertThat(result.maxScore()).isEqualByComparingTo("4");
            assertThat(result.score()).isEqualByComparingTo("0");
            assertThat(result.grade20()).isEqualByComparingTo("0.00");
        }

        @Test
        @DisplayName("an empty sheet is 0 out of 20, not 0 out of 0")
        void emptySheet() {
            GradableQuestion question = qcm(QuestionType.QCM_SINGLE, TWO, UUID.randomUUID());

            GradingResult result = engine.grade(List.of(question), List.of());

            assertThat(result.grade20()).isEqualByComparingTo("0.00");
        }

        @Test
        @DisplayName("a choice that no longer exists is wrong, never an exception")
        void deletedChoice() {
            GradableQuestion question = qcm(QuestionType.QCM_SINGLE, TWO, UUID.randomUUID());

            GradingResult result = engine.grade(List.of(question), List.of(
                    new SubmittedAnswer(question.questionId(), Set.of(UUID.randomUUID()), null)));

            assertThat(result.score()).isEqualByComparingTo("0");
        }
    }

    @Nested
    @DisplayName("grade20: 2 decimals, HALF_UP")
    class Grade20 {

        @Test
        @DisplayName("everything right is 20.00, nothing right is 0.00")
        void extremes() {
            assertThat(engine.grade20(new BigDecimal("10"), new BigDecimal("10")))
                    .isEqualByComparingTo("20.00");
            assertThat(engine.grade20(BigDecimal.ZERO, new BigDecimal("10")))
                    .isEqualByComparingTo("0.00");
        }

        @Test
        @DisplayName("7 of 10 points is 14.00")
        void sevenOfTen() {
            assertThat(engine.grade20(new BigDecimal("7"), new BigDecimal("10")))
                    .isEqualByComparingTo("14.00");
        }

        @Test
        @DisplayName("1 of 3 is 6.67, which needs HALF_UP on a repeating decimal")
        void oneOfThree() {
            // Also the regression guard for dividing before multiplying: 1/3 with no scale throws
            // ArithmeticException on a non-terminating expansion.
            assertThat(engine.grade20(BigDecimal.ONE, new BigDecimal("3")))
                    .isEqualByComparingTo("6.67");
        }

        @Test
        @DisplayName("rounds a boundary up, not down")
        void halfUp() {
            // 7/16 * 20 = 8.75 exactly; 5/16 * 20 = 6.25. Use a case whose third decimal is 5:
            // 1/32 * 20 = 0.625 -> 0.63 under HALF_UP, 0.62 under HALF_DOWN.
            assertThat(engine.grade20(BigDecimal.ONE, new BigDecimal("32")))
                    .isEqualByComparingTo("0.63");
        }

        @Test
        @DisplayName("always has a scale of exactly 2")
        void scale() {
            assertThat(engine.grade20(new BigDecimal("10"), new BigDecimal("10")).scale())
                    .isEqualTo(2);
            assertThat(engine.grade20(BigDecimal.ONE, new BigDecimal("3")).scale()).isEqualTo(2);
        }

        @Test
        @DisplayName("an exam with no questions is 0.00, not a divide by zero")
        void noQuestions() {
            assertThat(engine.grade20(BigDecimal.ZERO, BigDecimal.ZERO))
                    .isEqualByComparingTo("0.00");
            assertThat(engine.grade(List.of(), List.of()).grade20())
                    .isEqualByComparingTo("0.00");
        }

        @Test
        @DisplayName("non-integer points sum correctly")
        void fractionalPoints() {
            GradableQuestion half = qcm(QuestionType.QCM_SINGLE, new BigDecimal("0.5"),
                    UUID.randomUUID());
            GradableQuestion two = qcm(QuestionType.QCM_SINGLE, new BigDecimal("2.5"),
                    UUID.randomUUID());

            GradingResult result = engine.grade(List.of(half, two), List.of());

            assertThat(result.maxScore()).isEqualByComparingTo("3.0");
        }
    }
}
