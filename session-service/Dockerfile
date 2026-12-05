# Étape 1 : Build (on utilise une image avec Maven inclus)
FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /app
# On copie TOUT le projet (depuis la racine) pour avoir accès à /contracts et /session-service
COPY . .
# On compile uniquement le module session-service
RUN mvn -f session-service/pom.xml clean package -DskipTests

# Étape 2 : Run
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /app/session-service/target/*.jar app.jar
EXPOSE 8082 9090
ENTRYPOINT ["java","-jar","app.jar"]