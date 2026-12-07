package tn.examflow.exam.submission;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The contract's {@code oneOf}: exactly one of {@code choiceIds} or {@code text}.
 *
 * <p>This is expressible as a one-line XOR only because a record distinguishes <b>absent</b> from
 * <b>empty</b>: a missing {@code choiceIds} deserialises to {@code null}, while
 * {@code "choiceIds": []} deserialises to an empty list. So {@code {"choiceIds": []}} passes - it
 * is non-null - which is exactly what the contract wants, since an empty array explicitly means
 * "no answer".
 *
 * <p>A 400, not a 422, and that split is the crux of the validation design: errors.md section 2
 * makes a self-contradictory payload a 400, which leaves 422 {@code INVALID_ANSWER} for the rules
 * that genuinely need the database - {@code text} sent for a QCM, two choices on a
 * {@code QCM_SINGLE}, a choice id belonging to another question.
 */
@Documented
@Constraint(validatedBy = AnswerPayloadValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface AnswerPayloadValid {

    String message() default "send exactly one of choiceIds or text";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
