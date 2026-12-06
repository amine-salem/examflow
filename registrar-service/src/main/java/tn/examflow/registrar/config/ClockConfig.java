package tn.examflow.registrar.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides the Clock used everywhere instead of calling Instant.now() directly,
 * so tests can freeze time (plan section 6.9).
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}