package tn.examflow.simulator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/**
 * ExamFlow exam-simulator: fake students for the demo (plan section 9, step 5).
 *
 * <p>No web server ({@code spring.main.web-application-type=none}). A
 * {@link org.springframework.boot.CommandLineRunner} starts exams through the
 * gateway over REST, then speaks {@code MonitoringService.LiveExam} over gRPC.
 */
@SpringBootApplication
public class ExamSimulatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(ExamSimulatorApplication.class, args);
    }

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }
}
