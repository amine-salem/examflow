package tn.examflow.exam;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * ExamFlow exam-service: the REST API used by the web page.
 *
 * <p>It owns exams, questions, answers and grades. It reaches registrar-service over SOAP and
 * session-service over gRPC, but only through the interfaces in {@code port/} - no protocol
 * type ever appears in the business code.
 */
@SpringBootApplication
public class ExamServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(ExamServiceApplication.class, args);
    }
}
