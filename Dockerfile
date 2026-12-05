# ---- build stage: compile, run all tests, package the jar ----
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src src
COPY tests tests
# Maven Central sometimes answers "429 Too Many Requests" to busy shared machines (CI runners).
# Maven retries each download 5 times, and the whole build is retried up to 3 times with a pause,
# so a temporary rate limit cannot fail the build. A real test failure still fails all 3 attempts.
RUN for attempt in 1 2 3; do \
      mvn -B -Daether.connector.http.retryHandler.count=5 package && exit 0; \
      echo "Maven build attempt $attempt failed; retrying in $((attempt * 20)) s"; \
      sleep $((attempt * 20)); \
    done; \
    exit 1

# ---- run stage: only a JRE and the jar (no compiler, no Maven, no source) ----
FROM eclipse-temurin:21.0.5_11-jre-jammy
WORKDIR /app
RUN useradd --system --uid 10001 callguard && mkdir -p /app/out /app/data && chown -R callguard /app
COPY --from=build /app/target/callguard.jar /app/callguard.jar
USER callguard
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/callguard.jar"]
CMD ["all"]
