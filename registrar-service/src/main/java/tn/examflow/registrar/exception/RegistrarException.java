package tn.examflow.registrar.exception;

import tn.examflow.registrar.generated.FaultCodeType;

/**
 * A business refusal of the registrar. It carries one of the 4 fault codes of the
 * contract (the FaultCodeType enum is generated from registrar.xsd).
 * It is turned into a SOAP fault with the RegistrarFault detail in a later step.
 */
public class RegistrarException extends RuntimeException {

    private final FaultCodeType code;

    public RegistrarException(FaultCodeType code, String message) {
        super(message);
        this.code = code;
    }

    public FaultCodeType getCode() {
        return code;
    }
}