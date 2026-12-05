package tn.examflow.exam.common;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The single source of time for exam-service.
 *
 * <p>Plan section 6.9: use {@link java.time.Instant} in UTC everywhere and inject a
 * {@link Clock} instead of calling {@code Instant.now()} directly, so tests can freeze time.
 * Every class that needs the current instant takes a {@code Clock} in its constructor.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
