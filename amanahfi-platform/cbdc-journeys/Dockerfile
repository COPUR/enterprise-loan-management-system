# AmanahFi CBDC Journeys (CB-J1..J4) — 12-Factor Runtime Image
# Expects host-built bootJar (`./gradlew --no-daemon :amanahfi-platform:cbdc-journeys:bootJar`)
# to avoid running Gradle inside Docker under the 8 GB VM cap.

FROM eclipse-temurin:26.0.2.1_1-jre-alpine-3.24@sha256:158186ab168dc35e5a8e799f6195eef61d57a86a73348fc3a1188317fc40f01c

ARG JAR_FILE=build/libs/cbdc-journeys-1.0.0-SNAPSHOT.jar

RUN addgroup -g 10001 -S appgroup \
    && adduser -u 10001 -S -G appgroup -H -D appuser

WORKDIR /app

# Copy the Spring Boot executable fat jar explicitly (excludes *-plain.jar).
COPY --chown=10001:10001 ${JAR_FILE} /app/app.jar

USER 10001:10001

ENV PORT=8080
ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/urandom"

EXPOSE 8080

HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=6 \
    CMD wget -qO- "http://127.0.0.1:${PORT:-8080}/actuator/health" | grep -q '"UP"' || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
