package tn.examflow.registrar.exception;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Marshaller;
import java.util.Properties;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.ws.soap.SoapFault;
import org.springframework.ws.soap.SoapFaultDetail;
import org.springframework.ws.soap.server.endpoint.SoapFaultDefinition;
import org.springframework.ws.soap.server.endpoint.SoapFaultMappingExceptionResolver;
import tn.examflow.registrar.generated.RegistrarFault;

/**
 * Maps {@link RegistrarException} to a SOAP Fault carrying the schema-defined
 * {@code <RegistrarFault><code>...</code><message>...</message></RegistrarFault>} detail.
 *
 * <p>Clients (including {@code exam-service}) read {@code <code>} from this detail element,
 * never from the human-readable fault string (plan section 6.4).
 */
@Component
public class RegistrarSoapFaultResolver extends SoapFaultMappingExceptionResolver {

    private final JAXBContext jaxbContext;

    public RegistrarSoapFaultResolver() {
        try {
            this.jaxbContext = JAXBContext.newInstance(RegistrarFault.class);
        } catch (JAXBException e) {
            throw new IllegalStateException("Failed to initialize JAXBContext for RegistrarFault", e);
        }

        SoapFaultDefinition defaultFault = new SoapFaultDefinition();
        defaultFault.setFaultCode(SoapFaultDefinition.SERVER);
        defaultFault.setFaultStringOrReason("Internal registrar error");
        setDefaultFault(defaultFault);

        Properties mappings = new Properties();
        mappings.setProperty(RegistrarException.class.getName(), SoapFaultDefinition.CLIENT.toString());
        setExceptionMappings(mappings);

        setOrder(Ordered.HIGHEST_PRECEDENCE);
    }

    @Override
    protected void customizeFault(Object endpoint, Exception ex, SoapFault fault) {
        if (!(ex instanceof RegistrarException registrarEx)) {
            return;
        }
        RegistrarFault detailPayload = new RegistrarFault();
        detailPayload.setCode(registrarEx.getCode());
        detailPayload.setMessage(registrarEx.getMessage() != null
                ? registrarEx.getMessage()
                : registrarEx.getCode().value());

        SoapFaultDetail detail = fault.addFaultDetail();
        try {
            Marshaller marshaller = jaxbContext.createMarshaller();
            marshaller.marshal(detailPayload, detail.getResult());
        } catch (JAXBException e) {
            throw new IllegalStateException("Failed to marshal RegistrarFault detail", e);
        }
    }
}
