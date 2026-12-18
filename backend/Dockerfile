FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src
# Tests start their own PostgreSQL, which refuses to run as root, so run them with "mvn test" before building the image.
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 hrms
COPY --from=build /build/target/hrms-backend.jar /app/hrms-backend.jar
USER hrms
EXPOSE 8088
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/hrms-backend.jar"]
