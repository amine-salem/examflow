package tn.examflow.exam.submission;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class AnswerPayloadValidator
        implements ConstraintValidator<AnswerPayloadValid, SaveAnswerRequest> {

    @Override
    public boolean isValid(SaveAnswerRequest request, ConstraintValidatorContext context) {
        if (request == null) {
            return true;
        }
        boolean hasChoices = request.choiceIds() != null;
        boolean hasText = request.text() != null;
        // XOR: neither is a 400, both is a 400, an empty choiceIds list is fine.
        return hasChoices ^ hasText;
    }
}
