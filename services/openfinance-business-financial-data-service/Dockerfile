ARG RUNTIME_IMAGE=eclipse-temurin:25-jre-jammy
FROM ${RUNTIME_IMAGE}

WORKDIR /opt/open-finance
COPY --chown=10001:0 build/libs/openfinance-business-financial-data-service-0.1.0.jar application.jar

USER 10001
EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+ExitOnOutOfMemoryError", "-jar", "application.jar"]
