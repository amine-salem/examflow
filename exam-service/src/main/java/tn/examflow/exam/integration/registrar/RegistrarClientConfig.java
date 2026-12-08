package tn.examflow.exam.integration.registrar;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webservices.client.HttpWebServiceMessageSenderBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.transport.WebServiceMessageSender;

/**
 * Configures the SOAP {@link WebServiceTemplate} and JAXB marshaller for
 * {@code registrar-service} (plan section 8 item 5).
 */
@Configuration
@EnableConfigurationProperties(RegistrarProperties.class)
public class RegistrarClientConfig {

    private static final String GENERATED_PACKAGE = "tn.examflow.exam.integration.registrar.generated";

    @Bean
    public Jaxb2Marshaller registrarMarshaller() {
        Jaxb2Marshaller marshaller = new Jaxb2Marshaller();
        marshaller.setContextPath(GENERATED_PACKAGE);
        return marshaller;
    }

    @Bean
    public WebServiceTemplate registrarWebServiceTemplate(Jaxb2Marshaller registrarMarshaller,
                                                          RegistrarProperties properties) {
        WebServiceMessageSender messageSender = new HttpWebServiceMessageSenderBuilder()
                .setConnectTimeout(properties.getClient().getConnectTimeout())
                .setReadTimeout(properties.getClient().getReadTimeout())
                .build();

        WebServiceTemplate template = new WebServiceTemplate(registrarMarshaller);
        template.setDefaultUri(properties.getClient().getUrl());
        template.setMessageSender(messageSender);
        return template;
    }
}
