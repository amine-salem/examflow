package tn.examflow.exam.integration.registrar;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Iterator;
import java.util.UUID;
import javax.xml.datatype.XMLGregorianCalendar;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.oxm.Unmarshaller;
import org.springframework.stereotype.Component;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.soap.SoapFault;
import org.springframework.ws.soap.SoapFaultDetail;
import org.springframework.ws.soap.SoapFaultDetailElement;
import org.springframework.ws.soap.client.SoapFaultClientException;
import tn.examflow.exam.integration.registrar.generated.CheckEligibilityRequest;
import tn.examflow.exam.integration.registrar.generated.CheckEligibilityResponse;
import tn.examflow.exam.integration.registrar.generated.PublishGradeRequest;
import tn.examflow.exam.integration.registrar.generated.PublishGradeResponse;
import tn.examflow.exam.integration.registrar.generated.RegistrarFault;

/**
 * Resilience4j-guarded SOAP client bean for {@code registrar-service} (plan section 8 item 5).
 *
 * <p>Kept as a separate Spring bean so {@code @CircuitBreaker} and {@code @Retry} proxies are
 * always invoked when called from {@link RegistrarEligibilityAdapter} or
 * {@code GradePublicationJob} (plan section 6.9).
 */
@Component
public class RegistrarClient {

    private static final Logger log = LoggerFactory.getLogger(RegistrarClient.class);

    /** Outcome of a {@code PublishGrade} SOAP call. */
    public record PublishResponse(Instant publishedAt, boolean replayed) {
    }

    private final WebServiceTemplate webServiceTemplate;
    private final Unmarshaller unmarshaller;

    public RegistrarClient(WebServiceTemplate registrarWebServiceTemplate,
                           Unmarshaller registrarMarshaller) {
        this.webServiceTemplate = registrarWebServiceTemplate;
        this.unmarshaller = registrarMarshaller;
    }

    @CircuitBreaker(name = "registrar", fallbackMethod = "checkEligibilityFallback")
    @Retry(name = "registrar")
    public Instant checkEligibility(String studentId, String courseCode) {
        CheckEligibilityRequest request = new CheckEligibilityRequest();
        request.setStudentId(studentId);
        request.setCourseCode(courseCode);

        try {
            CheckEligibilityResponse response =
                    (CheckEligibilityResponse) webServiceTemplate.marshalSendAndReceive(request);
            if (response == null || response.getCheckedAt() == null) {
                throw new IllegalStateException("Empty CheckEligibilityResponse from registrar");
            }
            // A refusal normally arrives as a SOAP fault, caught below. But the schema also
            // allows eligible=false with no fault, and reading only checkedAt would have
            // treated that as "allowed" - failing open on an authorisation decision. The
            // registrar cannot say which rule was broken here, so this is reported as
            // unavailable rather than being guessed at as FEES_UNPAID.
            if (!response.isEligible()) {
                throw new RegistrarUnavailableException(
                        "registrar answered eligible=false with no RegistrarFault detail", null);
            }
            return toInstant(response.getCheckedAt());
        } catch (SoapFaultClientException ex) {
            throw translateSoapFault(ex);
        }
    }

    @CircuitBreaker(name = "registrar", fallbackMethod = "publishGradeFallback")
    @Retry(name = "registrar")
    public PublishResponse publishGrade(UUID examId, String studentId,
                                        String courseCode, BigDecimal grade) {
        PublishGradeRequest request = new PublishGradeRequest();
        request.setExamId(examId.toString());
        request.setStudentId(studentId);
        request.setCourseCode(courseCode);
        request.setGrade(grade);

        try {
            PublishGradeResponse response =
                    (PublishGradeResponse) webServiceTemplate.marshalSendAndReceive(request);
            if (response == null || response.getPublishedAt() == null) {
                throw new IllegalStateException("Empty PublishGradeResponse from registrar");
            }
            return new PublishResponse(toInstant(response.getPublishedAt()), response.isReplayed());
        } catch (SoapFaultClientException ex) {
            throw translateSoapFault(ex);
        }
    }

    @SuppressWarnings("unused")
    private Instant checkEligibilityFallback(String studentId, String courseCode, Throwable cause) {
        if (cause instanceof RegistrarBusinessFaultException businessFault) {
            throw businessFault;
        }
        log.warn("Registrar unavailable for checkEligibility({}, {}): {}",
                studentId, courseCode, cause.toString());
        throw new RegistrarUnavailableException("Registrar unavailable for checkEligibility", cause);
    }

    @SuppressWarnings("unused")
    private PublishResponse publishGradeFallback(UUID examId, String studentId,
                                                 String courseCode, BigDecimal grade, Throwable cause) {
        if (cause instanceof RegistrarBusinessFaultException businessFault) {
            throw businessFault;
        }
        log.warn("Registrar unavailable for publishGrade({}, {}): {}",
                examId, studentId, cause.toString());
        throw new RegistrarUnavailableException("Registrar unavailable for publishGrade", cause);
    }

    /**
     * Reads the fault code strictly from the {@code <RegistrarFault>} detail element,
     * never from the SOAP fault string (plan section 6.4).
     */
    private RuntimeException translateSoapFault(SoapFaultClientException ex) {
        SoapFault soapFault = ex.getSoapFault();
        SoapFaultDetail detail = soapFault != null ? soapFault.getFaultDetail() : null;
        if (detail != null) {
            Iterator<SoapFaultDetailElement> entries = detail.getDetailEntries();
            while (entries.hasNext()) {
                SoapFaultDetailElement entry = entries.next();
                try {
                    Object unmarshalled = unmarshaller.unmarshal(entry.getSource());
                    if (unmarshalled instanceof RegistrarFault fault && fault.getCode() != null) {
                        return new RegistrarBusinessFaultException(fault.getCode(), fault.getMessage());
                    }
                } catch (Exception ignored) {
                    // Continue scanning other detail entries, if any.
                }
            }
        }
        return new RegistrarUnavailableException("SOAP fault without RegistrarFault detail", ex);
    }

    private static Instant toInstant(XMLGregorianCalendar cal) {
        return cal.toGregorianCalendar().toInstant();
    }
}
