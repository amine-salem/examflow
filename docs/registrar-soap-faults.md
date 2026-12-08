# registrar-service: faults carry no `code`, which blocks the SOAP adapter

Found on 8 Dec 2026 by sending real SOAP requests to the running container
(`docker compose up`, `registrar-service` on 8083). Reported, not patched — §10 owns this module.

## What the contract asks for

`contracts/soap/registrar.xsd`, with its own comment spelling out the intent:

```xml
<!-- Every SOAP fault carries this element in its detail.
     The client reads <code>, never the fault text. -->
<xs:element name="RegistrarFault">
  <xs:complexType>
    <xs:sequence>
      <xs:element name="code" type="tns:FaultCodeType"/>
      <xs:element name="message" type="xs:string"/>
    </xs:sequence>
  </xs:complexType>
</xs:element>
```

## What the service actually sends

```
POST http://localhost:8083/ws        CheckEligibilityRequest  studentId=S002  courseCode=SOA101
```

```xml
<SOAP-ENV:Fault>
  <faultcode>SOAP-ENV:Server</faultcode>
  <faultstring xml:lang="en">Student S002 has unpaid fees</faultstring>
</SOAP-ENV:Fault>
```

No `<detail>`, so no `RegistrarFault`, so no `code`. (HTTP 500 is correct for a SOAP 1.1 fault —
that part is fine.) The served WSDL at `/ws/registrar.wsdl` also declares **no `wsdl:fault`** on
any of the three operations, so the fault contract is invisible to a generated client too.

S001 is correct and working: `<eligible>true</eligible>`.

## Why this is worth fixing before the adapter is written

`exam-service` has **no registrar SOAP adapter yet** — it is the last missing piece, and Compose
currently runs the `fake-registrar` profile because of it. Whoever writes that adapter has to map
a registrar refusal onto one of two error codes from `contracts/errors.md`:

| Registrar says | exam-service must answer |
|---|---|
| fees unpaid | `403 FEES_UNPAID` |
| not enrolled | `403 STUDENT_NOT_ENROLLED` |

With the fault as it stands, the only thing distinguishing those two cases is the **English
prose** in `faultstring`. So the adapter would have to do:

```java
if (fault.getFaultString().contains("unpaid fees")) { … }   // please no
```

That breaks the rule the whole project is built on — the same rule this service's own XSD states
in a comment, and the one `contracts/errors.md` applies to the REST side: *branch on `code`,
never on the human-readable text*. A reworded message, a translation, or a typo fix would
silently turn a `FEES_UNPAID` into an unknown error.

It is also the difference between a clean adapter and a fragile one on the day the real
(non-`fake`) profile is demonstrated.

## The fix

Throw a fault whose detail carries `RegistrarFault`. With Spring-WS this is a
`SoapFaultDefinitionExceptionResolver` / custom `SoapFaultMappingExceptionResolver`, or more
directly an exception resolver that writes the detail element:

```java
SoapFault fault = body.addServerOrReceiverFault(message, Locale.ENGLISH);
SoapFaultDetail detail = fault.addFaultDetail();
Result result = detail.addFaultDetailElement(
        new QName("http://examflow.tn/registrar/v1", "RegistrarFault")).getResult();
// marshal RegistrarFault{ code = FEES_UNPAID, message = … } into `result`
```

The `FaultCodeType` enumeration in the XSD already lists the valid codes, and the JAXB class for
`RegistrarFault` is generated into your build from the same XSD — nothing new to define.

## How to check it

```bash
curl -s -X POST http://localhost:8083/ws -H 'Content-Type: text/xml; charset=utf-8' \
  --data-binary @fees-unpaid.xml
```

with a `CheckEligibilityRequest` for `S002`. The response must contain
`<detail><RegistrarFault><code>FEES_UNPAID</code>…`. S001 must keep returning
`<eligible>true</eligible>`, and `S003` must come back with `STUDENT_NOT_ENROLLED` rather than
the same generic server fault.
