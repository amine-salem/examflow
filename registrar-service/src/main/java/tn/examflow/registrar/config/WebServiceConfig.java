package tn.examflow.registrar.config;

import java.util.List;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.config.annotation.EnableWs;
import org.springframework.ws.config.annotation.WsConfigurerAdapter;
import org.springframework.ws.server.EndpointInterceptor;
import org.springframework.ws.soap.server.endpoint.interceptor.PayloadValidatingInterceptor;
import org.springframework.ws.transport.http.MessageDispatcherServlet;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;

/**
 * SOAP configuration of the registrar (contract-first).
 *
 * <p>The contract is contracts/soap/registrar.xsd. The WSDL is generated from it
 * and served at /ws/registrar.wsdl. Every message is validated against it.
 */
@EnableWs
@Configuration
public class WebServiceConfig extends WsConfigurerAdapter {

    /** Namespace of the contract (must match the targetNamespace of registrar.xsd). */
    public static final String NAMESPACE = "http://examflow.tn/registrar/v1";

    /**
     * Receives every SOAP message sent to /ws/* and routes it to the right endpoint.
     * The bean is named "messageDispatcherServlet" so Spring Boot does not create
     * its own default one (which would listen on /services/*).
     */
    @Bean
    public ServletRegistrationBean<MessageDispatcherServlet> messageDispatcherServlet(
            ApplicationContext applicationContext) {
        MessageDispatcherServlet servlet = new MessageDispatcherServlet();
        servlet.setApplicationContext(applicationContext);
        // The address written inside the WSDL follows the host that asked for it.
        servlet.setTransformWsdlLocations(true);
        return new ServletRegistrationBean<>(servlet, "/ws/*");
    }

    /** The XSD, loaded from the classpath (the pom puts it there). */
    @Bean
    public XsdSchema registrarSchema() {
        return new SimpleXsdSchema(new ClassPathResource("registrar.xsd"));
    }

    /**
     * Builds the WSDL from the XSD. The bean name "registrar" gives the file name,
     * so the WSDL is available at /ws/registrar.wsdl. Spring pairs each
     * XxxRequest / XxxResponse element into an operation: CheckEligibility,
     * PublishGrade and GetGradeStatus.
     */
    @Bean(name = "registrar")
    public DefaultWsdl11Definition registrarWsdl(XsdSchema registrarSchema) {
        DefaultWsdl11Definition wsdl = new DefaultWsdl11Definition();
        wsdl.setPortTypeName("RegistrarPort");
        wsdl.setLocationUri("/ws");
        wsdl.setTargetNamespace(NAMESPACE);
        wsdl.setSchema(registrarSchema);
        // By default Spring treats any element ending with "Fault" as a fault of an
        // operation. Our detail element is called RegistrarFault, so Spring invented
        // a fake operation named "Registrar". This suffix matches no element, which
        // removes the fake operation. The detail is still defined in the XSD and is
        // still returned inside every SOAP fault at runtime.
        wsdl.setFaultSuffix("NoSuchFaultSuffix");
        return wsdl;
    }

    /**
     * Checks every request AND every response against registrar.xsd. A request that
     * breaks the contract (grade 25, missing field...) is refused with a Client fault
     * before any of our code runs.
     */
    @Bean
    public PayloadValidatingInterceptor payloadValidatingInterceptor(XsdSchema registrarSchema) {
        PayloadValidatingInterceptor interceptor = new PayloadValidatingInterceptor();
        interceptor.setXsdSchema(registrarSchema);
        interceptor.setValidateRequest(true);
        interceptor.setValidateResponse(true);
        return interceptor;
    }

    @Override
    public void addInterceptors(List<EndpointInterceptor> interceptors) {
        interceptors.add(payloadValidatingInterceptor(registrarSchema()));
    }
}