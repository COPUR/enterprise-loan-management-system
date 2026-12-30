ARG RUNTIME_IMAGE=eclipse-temurin:25-jre-jammy
FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89

WORKDIR /opt/open-finance
COPY --chown=10001:0 build/libs/openfinance-personal-financial-data-service-0.1.0.jar application.jar

USER 10001
EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+ExitOnOutOfMemoryError", "-jar", "application.jar"]
