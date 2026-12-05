package tn.examflow.exam.port;

/**
 * Base class for every business failure that crosses a port.
 *
 * <p>Adapters catch their protocol's errors - a {@code StatusRuntimeException} from gRPC, a SOAP
 * fault detail from the registrar - and throw one of these instead. A protocol type must never
 * reach the business code or the controllers.
 *
 * <p>The {@code @RestControllerAdvice} turns one of these into a {@code ProblemDetail} carrying
 * {@link #code()} and its HTTP status, as described in {@code contracts/errors.md}.
 */
public abstract class ExamFlowException extends RuntimeException {

    private final ErrorCode code;

    protected ExamFlowException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    protected ExamFlowException(ErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }

    /** Convenience for the advice: the HTTP status this failure maps to. */
    public int httpStatus() {
        return code.httpStatus();
    }
}
