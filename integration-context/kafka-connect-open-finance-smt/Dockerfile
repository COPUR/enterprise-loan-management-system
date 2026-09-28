FROM quay.io/debezium/connect:3.6.0.Final

USER root

RUN mkdir -p /kafka/connect/openfinance && chgrp -R 0 /kafka/connect/openfinance

COPY --chown=1001:0 build/libs/kafka-connect-open-finance-smt-*.jar /kafka/connect/openfinance/

RUN chmod -R g=u /kafka/connect/openfinance

# 1001 is the base image's kafka user. The kubelet can verify runAsNonRoot only for a numeric
# user; OpenShift restricted-v2 may substitute an arbitrary uid in group 0, which the group-0,
# g=u permissions above keep able to read the plugin.
USER 1001
