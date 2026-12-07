package tn.examflow.exam.port;

/**
 * 400 {@code VALIDATION_FAILED}. The request body or parameters are invalid.
 *
 * <p>Most 400s never reach this class: Bean Validation throws
 * {@code MethodArgumentNotValidException} and the advice maps that straight to this code. This
 * exists for the rules Bean Validation cannot express, above all <b>"{@code opensAt} must be in
 * the future"</b>, which needs the injected {@link java.time.Clock}. The obvious
 * {@code @Future} annotation resolves "now" from system time, which {@code CLAUDE.md} forbids and
 * which would make the fixed-clock tests meaningless.
 *
 * <p>Never put the rejected value in the message: a violation on an answer key would otherwise
 * echo the correct answers into an error body.
 */
public class ValidationFailed extends ExamFlowException {

    public ValidationFailed(String message) {
        super(ErrorCode.VALIDATION_FAILED, message);
    }
}
