# The HRMS server. Built by docker-compose.yml in the folder above.
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src
# Tests start their own PostgreSQL, which refuses to run as root, so run them with "mvn test" before building the image.
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre-alpine
# Fonts for Java's image handling (photos and scanned pages turned into PDF).
RUN apk add --no-cache fontconfig ttf-dejavu
WORKDIR /app
COPY --from=build /build/target/hrms-backend.jar app.jar
USER 10001:10001
EXPOSE 8088
# CMD, not ENTRYPOINT: the base image's own entry point adds the certificates in /certificates (such as the SSO's
# self-signed one) to the ones Java trusts, when USE_SYSTEM_CA_CERTS is set.
CMD ["java", "-XX:MaxRAMPercentage=60", "-jar", "app.jar"]
