FROM eclipse-temurin:25-jre

WORKDIR /opt/open-finance

COPY --chown=10001:0 build/libs/open-finance-provider.jar application.jar

RUN chgrp -R 0 /opt/open-finance && chmod -R g=u /opt/open-finance

USER 10001

EXPOSE 8080

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError -Djava.io.tmpdir=/tmp"

ENTRYPOINT ["java", "-jar", "/opt/open-finance/application.jar"]
