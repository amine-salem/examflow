package tn.examflow.exam.port;

/**
 * 403. The registrar gave a definite "no": the code is either
 * {@link ErrorCode#STUDENT_NOT_ENROLLED} or {@link ErrorCode#FEES_UNPAID}.
 *
 * <p>The code is read from the {@code <RegistrarFault><code>} detail element of the SOAP fault,
 * never from the fault string (plan section 6.4).
 *
 * <p>This is a <b>business</b> answer, not a failure: Resilience4j must never retry it and the
 * circuit breaker must never count it (plan section 8.5).
 */
public class EligibilityDenied extends ExamFlowException {

    public EligibilityDenied(ErrorCode code, String message) {
        super(requireDenialCode(code), message);
    }

    private static ErrorCode requireDenialCode(ErrorCode code) {
        if (code != ErrorCode.STUDENT_NOT_ENROLLED && code != ErrorCode.FEES_UNPAID) {
            throw new IllegalArgumentException(
                    "EligibilityDenied carries STUDENT_NOT_ENROLLED or FEES_UNPAID, not " + code);
        }
        return code;
    }
}
