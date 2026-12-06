package tn.examflow.registrar.endpoint;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;
import tn.examflow.registrar.config.WebServiceConfig;
import tn.examflow.registrar.generated.CheckEligibilityRequest;
import tn.examflow.registrar.generated.CheckEligibilityResponse;
import tn.examflow.registrar.service.RegistrarService;

/**
 * SOAP entry point. It only translates: XML to Java objects and back.
 * The business rules live in RegistrarService.
 */
@Endpoint
public class RegistrarEndpoint {

    private final RegistrarService service;
    private final DatatypeFactory dates;

    public RegistrarEndpoint(RegistrarService service) throws DatatypeConfigurationException {
        this.service = service;
        this.dates = DatatypeFactory.newInstance();
    }

    @PayloadRoot(namespace = WebServiceConfig.NAMESPACE, localPart = "CheckEligibilityRequest")
    @ResponsePayload
    public CheckEligibilityResponse checkEligibility(@RequestPayload CheckEligibilityRequest request) {
        Instant checkedAt = service.checkEligibility(request.getStudentId(), request.getCourseCode());

        CheckEligibilityResponse response = new CheckEligibilityResponse();
        response.setEligible(true);
        response.setCheckedAt(dates.newXMLGregorianCalendar(
                checkedAt.truncatedTo(ChronoUnit.MILLIS).toString()));
        return response;
    }
}