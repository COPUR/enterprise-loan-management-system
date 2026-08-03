#!/usr/bin/env sh
set -eu

BOOTSTRAP_SERVER="${BOOTSTRAP_SERVER:-kafka:9092}"
PARTITIONS="${OPF_TOPIC_PARTITIONS:-12}"
REPLICATION_FACTOR="${OPF_TOPIC_REPLICATION_FACTOR:-1}"

if command -v kafka-topics >/dev/null 2>&1; then
  KAFKA_TOPICS_BIN="$(command -v kafka-topics)"
elif [ -x /opt/kafka/bin/kafka-topics.sh ]; then
  KAFKA_TOPICS_BIN=/opt/kafka/bin/kafka-topics.sh
else
  echo "kafka-topics executable was not found" >&2
  exit 1
fi

create_topic() {
  topic="$1"
  retention_ms="$2"
  cleanup_policy="$3"

  "$KAFKA_TOPICS_BIN" \
    --bootstrap-server "$BOOTSTRAP_SERVER" \
    --create \
    --if-not-exists \
    --topic "$topic" \
    --partitions "$PARTITIONS" \
    --replication-factor "$REPLICATION_FACTOR" \
    --config "cleanup.policy=$cleanup_policy" \
    --config "retention.ms=$retention_ms" \
    --config "min.insync.replicas=1"
}

create_topic "openfinance.provider.payment.v1" "604800000" "delete"
create_topic "openfinance.provider.consent.v1" "604800000" "delete"
create_topic "openfinance.provider.account-data.v1" "-1" "compact"
create_topic "openfinance.command.payment-execution.v1" "604800000" "delete"
create_topic "openfinance.command.payment-execution.v1.retry.1m" "86400000" "delete"
create_topic "openfinance.command.payment-execution.v1.retry.15m" "172800000" "delete"
create_topic "openfinance.command.payment-execution.v1.retry.2h" "604800000" "delete"
create_topic "openfinance.command.payment-execution.v1.dlt" "1209600000" "delete"
