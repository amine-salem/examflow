package tn.examflow.session.v1.monitoring;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(MonitoringProperties.class)
public class MonitoringConfig {

    @Bean
    @ConditionalOnMissingBean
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
