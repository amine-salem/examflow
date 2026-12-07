package tn.examflow.exam.exam;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Class-level check that {@code opensAt} is before {@code closesAt}.
 *
 * <p>A class-level constraint rather than a check in the service because
 * {@code contracts/errors.md} section 2 classifies "opensAt after closesAt" as <b>400</b>, and
 * Bean Validation is what produces a 400. The same rule enforced in the service would come out as
 * the wrong status.
 *
 * <p>Note what is <i>not</i> here: "opensAt must be in the future". That needs the current time,
 * and the obvious {@code @Future} annotation reads it from system time through Hibernate
 * Validator's own clock provider - which {@code CLAUDE.md} forbids and which would make the
 * fixed-clock tests meaningless. It lives in {@code ExamService}, against the injected
 * {@link java.time.Clock}.
 */
@Documented
@Constraint(validatedBy = ExamWindowValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ExamWindowValid {

    String message() default "opensAt must be before closesAt";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
