# registrar-service image (owner: Talel). Also the team's Dockerfile template:
# for another service, replace "registrar-service" with its folder name and
# change the port in EXPOSE.
#
# BUILD CONTEXT IS THE REPOSITORY ROOT, not this folder:
#     docker build -f registrar-service/Dockerfile -t examflow/registrar-service .
#
# Why: registrar-service/pom.xml generates the SOAP classes from
# ../contracts/soap/registrar.xsd, so contracts/ must be inside the build context.
# docker compose sets this with "context: ." plus "dockerfile: registrar-service/Dockerfile".

# ---------------------------------------------------------------- build stage
# Not Alpine: protoc (used by the gRPC services) does not run there [section 6.9].
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# Contracts first: they change less often than source, so this layer caches well.
COPY contracts/ contracts/
COPY registrar-service/pom.xml registrar-service/pom.xml
COPY registrar-service/src registrar-service/src

# Tests are run by "mvn verify" on a developer machine, not during the image build.
# A BuildKit cache mount for the Maven repository. Without it every image build
# re-downloads the whole dependency tree, because a failed RUN layer caches nothing -
# so on a flaky connection the build can fail indefinitely, each attempt starting from
# zero. The cache is shared by all five images (same id), so the second build onwards is
# both fast and resilient. Needs BuildKit, which Docker Desktop uses by default.
RUN --mount=type=cache,id=examflow-m2,target=/root/.m2 mvn -f registrar-service/pom.xml -B -DskipTests clean package

# ----------------------------------------------------------------- run stage
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

# Never run the service as root.
RUN addgroup -S examflow && adduser -S examflow -G examflow
COPY --from=build /build/registrar-service/target/*.jar app.jar
USER examflow

EXPOSE 8083

# The health check lives in docker-compose.yml (wget on /actuator/health/readiness).
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
