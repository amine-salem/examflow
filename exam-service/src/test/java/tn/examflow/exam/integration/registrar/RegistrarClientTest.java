package tn.examflow.exam.integration.registrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.springboot3.circuitbreaker.autoconfigure.CircuitBreakerAutoConfiguration;
import io.github.resilience4j.springboot3.retry.autoconfigure.RetryAutoConfiguration;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.ws.WebServiceMessage;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.soap.saaj.SaajSoapMessageFactory;
import org.springframework.ws.transport.WebServiceConnection;
import org.springframework.ws.transport.WebServiceMessageSender;
import tn.examflow.exam.integration.registrar.RegistrarClient.PublishResponse;
import tn.examflow.exam.integration.registrar.generated.FaultCodeType;

/**
 * Tests {@link RegistrarClient} over the real {@link WebServiceTemplate}, JAXB marshaller,
 * fault detail extraction, Resilience4j {@code @Retry} (2 attempts) and {@code @CircuitBreaker}.
 */
@SpringBootTest(
        classes = {RegistrarClientConfig.class, RegistrarClient.class},
        properties = {"spring.config.import=classpath:registrar-client.yml"}
)
@ImportAutoConfiguration({
        AopAutoConfiguration.class,
        CircuitBreakerAutoConfiguration.class,
        RetryAutoConfiguration.class
})
class RegistrarClientTest {

    @Autowired
    private RegistrarClient registrarClient;

    @Autowired
    private WebServiceTemplate webServiceTemplate;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    private final Queue<Supplier<String>> responses = new ArrayDeque<>();
    private final AtomicInteger callsSent = new AtomicInteger(0);

    @BeforeEach
    void setUp() {
        responses.clear();
        callsSent.set(0);
        circuitBreakerRegistry.circuitBreaker("registrar").reset();
        webServiceTemplate.setMessageSender(new StubSoapSender(responses, callsSent));
    }

    @Test
    @DisplayName("checkEligibility parses normal SOAP response")
    void checkEligibilityNormal() {
        responses.add(() -> soapEnvelope("""
                <ns:CheckEligibilityResponse xmlns:ns="http://examflow.tn/registrar/v1">
                  <ns:eligible>true</ns:eligible>
                  <ns:checkedAt>2026-12-07T10:15:30Z</ns:checkedAt>
                </ns:CheckEligibilityResponse>
                """));

        Instant checkedAt = registrarClient.checkEligibility("S001", "SOA101");

        assertThat(checkedAt).isEqualTo(Instant.parse("2026-12-07T10:15:30Z"));
        assertThat(callsSent.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("business fault (FEES_UNPAID) is read from <RegistrarFault> detail and NEVER retried")
    void businessFaultNotRetried() {
        responses.add(() -> soapFault("FEES_UNPAID", "Unpaid tuition fees"));

        assertThatThrownBy(() -> registrarClient.checkEligibility("S002", "SOA101"))
                .isInstanceOf(RegistrarBusinessFaultException.class)
                .satisfies(ex -> {
                    RegistrarBusinessFaultException biz = (RegistrarBusinessFaultException) ex;
                    assertThat(biz.getFaultCode()).isEqualTo(FaultCodeType.FEES_UNPAID);
                    assertThat(biz.getMessage()).isEqualTo("Unpaid tuition fees");
                });

        // Ignored by Retry -> sent exactly once, circuit stays CLOSED.
        assertThat(callsSent.get()).isEqualTo(1);
        assertThat(circuitBreakerRegistry.circuitBreaker("registrar").getState())
                .isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("timeout retries once (2 attempts total) and throws RegistrarUnavailableException")
    void timeoutRetriedTwiceThenFails() {
        responses.add(() -> {
            throw sneaky(new SocketTimeoutException("read timed out"));
        });
        responses.add(() -> {
            throw sneaky(new SocketTimeoutException("read timed out"));
        });

        assertThatThrownBy(() -> registrarClient.checkEligibility("S001", "SOA101"))
                .isInstanceOf(RegistrarUnavailableException.class);

        assertThat(callsSent.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("circuit breaker opens after 4 failed calls and short-circuits the 5th")
    void circuitBreakerOpens() {
        for (int i = 0; i < 8; i++) {
            responses.add(() -> {
                throw sneaky(new SocketTimeoutException("connection timed out"));
            });
        }

        // 4 calls * 2 retry attempts = 8 wire calls
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> registrarClient.checkEligibility("S001", "SOA101"))
                    .isInstanceOf(RegistrarUnavailableException.class);
        }

        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("registrar");
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        int countAtOpen = callsSent.get();

        // 5th call fails immediately via fallback without hitting transport
        assertThatThrownBy(() -> registrarClient.checkEligibility("S001", "SOA101"))
                .isInstanceOf(RegistrarUnavailableException.class);
        assertThat(callsSent.get()).isEqualTo(countAtOpen);
    }

    @Test
    @DisplayName("publishGrade parses normal, replayed, and business fault responses")
    void publishGradeNormalReplayAndFault() {
        UUID examId = UUID.fromString("3f2a9c10-5b7e-4c1d-9a3e-77c0b1d2e4f5");
        responses.add(() -> soapEnvelope("""
                <ns:PublishGradeResponse xmlns:ns="http://examflow.tn/registrar/v1">
                  <ns:status>PUBLISHED</ns:status>
                  <ns:replayed>true</ns:replayed>
                  <ns:publishedAt>2026-12-07T11:00:00Z</ns:publishedAt>
                </ns:PublishGradeResponse>
                """));
        responses.add(() -> soapFault("EXAM_PERIOD_CLOSED", "Course OLD100 closed"));

        PublishResponse ok = registrarClient.publishGrade(examId, "S001", "SOA101", new BigDecimal("15.50"));
        assertThat(ok.replayed()).isTrue();
        assertThat(ok.publishedAt()).isEqualTo(Instant.parse("2026-12-07T11:00:00Z"));

        assertThatThrownBy(() -> registrarClient.publishGrade(examId, "S001", "OLD100", new BigDecimal("15.50")))
                .isInstanceOf(RegistrarBusinessFaultException.class)
                .extracting(e -> ((RegistrarBusinessFaultException) e).getFaultCode())
                .isEqualTo(FaultCodeType.EXAM_PERIOD_CLOSED);
    }

    private static String soapEnvelope(String bodyXml) {
        return """
                <SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/">
                  <SOAP-ENV:Header/>
                  <SOAP-ENV:Body>
                    %s
                  </SOAP-ENV:Body>
                </SOAP-ENV:Envelope>
                """.formatted(bodyXml);
    }

    private static String soapFault(String code, String message) {
        return soapEnvelope("""
                <SOAP-ENV:Fault>
                  <faultcode>SOAP-ENV:Client</faultcode>
                  <faultstring>Human readable text that must never be parsed</faultstring>
                  <detail>
                    <ns:RegistrarFault xmlns:ns="http://examflow.tn/registrar/v1">
                      <ns:code>%s</ns:code>
                      <ns:message>%s</ns:message>
                    </ns:RegistrarFault>
                  </detail>
                </SOAP-ENV:Fault>
                """.formatted(code, message));
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> RuntimeException sneaky(Throwable t) throws E {
        throw (E) t;
    }

    /**
     * Minimal in-memory {@link WebServiceMessageSender} so {@link WebServiceTemplate} runs
     * end-to-end without requiring {@code spring-ws-test} in {@code exam-service/pom.xml}.
     */
    private static final class StubSoapSender implements WebServiceMessageSender {

        private final Queue<Supplier<String>> responses;
        private final AtomicInteger callsSent;
        private final SaajSoapMessageFactory messageFactory = new SaajSoapMessageFactory();

        private StubSoapSender(Queue<Supplier<String>> responses, AtomicInteger callsSent) {
            this.responses = responses;
            this.callsSent = callsSent;
            this.messageFactory.afterPropertiesSet();
        }

        @Override
        public WebServiceConnection createConnection(URI uri) {
            return new WebServiceConnection() {
                @Override
                public void send(WebServiceMessage message) throws IOException {
                    callsSent.incrementAndGet();
                    message.writeTo(new ByteArrayOutputStream());
                }

                @Override
                public WebServiceMessage receive(
                        org.springframework.ws.WebServiceMessageFactory factory) throws IOException {
                    Supplier<String> next = responses.poll();
                    if (next == null) {
                        throw new IOException("No stub SOAP response configured");
                    }
                    String xml = next.get();
                    return messageFactory.createWebServiceMessage(
                            new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
                }

                @Override
                public URI getUri() {
                    return uri;
                }

                @Override
                public boolean hasError() {
                    return false;
                }

                @Override
                public String getErrorMessage() {
                    return null;
                }

                @Override
                public void close() {
                }
            };
        }

        @Override
        public boolean supports(URI uri) {
            return true;
        }
    }
}
