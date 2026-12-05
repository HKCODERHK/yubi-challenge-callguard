# ---- build stage: compile, run all tests, package the jar ----
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q org.apache.maven.plugins:maven-dependency-plugin:3.6.1:go-offline
COPY src src
COPY tests tests
RUN mvn -B package

# ---- run stage: only a JRE and the jar (no compiler, no Maven, no source) ----
FROM eclipse-temurin:21.0.5_11-jre-jammy
WORKDIR /app
RUN useradd --system --uid 10001 callguard && mkdir -p /app/out /app/data && chown -R callguard /app
COPY --from=build /app/target/callguard.jar /app/callguard.jar
USER callguard
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/callguard.jar"]
CMD ["all"]
