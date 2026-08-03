FROM quay.io/debezium/connect:3.6.0.Final

USER root

RUN mkdir -p /kafka/connect/openfinance && chgrp -R 0 /kafka/connect/openfinance

COPY --chown=kafka:0 build/libs/kafka-connect-open-finance-smt-*.jar /kafka/connect/openfinance/

RUN chmod -R g=u /kafka/connect/openfinance

USER kafka
