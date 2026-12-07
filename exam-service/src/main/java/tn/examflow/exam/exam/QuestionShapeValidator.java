package tn.examflow.exam.exam;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.List;

public class QuestionShapeValidator
        implements ConstraintValidator<QuestionShapeValid, CreateQuestionRequest> {

    private static final int MIN_CHOICES = 2;

    @Override
    public boolean isValid(CreateQuestionRequest request, ConstraintValidatorContext context) {
        if (request == null || request.type() == null) {
            // A missing type is @NotNull's violation to report; returning false here as well would
            // produce two complaints about one mistake, and reading request.type() would NPE.
            return true;
        }

        int choiceCount = size(request.choices());
        int acceptedCount = size(request.acceptedAnswers());

        // A switch over the enum, not over types: type patterns in switch are preview on Java 17.
        switch (request.type()) {
            case QCM_SINGLE:
            case QCM_MULTI:
                if (choiceCount < MIN_CHOICES) {
                    return reject(context, "choices",
                            "a multiple-choice question needs at least " + MIN_CHOICES + " choices");
                }
                if (countCorrect(request.choices()) < 1) {
                    return reject(context, "choices",
                            "at least one choice must be marked correct");
                }
                if (acceptedCount > 0) {
                    return reject(context, "acceptedAnswers",
                            "only a SHORT question takes accepted answers");
                }
                return true;

            case SHORT:
                if (acceptedCount < 1) {
                    return reject(context, "acceptedAnswers",
                            "a SHORT question needs at least one accepted answer");
                }
                if (choiceCount > 0) {
                    return reject(context, "choices", "a SHORT question takes no choices");
                }
                return true;

            default:
                return true;
        }
    }

    private static int countCorrect(List<ChoiceRequest> choices) {
        if (choices == null) {
            return 0;
        }
        return (int) choices.stream()
                .filter(choice -> choice != null && Boolean.TRUE.equals(choice.correct()))
                .count();
    }

    private static int size(List<?> list) {
        return list == null ? 0 : list.size();
    }

    /** Points the violation at the offending field, so the 400 body names it. */
    private static boolean reject(ConstraintValidatorContext context, String field, String message) {
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(message)
                .addPropertyNode(field)
                .addConstraintViolation();
        return false;
    }
}
