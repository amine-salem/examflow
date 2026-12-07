package tn.examflow.exam.exam;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class ExamWindowValidator
        implements ConstraintValidator<ExamWindowValid, CreateExamRequest> {

    @Override
    public boolean isValid(CreateExamRequest request, ConstraintValidatorContext context) {
        if (request == null) {
            return true;
        }
        // Nulls belong to @NotNull. A cross-field validator that throws on a missing field turns a
        // 400 into a 500, so it must stay quiet and let the field constraints report.
        if (request.opensAt() == null || request.closesAt() == null) {
            return true;
        }
        if (request.opensAt().isBefore(request.closesAt())) {
            return true;
        }
        // Attach the violation to a field so the 400 says which one is wrong.
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate("must be after opensAt")
                .addPropertyNode("closesAt")
                .addConstraintViolation();
        return false;
    }
}
