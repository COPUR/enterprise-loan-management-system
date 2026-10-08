# Open finance oracle image: the second monolith process (route service monolith-of), passed to the parity run
# as --monolith-of-url. Build the distribution first, then the image with this directory as context:
#   ./gradlew :regression-parity:open-finance-oracle:installDist
#   docker build -t fintechbankx/open-finance-oracle:<sha> regression-parity/open-finance-oracle
# Runtime env: ORACLE_PORT (default 8080), OIDC_ISSUER_URI, optional OIDC_JWK_SET_URI.
FROM eclipse-temurin:23-jre

RUN groupadd --system oracle && useradd --system --gid oracle --home-dir /opt/open-finance-oracle oracle
COPY --chown=oracle:oracle build/install/open-finance-oracle /opt/open-finance-oracle

USER oracle
ENV ORACLE_PORT=8080
EXPOSE 8080
ENTRYPOINT ["/opt/open-finance-oracle/bin/open-finance-oracle"]
