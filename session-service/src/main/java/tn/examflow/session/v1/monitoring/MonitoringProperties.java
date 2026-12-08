package tn.examflow.session.v1.monitoring;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Thresholds from {@code monitoring.yml} / environment variables (plan Day 2).
 */
@ConfigurationProperties(prefix = "monitoring")
public class MonitoringProperties {

    private int tabSwitchWarn = 2;
    private int tabSwitchAlert = 4;
    private int pasteAlert = 1;
    private Duration heartbeatTimeout = Duration.ofSeconds(15);
    private Duration startupGrace = Duration.ofSeconds(15);

    public int getTabSwitchWarn() {
        return tabSwitchWarn;
    }

    public void setTabSwitchWarn(int tabSwitchWarn) {
        this.tabSwitchWarn = tabSwitchWarn;
    }

    public int getTabSwitchAlert() {
        return tabSwitchAlert;
    }

    public void setTabSwitchAlert(int tabSwitchAlert) {
        this.tabSwitchAlert = tabSwitchAlert;
    }

    public int getPasteAlert() {
        return pasteAlert;
    }

    public void setPasteAlert(int pasteAlert) {
        this.pasteAlert = pasteAlert;
    }

    public Duration getHeartbeatTimeout() {
        return heartbeatTimeout;
    }

    public void setHeartbeatTimeout(Duration heartbeatTimeout) {
        this.heartbeatTimeout = heartbeatTimeout;
    }

    public Duration getStartupGrace() {
        return startupGrace;
    }

    public void setStartupGrace(Duration startupGrace) {
        this.startupGrace = startupGrace;
    }
}
