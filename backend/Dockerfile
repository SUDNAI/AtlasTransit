# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /build
COPY pom.xml ./
COPY src ./src
RUN --mount=type=cache,id=atlas_maven,target=/root/.m2 mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S atlas && adduser -S -G atlas atlas \
    && mkdir -p /app/exports /app/data && chown -R atlas:atlas /app
COPY --from=build --chown=atlas:atlas /build/target/ais-platform-api-0.0.1-SNAPSHOT.jar /app/app.jar
USER atlas
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
