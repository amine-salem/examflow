package tn.examflow.exam.exam;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Class-level check that a question's payload matches its type (decision 7):
 *
 * <ul>
 *   <li>{@code QCM_SINGLE} and {@code QCM_MULTI} - at least 2 choices and at least 1 correct, and
 *       no accepted answers.</li>
 *   <li>{@code SHORT} - at least 1 accepted answer, and no choices.</li>
 * </ul>
 *
 * <p>Class-level for the same reason as {@link ExamWindowValid}: errors.md section 2 makes "a QCM
 * with fewer than 2 choices" a 400, and Bean Validation is what returns 400. The rules that need
 * the database - a choice id that belongs to another question, {@code text} sent for a QCM - are
 * 422 {@code INVALID_ANSWER} and live in the service.
 */
@Documented
@Constraint(validatedBy = QuestionShapeValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface QuestionShapeValid {

    String message() default "the payload does not match the question type";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
