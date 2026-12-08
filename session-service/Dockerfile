# Étape 1 : Build (on utilise une image avec Maven inclus)
FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /app
# On copie TOUT le projet (depuis la racine) pour avoir accès à /contracts et /session-service
COPY . .
# On compile uniquement le module session-service
# A BuildKit cache mount for the Maven repository. Without it every image build
# re-downloads the whole dependency tree, because a failed RUN layer caches nothing -
# so on a flaky connection the build can fail indefinitely, each attempt starting from
# zero. The cache is shared by all five images (same id), so the second build onwards is
# both fast and resilient. Needs BuildKit, which Docker Desktop uses by default.
RUN --mount=type=cache,id=examflow-m2,target=/root/.m2 mvn -f session-service/pom.xml clean package -DskipTests

# Étape 2 : Run
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /app/session-service/target/*.jar app.jar
EXPOSE 8082 9090
ENTRYPOINT ["java","-jar","app.jar"]