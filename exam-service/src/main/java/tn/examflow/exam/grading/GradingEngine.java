package tn.examflow.exam.grading;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Automatic correction (section 7 item 6, decision 7).
 *
 * <p><b>A plain class: no Spring annotations, no Spring imports, no JPA.</b> It is constructed with
 * {@code new} wherever it is needed and it holds no state, so every rule below is reachable from a
 * unit test without a context or a database. That is not style - it is the only part of the
 * grading path that unit tests can prove, since there is no integration test in this change.
 *
 * <p><b>Grading is all-or-nothing per question</b> for every type. There is no partial credit for
 * getting three of four choices right; decision 7 chose that to keep the rule explainable in the
 * oral, and it also removes every argument about how to weight a near-miss.
 */
public class GradingEngine {

    private static final BigDecimal TWENTY = new BigDecimal("20");

    /** Returned when an exam has no questions, so that nothing divides by zero. */
    private static final BigDecimal ZERO_GRADE = new BigDecimal("0.00");

    /**
     * Grades one submission.
     *
     * <p>Unanswered questions still count towards {@code maxScore}: a blank sheet scores 0/20, not
     * 0/0. An answer naming a choice that no longer exists is simply wrong, never an error - a
     * teacher editing an exam must not be able to make an old submission throw.
     */
    public GradingResult grade(List<GradableQuestion> questions,
                               Collection<SubmittedAnswer> answers) {

        Map<UUID, SubmittedAnswer> byQuestion = answers == null ? Map.of() : answers.stream()
                .collect(Collectors.toMap(SubmittedAnswer::questionId, Function.identity(),
                        (first, second) -> second));

        BigDecimal score = BigDecimal.ZERO;
        BigDecimal maxScore = BigDecimal.ZERO;

        for (GradableQuestion question : questions) {
            maxScore = maxScore.add(question.points());
            if (isCorrect(question, byQuestion.get(question.questionId()))) {
                score = score.add(question.points());
            }
        }

        return new GradingResult(score, maxScore, grade20(score, maxScore));
    }

    /**
     * {@code score / maxScore * 20}, two decimals, HALF_UP.
     *
     * <p>The multiplication comes <b>before</b> the division on purpose. Dividing first means
     * evaluating something like {@code 1/3}, and {@link BigDecimal#divide(BigDecimal)} with no
     * scale throws {@code ArithmeticException: non-terminating decimal expansion} on a repeating
     * result. Multiplying first and then dividing with an explicit scale and rounding mode is
     * always defined.
     */
    BigDecimal grade20(BigDecimal score, BigDecimal maxScore) {
        if (maxScore == null || maxScore.signum() <= 0) {
            return ZERO_GRADE;
        }
        return score.multiply(TWENTY).divide(maxScore, 2, RoundingMode.HALF_UP);
    }

    private boolean isCorrect(GradableQuestion question, SubmittedAnswer answer) {
        if (answer == null) {
            return false;
        }
        // A switch over an enum, not over the type. Type patterns in switch are a preview
        // feature on Java 17 and the stack is pinned to 17.
        switch (question.type()) {
            case QCM_SINGLE:
                return isSingleChoiceCorrect(question, answer);
            case QCM_MULTI:
                return isMultiChoiceCorrect(question, answer);
            case SHORT:
                return isShortAnswerCorrect(question, answer);
            default:
                return false;
        }
    }

    /**
     * Exactly one choice, and it is a correct one.
     *
     * <p>Ticking two boxes on a single-answer question scores zero even if one of them was right:
     * the student did not answer the question that was asked. The contract permits a
     * {@code QCM_SINGLE} to carry more than one correct choice ("at least 1 correct"), so this is
     * written as membership of the correct set rather than equality with it - picking any one of
     * the accepted options earns the points.
     */
    private boolean isSingleChoiceCorrect(GradableQuestion question, SubmittedAnswer answer) {
        Set<UUID> selected = nullSafe(answer.choiceIds());
        if (selected.size() != 1) {
            return false;
        }
        return nullSafe(question.correctChoiceIds()).contains(selected.iterator().next());
    }

    /** Exactly the correct set: every correct choice, and nothing else (decision 7). */
    private boolean isMultiChoiceCorrect(GradableQuestion question, SubmittedAnswer answer) {
        Set<UUID> correct = nullSafe(question.correctChoiceIds());
        Set<UUID> selected = nullSafe(answer.choiceIds());
        if (correct.isEmpty() || selected.isEmpty()) {
            return false;
        }
        // Set equality, so the order boxes were ticked in is irrelevant.
        return new HashSet<>(correct).equals(new HashSet<>(selected));
    }

    /** The normalised text equals one of the normalised accepted answers. */
    private boolean isShortAnswerCorrect(GradableQuestion question, SubmittedAnswer answer) {
        String given = AnswerNormalizer.normalize(answer.text());
        if (given.isEmpty()) {
            return false;
        }
        for (String accepted : nullSafe(question.acceptedAnswers())) {
            if (given.equals(AnswerNormalizer.normalize(accepted))) {
                return true;
            }
        }
        return false;
    }

    private static <T> Set<T> nullSafe(Set<T> set) {
        return set == null ? Set.of() : set;
    }
}
