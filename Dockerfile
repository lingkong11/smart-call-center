# syntax=docker/dockerfile:1
FROM eclipse-temurin:17-jre-noble
WORKDIR /app
COPY target/smart-call-center-0.1.0-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
