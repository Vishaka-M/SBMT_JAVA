FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
COPY src ./src
RUN mvn --batch-mode clean package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/transport-1.0.0.jar /app/transport.jar
USER 10001:10001
EXPOSE 10000
ENV SPRING_PROFILES_ACTIVE=prod
ENTRYPOINT ["java", "-jar", "/app/transport.jar"]
