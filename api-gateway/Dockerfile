# api-gateway image.
#
# BUILD CONTEXT IS THE REPOSITORY ROOT:
#     docker build -f api-gateway/Dockerfile -t examflow/api-gateway .
#
# The gateway does not read contracts/, so it would build from its own folder too.
# It uses the root context anyway so that every service in docker-compose.yml shares
# one "context: ." and the compose file stays uniform.

FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY api-gateway/pom.xml api-gateway/pom.xml
COPY api-gateway/src api-gateway/src
# A BuildKit cache mount for the Maven repository. Without it every image build
# re-downloads the whole dependency tree, because a failed RUN layer caches nothing -
# so on a flaky connection the build can fail indefinitely, each attempt starting from
# zero. The cache is shared by all five images (same id), so the second build onwards is
# both fast and resilient. Needs BuildKit, which Docker Desktop uses by default.
RUN --mount=type=cache,id=examflow-m2,target=/root/.m2 mvn -f api-gateway/pom.xml -B -DskipTests clean package

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
RUN addgroup -S examflow && adduser -S examflow -G examflow
COPY --from=build /build/api-gateway/target/*.jar app.jar
USER examflow

EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=5 \
    CMD wget -q -O - http://localhost:8080/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
