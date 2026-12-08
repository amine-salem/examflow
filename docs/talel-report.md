# Registrar Service (SOAP), Resilience, and Docker — Technical Report

**Author:** Talel Brahmi  
**Project:** ExamFlow

## 1. Contract-First SOAP (`registrar-service`)

The `registrar-service` represents the university's legacy academic system (enrollment, tuition fee status, and official grade ledger). To enforce a strict, verifiable XML interface before any Java implementation, we authored `contracts/soap/registrar.xsd` (namespace `http://examflow.tn/registrar/v1`) first and merged it independently (`contract/registrar-xsd-v1`) prior to generating any SOAP classes.

Both `registrar-service` and `exam-service` generate JAXB classes at build time from `../contracts/soap/registrar.xsd` via `jaxb2-maven-plugin` so generated code is never committed and cannot drift from the contract.

- **Endpoint & WSDL (`WebServiceConfig`):** `MessageDispatcherServlet` is mapped on `/ws/*`, `DefaultWsdl11Definition` (`registrar`) publishes the generated WSDL at `/ws/registrar.wsdl`, and `PayloadValidatingInterceptor` validates both incoming requests and outgoing responses against `registrar.xsd` (for instance rejecting out-of-range grades outside `0..20`).
- **Operations (`RegistrarEndpoint`):**
  1. `CheckEligibility(studentId, courseCode)` → returns `eligible = true` and `checkedAt`, or raises `STUDENT_NOT_ENROLLED` / `FEES_UNPAID`.
  2. `PublishGrade(examId, studentId, courseCode, grade)` → returns `status = PUBLISHED`, `replayed`, `publishedAt`, or raises `EXAM_PERIOD_CLOSED` / `GRADE_ALREADY_PUBLISHED`.
  3. `GetGradeStatus(examId, studentId)` → returns `NOT_PUBLISHED` or `PUBLISHED` with `grade` and `publishedAt`.
- **Structured Faults (`RegistrarSoapFaultResolver`):** Instead of relying on human-readable `faultstring` text, `RegistrarSoapFaultResolver` extends `SoapFaultMappingExceptionResolver` and marshals `<RegistrarFault><code>...</code><message>...</message></RegistrarFault>` into the SOAP `<detail>`. Clients extract the `FaultCodeType` enumeration programmatically.

## 2. Idempotent Grade Publishing & Outbox Polling

Grade publishing must survive retries, duplicate triggers, and registrar outages without creating duplicate records or losing grades:

- **Database Idempotency:** `published_grade` enforces `UNIQUE (exam_id, student_id)`. Sending the exact same grade again (`compareTo == 0`, so `15.5` equals `15.50`) succeeds with `replayed = true`, while attempting to overwrite with a different grade raises `GRADE_ALREADY_PUBLISHED`.
- **Asynchronous Publication (`GradePublicationJob`):** In `exam-service`, `SubmissionFinalizer` transitions a newly computed grade to `PUBLISH_PENDING`. Every 5 seconds (`@Scheduled(fixedDelay = 5000)`), `GradePublicationJob` fetches due grades via `GradeRepository.findPublishable(now)` **outside any database transaction** so remote SOAP I/O never holds a PostgreSQL connection open:
  - Success or `replayed = true` → `markPublished()`.
  - Business faults (`EXAM_PERIOD_CLOSED`, `GRADE_ALREADY_PUBLISHED`) → `markRejected(code)`.
  - Transport failure or open circuit breaker → `scheduleRetry()` with exponential backoff (`5 s, 10 s, 20 s, 40 s, ...`, capped at `5 min`), protected by JPA `@Version` optimistic locking.

## 3. SOAP Client Resilience & Failure Demo 8

`RegistrarClient` wraps Spring-WS `WebServiceTemplate` (configured in `registrar-client.yml` with a 1 s connect timeout and 2 s read timeout) on a separate Spring bean so Resilience4j AOP proxies are always active:

- **Retry (`registrar`):** `maxAttempts = 2`, `waitDuration = 200 ms`, exponential backoff ×2.
- **Circuit Breaker (`registrar`):** count-based sliding window of 10 calls, minimum 4 calls, 50% failure rate threshold, 10 s open state.
- **Fault Isolation:** `RegistrarBusinessFaultException` (parsed from `<RegistrarFault><code>`) is listed in `ignoreExceptions` on both `@Retry` and `@CircuitBreaker` and rethrown untouched in fallbacks, ensuring business denials (`FEES_UNPAID`, `STUDENT_NOT_ENROLLED`, `EXAM_PERIOD_CLOSED`, `GRADE_ALREADY_PUBLISHED`) are never retried and never trip the circuit breaker.
- **24-Hour Eligibility Cache (`RegistrarEligibilityAdapter`):** Every live answer (positive or business denial) updates the `eligibility_snapshot` table in `exam-db`. When `registrar-service` is stopped (Failure Demo 8):
  - An answer younger than `ELIGIBILITY_CACHE_TTL` (`PT24H`) lets `StartExamUseCase` proceed with `Source.CACHE` (or returns 403 for a cached denial).
  - No snapshot or an expired snapshot returns HTTP `503 REGISTRAR_UNAVAILABLE` with `Retry-After: 5`.
  - Grades computed during the outage stay `PUBLISH_PENDING` and are automatically published once `registrar-service` restarts.

## 4. Docker & Compose Architecture

- **Multi-Stage Builds:** Every service uses a two-stage `Dockerfile` built from the repository root (`context: .`) so `contracts/` is available during the `maven:3.9-eclipse-temurin-17` build stage while the runtime runs as a non-root user on `eclipse-temurin:17-jre-alpine`.
- **Network & Health Isolation (`docker-compose.yml`):** All containers share the `examflow-net` bridge network. Databases (`exam-db`, `registrar-db`, `session-db`) keep their ports closed to the host and expose health checks (`pg_isready`, `mongosh`). Spring services start strictly in dependency order via `depends_on: condition: service_healthy` (`registrar-service` / `session-service` → `exam-service` → `api-gateway`, plus `exam-simulator` under the `demo` profile), with credentials injected exclusively from `.env` (never committed; `.env.example` provides placeholders).

## 5. Difficulties, Limits, and Improvements

The main difficulty was keeping Spring AOP boundaries clean: avoiding self-invocation so `@Retry`, `@CircuitBreaker`, and `@Transactional` proxies execute reliably, ensuring Resilience4j fallback methods rethrow ignored business faults instead of masking them as `503`, and never holding database connections open across synchronous SOAP calls. A current limit is that `GradePublicationJob` runs on a single instance with fixed-delay polling (`5 s`), which adds slight publication latency under load and relies on JPA `@Version` if scaled horizontally; a natural improvement would be ShedLock or a transactional outbox worker with `SKIP LOCKED`, alongside exporting the live `/ws/registrar.wsdl` snapshot and verifying `docker compose up --build` end-to-end once all peer services (`session-service` readiness probes and `exam-simulator`) are finalized.
