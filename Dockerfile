# syntax=docker/dockerfile:1
FROM eclipse-temurin:17-jre-noble
ARG JVM_XMX=2g
ENV JAVA_TOOL_OPTIONS="-Xms512m -Xmx${JVM_XMX} -XX:+UseG1GC -XX:MaxMetaspaceSize=512m"
WORKDIR /app
COPY target/smart-call-center-0.1.0-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
