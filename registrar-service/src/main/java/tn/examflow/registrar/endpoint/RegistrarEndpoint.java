package tn.examflow.registrar.endpoint;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;
import tn.examflow.registrar.config.WebServiceConfig;
import tn.examflow.registrar.generated.CheckEligibilityRequest;
import tn.examflow.registrar.generated.CheckEligibilityResponse;
import tn.examflow.registrar.generated.GetGradeStatusRequest;
import tn.examflow.registrar.generated.GetGradeStatusResponse;
import tn.examflow.registrar.generated.GradeStatusType;
import tn.examflow.registrar.generated.PublishGradeRequest;
import tn.examflow.registrar.generated.PublishGradeResponse;
import tn.examflow.registrar.model.PublishedGrade;
import tn.examflow.registrar.service.RegistrarService;
import tn.examflow.registrar.service.RegistrarService.PublishResult;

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
        response.setCheckedAt(toXml(checkedAt));
        return response;
    }

    @PayloadRoot(namespace = WebServiceConfig.NAMESPACE, localPart = "PublishGradeRequest")
    @ResponsePayload
    public PublishGradeResponse publishGrade(@RequestPayload PublishGradeRequest request) {
        PublishResult result = service.publishGrade(request.getExamId(), request.getStudentId(),
                request.getCourseCode(), request.getGrade());

        PublishGradeResponse response = new PublishGradeResponse();
        response.setStatus(GradeStatusType.PUBLISHED);
        response.setReplayed(result.replayed());
        response.setPublishedAt(toXml(result.grade().getPublishedAt()));
        return response;
    }

    @PayloadRoot(namespace = WebServiceConfig.NAMESPACE, localPart = "GetGradeStatusRequest")
    @ResponsePayload
    public GetGradeStatusResponse getGradeStatus(@RequestPayload GetGradeStatusRequest request) {
        Optional<PublishedGrade> published =
                service.findPublishedGrade(request.getExamId(), request.getStudentId());

        GetGradeStatusResponse response = new GetGradeStatusResponse();
        if (published.isPresent()) {
            response.setStatus(GradeStatusType.PUBLISHED);
            response.setGrade(published.get().getGrade());
            response.setPublishedAt(toXml(published.get().getPublishedAt()));
        } else {
            // grade and publishedAt stay absent (minOccurs="0" in the XSD)
            response.setStatus(GradeStatusType.NOT_PUBLISHED);
        }
        return response;
    }

    /** Instant (UTC) to the XML dateTime type, truncated to milliseconds. */
    private XMLGregorianCalendar toXml(Instant instant) {
        return dates.newXMLGregorianCalendar(instant.truncatedTo(ChronoUnit.MILLIS).toString());
    }
}