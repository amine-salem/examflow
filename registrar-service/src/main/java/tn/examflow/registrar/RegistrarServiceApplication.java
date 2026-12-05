package tn.examflow.registrar;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point of the registrar service (the "old university system").
 *
 * <p>{@code @SpringBootApplication} tells Spring to scan this package
 * ({@code tn.examflow.registrar}) and its sub-packages for components, and to
 * configure everything it finds on the classpath (web services, JPA, Flyway...).
 */
@SpringBootApplication
public class RegistrarServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(RegistrarServiceApplication.class, args);
    }
}
