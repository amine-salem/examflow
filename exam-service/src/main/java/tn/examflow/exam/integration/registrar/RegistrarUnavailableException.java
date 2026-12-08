package tn.examflow.exam.integration.registrar;

/**
 * Technical failure when reaching {@code registrar-service} (timeout, connection refused,
 * unexpected SOAP/HTTP error, or open circuit breaker).
 */
public class RegistrarUnavailableException extends RuntimeException {

    public RegistrarUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
