package tn.examflow.exam;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.servers.Server;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * ExamFlow exam-service: the REST API used by the web page.
 *
 * <p>It owns exams, questions, answers and grades. It reaches registrar-service over SOAP and
 * session-service over gRPC, but only through the interfaces in {@code port/} - no protocol
 * type ever appears in the business code.
 *
 * <p><b>Why the API is named here.</b> Without {@code @OpenAPIDefinition} springdoc emits
 * {@code title: OpenAPI definition, version: v0} and a {@code servers} entry built from
 * whichever host and port the doc happened to be fetched from - so the export checked into
 * {@code contracts/openapi/exam-service-v1-generated.yaml} carried one developer's local port.
 * The relative server URL is the context path, which resolves against the page's own origin and
 * is therefore right whether the doc is read directly or through the gateway.
 */
@SpringBootApplication
@OpenAPIDefinition(
        info = @Info(title = "ExamFlow exam-service", version = "v1",
                description = "The REST half of ExamFlow. Errors are RFC 7807 problem+json "
                        + "and carry a `code` from contracts/errors.md; clients branch on "
                        + "`code`, never on `detail`."),
        servers = @Server(url = "/api/v1", description = "This service, behind its context path"))
public class ExamServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(ExamServiceApplication.class, args);
    }
}
