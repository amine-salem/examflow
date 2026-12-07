package tn.examflow.exam.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tn.examflow.exam.grading.GradingEngine;

/**
 * Registers the domain classes that carry no Spring annotations of their own.
 *
 * <p>{@code GradingEngine} is deliberately a plain class (section 7 item 6), so it cannot be
 * found by component scanning. Declaring it here keeps the whole {@code grading/} package free of
 * Spring imports, which is what lets its rules be unit-tested with {@code new} and no context -
 * the only part of the grading path a unit test can prove.
 */
@Configuration
public class DomainBeans {

    @Bean
    public GradingEngine gradingEngine() {
        return new GradingEngine();
    }
}
