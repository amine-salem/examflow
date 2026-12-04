package tn.examflow.exam.port;

import java.time.Duration;

/**
 * 503. A service we depend on could not be reached: a SOAP timeout or refusal with no usable
 * cached answer (decision 10), gRPC UNAVAILABLE or DEADLINE_EXCEEDED, or an open circuit.
 *
 * <p>{@link #retryAfter()} becomes the {@code Retry-After} header, which is always sent on 503
 * because the browser does not retry a 503 by itself - the page reads the header and reconnects.
 */
public class DependencyUnavailable extends ExamFlowException {

    /** Default wait when the dependency gave us nothing better (plan section 6.6: 5 seconds). */
    public static final Duration DEFAULT_RETRY_AFTER = Duration.ofSeconds(5);

    private final Duration retryAfter;

    public DependencyUnavailable(ErrorCode code, String message) {
        this(code, message, DEFAULT_RETRY_AFTER, null);
    }

    public DependencyUnavailable(ErrorCode code, String message, Throwable cause) {
        this(code, message, DEFAULT_RETRY_AFTER, cause);
    }

    public DependencyUnavailable(ErrorCode code, String message, Duration retryAfter,
                                 Throwable cause) {
        super(requireUnavailableCode(code), message, cause);
        this.retryAfter = retryAfter == null ? DEFAULT_RETRY_AFTER : retryAfter;
    }

    /** Seconds the client should wait. Never null. */
    public Duration retryAfter() {
        return retryAfter;
    }

    public long retryAfterSeconds() {
        return Math.max(1, retryAfter.toSeconds());
    }

    private static ErrorCode requireUnavailableCode(ErrorCode code) {
        if (code != ErrorCode.REGISTRAR_UNAVAILABLE
                && code != ErrorCode.SESSION_SERVICE_UNAVAILABLE) {
            throw new IllegalArgumentException(
                    "DependencyUnavailable carries REGISTRAR_UNAVAILABLE or "
                            + "SESSION_SERVICE_UNAVAILABLE, not " + code);
        }
        return code;
    }
}
