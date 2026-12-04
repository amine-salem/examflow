# ExamFlow — rules for Claude
Online exam system: api-gateway, exam-service (REST, PostgreSQL), session-service (gRPC, MongoDB),
registrar-service (SOAP, PostgreSQL), exam-simulator. Full plan: docs/ExamFlow_Team_Work_Plan_v1.1.pdf
## Stack (do not change)
Java 17 · Spring Boot 3.3.13 · Maven, one project per service · Spring Cloud 2023.0.6 (gateway)
grpc-spring-boot-starter 3.1.0.RELEASE (net.devh) · springdoc 2.6.0 · Resilience4j 2.2.0
## Rules
- Only edit the folders owned by the person running you (plan, sections 7-10).
- Never edit contracts/ without asking: they are shared by the whole team.
- Code is generated from contracts/ at build time; never commit generated code.
- Use Instant (UTC) and an injected java.time.Clock, never Instant.now() directly.
- Before writing code, explain the design: which components talk, how, and why.
## Commands
- Build and test one service: mvn -f <service>/pom.xml verify
- Run everything: docker compose up --build
