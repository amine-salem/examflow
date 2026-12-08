package tn.examflow.session.v1.monitoring;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(MonitoringProperties.class)
public class MonitoringConfig {

    // @ConditionalOnMissingBean is only honoured in an @AutoConfiguration class; in a
    // plain @Configuration it is registration-order dependent. session-service declares
    // no other Clock, so the plain @Bean is both sufficient and honest.
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public CheatPolicy cheatPolicy(MonitoringProperties properties) {
        return new CheatPolicy(
                properties.getTabSwitchWarn(),
                properties.getTabSwitchAlert(),
                properties.getPasteAlert());
    }
}
