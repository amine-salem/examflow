package tn.examflow.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * ExamFlow api-gateway.
 *
 * <p>Routes are declared in {@code application.yml} rather than in Java, so changing
 * where a path points does not need a recompile. There is no business logic here and
 * there never should be: the gateway forwards and serves files, nothing else.
 */
@SpringBootApplication
public class ApiGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
