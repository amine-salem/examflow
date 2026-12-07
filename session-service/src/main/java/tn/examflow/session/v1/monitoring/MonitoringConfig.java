package tn.examflow.session.v1.monitoring;

import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MonitoringConfig {

    @Bean
    @ConditionalOnMissingBean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public CheatPolicy cheatPolicy(
            @Value("${monitoring.tab-switch-warn:2}") int tabSwitchWarn,
            @Value("${monitoring.tab-switch-alert:4}") int tabSwitchAlert,
            @Value("${monitoring.paste-alert:1}") int pasteAlert) {
        return new CheatPolicy(tabSwitchWarn, tabSwitchAlert, pasteAlert);
    }
}
