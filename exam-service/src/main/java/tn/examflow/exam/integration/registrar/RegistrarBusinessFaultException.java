package tn.examflow.exam.integration.registrar;

import tn.examflow.exam.integration.registrar.generated.FaultCodeType;

/**
 * A definite business fault returned by {@code registrar-service} inside the
 * {@code <RegistrarFault>} detail element.
 *
 * <p>Ignored by Resilience4j retry and circuit breaker (plan section 8 item 5).
 */
public class RegistrarBusinessFaultException extends RuntimeException {

    private final FaultCodeType faultCode;

    public RegistrarBusinessFaultException(FaultCodeType faultCode, String message) {
        super(message);
        this.faultCode = faultCode;
    }

    public FaultCodeType getFaultCode() {
        return faultCode;
    }
}
