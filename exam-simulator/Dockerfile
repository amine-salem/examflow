# exam-simulator image (owner: Raid).
#
# BUILD CONTEXT IS THE REPOSITORY ROOT, not this folder:
#     docker build -f exam-simulator/Dockerfile -t examflow/exam-simulator .
#
# The protobuf plugin reads ../contracts/proto, so contracts/ must be inside the
# build context. docker compose sets this with "context: ." plus
# "dockerfile: exam-simulator/Dockerfile".

# ---------------------------------------------------------------- build stage
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

COPY contracts/ contracts/
COPY exam-simulator/pom.xml exam-simulator/pom.xml
COPY exam-simulator/src exam-simulator/src

# A BuildKit cache mount for the Maven repository. Without it every image build
# re-downloads the whole dependency tree, because a failed RUN layer caches nothing -
# so on a flaky connection the build can fail indefinitely, each attempt starting from
# zero. The cache is shared by all five images (same id), so the second build onwards is
# both fast and resilient. Needs BuildKit, which Docker Desktop uses by default.
RUN --mount=type=cache,id=examflow-m2,target=/root/.m2 mvn -f exam-simulator/pom.xml -B -DskipTests clean package

# ----------------------------------------------------------------- run stage
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

RUN addgroup -S examflow && adduser -S examflow -G examflow
COPY --from=build /build/exam-simulator/target/*.jar app.jar
USER examflow

# No HTTP port: this is a CommandLineRunner process for `compose --profile demo run`.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
