# exam-service image.
#
# BUILD CONTEXT IS THE REPOSITORY ROOT, not this folder:
#     docker build -f exam-service/Dockerfile -t examflow/exam-service .
#
# That is not a style choice. The protobuf plugin in exam-service/pom.xml reads
# ../contracts/proto, so contracts/ has to be inside the context or protoc gets no
# input and the gRPC stubs are never generated. docker compose sets this with
# "context: ." plus "dockerfile: exam-service/Dockerfile".

# ---------------------------------------------------------------- build stage
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# Contracts first: they change less often than source, so this layer caches well.
COPY contracts/ contracts/
COPY exam-service/pom.xml exam-service/pom.xml
COPY exam-service/src exam-service/src

# Tests need a database (Testcontainers), which is not available during an image
# build. CI and `mvn verify` on a developer machine are the test gates [section 13].
# A BuildKit cache mount for the Maven repository. Without it every image build
# re-downloads the whole dependency tree, because a failed RUN layer caches nothing -
# so on a flaky connection the build can fail indefinitely, each attempt starting from
# zero. The cache is shared by all five images (same id), so the second build onwards is
# both fast and resilient. Needs BuildKit, which Docker Desktop uses by default.
RUN --mount=type=cache,id=examflow-m2,target=/root/.m2 mvn -f exam-service/pom.xml -B -DskipTests clean package

# ----------------------------------------------------------------- run stage
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

# Never run the service as root.
RUN addgroup -S examflow && adduser -S examflow -G examflow
COPY --from=build /build/exam-service/target/*.jar app.jar
USER examflow

EXPOSE 8081

# Uses the readiness probe enabled in application.yml.
HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=5 \
    CMD wget -q -O - http://localhost:8081/api/v1/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
