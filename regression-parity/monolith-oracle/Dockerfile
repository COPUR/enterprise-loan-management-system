# Monolith oracle image: the comparison target the ephemeral-env workflow passes as monolith-image.
# Build the distribution first, then the image with this directory as context:
#   ./gradlew :regression-parity:monolith-oracle:installDist
#   docker build -t fintechbankx/monolith-oracle:<sha> regression-parity/monolith-oracle
# Runtime env: ORACLE_PORT (default 8080), OIDC_ISSUER_URI, optional OIDC_JWK_SET_URI; ORACLE_PARITY_ENDPOINTS=true
# opens the event recorder at /__oracle/events for a parity run (off by default: the path then does not exist).
FROM eclipse-temurin:23-jre

RUN groupadd --system oracle && useradd --system --gid oracle --home-dir /opt/monolith-oracle oracle
COPY --chown=oracle:oracle build/install/monolith-oracle /opt/monolith-oracle

USER oracle
ENV ORACLE_PORT=8080
EXPOSE 8080
ENTRYPOINT ["/opt/monolith-oracle/bin/monolith-oracle"]
