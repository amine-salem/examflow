package tn.examflow.exam.grading;

import java.math.BigDecimal;

/**
 * The outcome of grading one submission.
 *
 * @param score    points earned, exact
 * @param maxScore points available, exact
 * @param grade20  {@code score / maxScore * 20}, two decimals, HALF_UP (decision 7)
 */
public record GradingResult(BigDecimal score, BigDecimal maxScore, BigDecimal grade20) {
}
