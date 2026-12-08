package tn.examflow.exam.integration.registrar;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for the registrar SOAP client and eligibility cache
 * (configured in {@code registrar-client.yml}).
 */
@ConfigurationProperties(prefix = "registrar")
public class RegistrarProperties {

    private Client client = new Client();
    private Duration eligibilityCacheTtl = Duration.ofHours(24);

    public Client getClient() {
        return client;
    }

    public void setClient(Client client) {
        this.client = client;
    }

    public Duration getEligibilityCacheTtl() {
        return eligibilityCacheTtl;
    }

    public void setEligibilityCacheTtl(Duration eligibilityCacheTtl) {
        this.eligibilityCacheTtl = eligibilityCacheTtl;
    }

    public static class Client {

        private String url = "http://localhost:8083/ws";
        private Duration connectTimeout = Duration.ofSeconds(1);
        private Duration readTimeout = Duration.ofSeconds(2);

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public Duration getConnectTimeout() {
            return connectTimeout;
        }

        public void setConnectTimeout(Duration connectTimeout) {
            this.connectTimeout = connectTimeout;
        }

        public Duration getReadTimeout() {
            return readTimeout;
        }

        public void setReadTimeout(Duration readTimeout) {
            this.readTimeout = readTimeout;
        }
    }
}
