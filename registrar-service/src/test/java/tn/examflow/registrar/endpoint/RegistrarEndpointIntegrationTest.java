package tn.examflow.registrar.endpoint;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.ws.test.server.RequestCreators.withPayload;
import static org.springframework.ws.test.server.ResponseMatchers.clientOrSenderFault;
import static org.springframework.ws.test.server.ResponseMatchers.noFault;
import static org.springframework.ws.test.server.ResponseMatchers.xpath;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.webservices.server.WebServiceServerTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.ws.test.server.MockWebServiceClient;
import org.springframework.xml.transform.StringSource;
import tn.examflow.registrar.config.WebServiceConfig;
import tn.examflow.registrar.exception.RegistrarException;
import tn.examflow.registrar.exception.RegistrarSoapFaultResolver;
import tn.examflow.registrar.generated.FaultCodeType;
import tn.examflow.registrar.model.PublishedGrade;
import tn.examflow.registrar.service.RegistrarService;
import tn.examflow.registrar.service.RegistrarService.PublishResult;

/**
 * SOAP contract and fault-detail integration tests using {@link MockWebServiceClient}.
 *
 * <p>Covers the normal operations plus every one of the 4 contract faults in
 * {@code contracts/soap/registrar.xsd} and XSD validation (plan section 8).
 */
@WebServiceServerTest(RegistrarEndpoint.class)
@Import({WebServiceConfig.class, RegistrarSoapFaultResolver.class})
class RegistrarEndpointIntegrationTest {

    private static final Map<String, String> NS = Map.of("reg", WebServiceConfig.NAMESPACE);
    private static final Instant NOW = Instant.parse("2026-12-07T10:15:30Z");

    @Autowired
    private MockWebServiceClient client;

    @MockBean
    private RegistrarService registrarService;

    @Test
    @DisplayName("CheckEligibility returns eligible=true and checkedAt")
    void checkEligibilityOk() {
        when(registrarService.checkEligibility("S001", "SOA101")).thenReturn(NOW);

        StringSource request = new StringSource("""
                <reg:CheckEligibilityRequest xmlns:reg="http://examflow.tn/registrar/v1">
                  <reg:studentId>S001</reg:studentId>
                  <reg:courseCode>SOA101</reg:courseCode>
                </reg:CheckEligibilityRequest>
                """);

        client.sendRequest(withPayload(request))
                .andExpect(noFault())
                .andExpect(xpath("/reg:CheckEligibilityResponse/reg:eligible", NS).evaluatesTo("true"))
                .andExpect(xpath("/reg:CheckEligibilityResponse/reg:checkedAt", NS).exists());
    }

    @Test
    @DisplayName("CheckEligibility fault: STUDENT_NOT_ENROLLED carries RegistrarFault detail")
    void checkEligibilityNotEnrolled() {
        when(registrarService.checkEligibility("S003", "SOA101"))
                .thenThrow(new RegistrarException(FaultCodeType.STUDENT_NOT_ENROLLED,
                        "Student S003 is not enrolled in SOA101"));

        StringSource request = new StringSource("""
                <reg:CheckEligibilityRequest xmlns:reg="http://examflow.tn/registrar/v1">
                  <reg:studentId>S003</reg:studentId>
                  <reg:courseCode>SOA101</reg:courseCode>
                </reg:CheckEligibilityRequest>
                """);

        client.sendRequest(withPayload(request))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//reg:RegistrarFault/reg:code", NS).evaluatesTo("STUDENT_NOT_ENROLLED"))
                .andExpect(xpath("//reg:RegistrarFault/reg:message", NS)
                        .evaluatesTo("Student S003 is not enrolled in SOA101"));
    }

    @Test
    @DisplayName("CheckEligibility fault: FEES_UNPAID carries RegistrarFault detail")
    void checkEligibilityFeesUnpaid() {
        when(registrarService.checkEligibility("S002", "SOA101"))
                .thenThrow(new RegistrarException(FaultCodeType.FEES_UNPAID,
                        "Student S002 has unpaid fees"));

        StringSource request = new StringSource("""
                <reg:CheckEligibilityRequest xmlns:reg="http://examflow.tn/registrar/v1">
                  <reg:studentId>S002</reg:studentId>
                  <reg:courseCode>SOA101</reg:courseCode>
                </reg:CheckEligibilityRequest>
                """);

        client.sendRequest(withPayload(request))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//reg:RegistrarFault/reg:code", NS).evaluatesTo("FEES_UNPAID"))
                .andExpect(xpath("//reg:RegistrarFault/reg:message", NS)
                        .evaluatesTo("Student S002 has unpaid fees"));
    }

    @Test
    @DisplayName("PublishGrade returns PUBLISHED and replayed=false/true")
    void publishGradeOkAndReplay() {
        PublishedGrade saved = new PublishedGrade("exam-1", "S001", "SOA101", new BigDecimal("16.25"), NOW);
        when(registrarService.publishGrade(eq("exam-1"), eq("S001"), eq("SOA101"), eq(new BigDecimal("16.25"))))
                .thenReturn(new PublishResult(saved, false))
                .thenReturn(new PublishResult(saved, true));

        StringSource request = new StringSource("""
                <reg:PublishGradeRequest xmlns:reg="http://examflow.tn/registrar/v1">
                  <reg:examId>exam-1</reg:examId>
                  <reg:studentId>S001</reg:studentId>
                  <reg:courseCode>SOA101</reg:courseCode>
                  <reg:grade>16.25</reg:grade>
                </reg:PublishGradeRequest>
                """);

        client.sendRequest(withPayload(request))
                .andExpect(noFault())
                .andExpect(xpath("/reg:PublishGradeResponse/reg:status", NS).evaluatesTo("PUBLISHED"))
                .andExpect(xpath("/reg:PublishGradeResponse/reg:replayed", NS).evaluatesTo("false"));

        client.sendRequest(withPayload(request))
                .andExpect(noFault())
                .andExpect(xpath("/reg:PublishGradeResponse/reg:status", NS).evaluatesTo("PUBLISHED"))
                .andExpect(xpath("/reg:PublishGradeResponse/reg:replayed", NS).evaluatesTo("true"));
    }

    @Test
    @DisplayName("PublishGrade fault: EXAM_PERIOD_CLOSED carries RegistrarFault detail")
    void publishGradePeriodClosed() {
        when(registrarService.publishGrade("exam-1", "S001", "OLD100", new BigDecimal("14.00")))
                .thenThrow(new RegistrarException(FaultCodeType.EXAM_PERIOD_CLOSED,
                        "Grade entry is closed for course OLD100"));

        StringSource request = new StringSource("""
                <reg:PublishGradeRequest xmlns:reg="http://examflow.tn/registrar/v1">
                  <reg:examId>exam-1</reg:examId>
                  <reg:studentId>S001</reg:studentId>
                  <reg:courseCode>OLD100</reg:courseCode>
                  <reg:grade>14.00</reg:grade>
                </reg:PublishGradeRequest>
                """);

        client.sendRequest(withPayload(request))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//reg:RegistrarFault/reg:code", NS).evaluatesTo("EXAM_PERIOD_CLOSED"))
                .andExpect(xpath("//reg:RegistrarFault/reg:message", NS)
                        .evaluatesTo("Grade entry is closed for course OLD100"));
    }

    @Test
    @DisplayName("PublishGrade fault: GRADE_ALREADY_PUBLISHED carries RegistrarFault detail")
    void publishGradeAlreadyPublished() {
        when(registrarService.publishGrade("exam-1", "S001", "SOA101", new BigDecimal("18.00")))
                .thenThrow(new RegistrarException(FaultCodeType.GRADE_ALREADY_PUBLISHED,
                        "A different grade is already published for exam exam-1 and student S001"));

        StringSource request = new StringSource("""
                <reg:PublishGradeRequest xmlns:reg="http://examflow.tn/registrar/v1">
                  <reg:examId>exam-1</reg:examId>
                  <reg:studentId>S001</reg:studentId>
                  <reg:courseCode>SOA101</reg:courseCode>
                  <reg:grade>18.00</reg:grade>
                </reg:PublishGradeRequest>
                """);

        client.sendRequest(withPayload(request))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//reg:RegistrarFault/reg:code", NS).evaluatesTo("GRADE_ALREADY_PUBLISHED"));
    }

    @Test
    @DisplayName("GetGradeStatus returns PUBLISHED with grade or NOT_PUBLISHED without grade")
    void getGradeStatus() {
        PublishedGrade saved = new PublishedGrade("exam-1", "S001", "SOA101", new BigDecimal("15.00"), NOW);
        when(registrarService.findPublishedGrade("exam-1", "S001")).thenReturn(Optional.of(saved));
        when(registrarService.findPublishedGrade("exam-2", "S001")).thenReturn(Optional.empty());

        client.sendRequest(withPayload(new StringSource("""
                <reg:GetGradeStatusRequest xmlns:reg="http://examflow.tn/registrar/v1">
                  <reg:examId>exam-1</reg:examId>
                  <reg:studentId>S001</reg:studentId>
                </reg:GetGradeStatusRequest>
                """)))
                .andExpect(noFault())
                .andExpect(xpath("/reg:GetGradeStatusResponse/reg:status", NS).evaluatesTo("PUBLISHED"))
                .andExpect(xpath("/reg:GetGradeStatusResponse/reg:grade", NS).evaluatesTo("15.00"));

        client.sendRequest(withPayload(new StringSource("""
                <reg:GetGradeStatusRequest xmlns:reg="http://examflow.tn/registrar/v1">
                  <reg:examId>exam-2</reg:examId>
                  <reg:studentId>S001</reg:studentId>
                </reg:GetGradeStatusRequest>
                """)))
                .andExpect(noFault())
                .andExpect(xpath("/reg:GetGradeStatusResponse/reg:status", NS).evaluatesTo("NOT_PUBLISHED"))
                .andExpect(xpath("/reg:GetGradeStatusResponse/reg:grade", NS).doesNotExist());
    }

    @Test
    @DisplayName("XSD validation rejects out-of-range grade (> 20) before endpoint runs")
    void xsdValidationRejectsInvalidGrade() {
        StringSource invalidRequest = new StringSource("""
                <reg:PublishGradeRequest xmlns:reg="http://examflow.tn/registrar/v1">
                  <reg:examId>exam-1</reg:examId>
                  <reg:studentId>S001</reg:studentId>
                  <reg:courseCode>SOA101</reg:courseCode>
                  <reg:grade>25.00</reg:grade>
                </reg:PublishGradeRequest>
                """);

        client.sendRequest(withPayload(invalidRequest))
                .andExpect(clientOrSenderFault());
    }
}
