#!/usr/bin/env sh
# Provisions the Open Finance topic catalogue (HLD 12.2) and converges the configuration of
# topics that already exist. Replication follows HLD 12.2 and 19.1: RF 1 with
# min.insync.replicas 1 for local development, or RF >= 3 with min.insync.replicas >= 2.
set -eu

BOOTSTRAP_SERVER="${BOOTSTRAP_SERVER:-kafka:9092}"
# Only an unset value takes the default; an empty one fails validation, so a blank production
# setting can never silently mean a single replica.
PARTITIONS="${OPF_TOPIC_PARTITIONS-12}"
REPLICATION_FACTOR="${OPF_TOPIC_REPLICATION_FACTOR-1}"

fail() {
  echo "$*" >&2
  exit 1
}

is_positive_integer() {
  case "$1" in
    '' | *[!0-9]* | 0*) return 1 ;;
  esac
}

is_positive_integer "$PARTITIONS" \
  || fail "OPF_TOPIC_PARTITIONS must be a positive integer, was '$PARTITIONS'"
is_positive_integer "$REPLICATION_FACTOR" \
  || fail "OPF_TOPIC_REPLICATION_FACTOR must be a positive integer, was '$REPLICATION_FACTOR'"

if [ "$REPLICATION_FACTOR" -eq 1 ]; then
  DEFAULT_MIN_INSYNC_REPLICAS=1
elif [ "$REPLICATION_FACTOR" -ge 3 ]; then
  DEFAULT_MIN_INSYNC_REPLICAS=2
else
  fail "Unsupported replication factor $REPLICATION_FACTOR: use 1 (local) or >= 3 (production)"
fi

MIN_INSYNC_REPLICAS="${OPF_TOPIC_MIN_INSYNC_REPLICAS:-$DEFAULT_MIN_INSYNC_REPLICAS}"
is_positive_integer "$MIN_INSYNC_REPLICAS" \
  || fail "OPF_TOPIC_MIN_INSYNC_REPLICAS must be a positive integer, was '$MIN_INSYNC_REPLICAS'"
if [ "$MIN_INSYNC_REPLICAS" -gt "$REPLICATION_FACTOR" ]; then
  fail "min.insync.replicas $MIN_INSYNC_REPLICAS exceeds the replication factor $REPLICATION_FACTOR"
fi
if [ "$REPLICATION_FACTOR" -ge 3 ] && [ "$MIN_INSYNC_REPLICAS" -lt 2 ]; then
  fail "min.insync.replicas must be at least 2 when the replication factor is $REPLICATION_FACTOR"
fi

# cp-kafka puts the tools on PATH; apache/kafka ships them as /opt/kafka/bin/<name>.sh.
resolve_tool() {
  if command -v "$1" >/dev/null 2>&1; then
    command -v "$1"
  elif [ -x "/opt/kafka/bin/$1.sh" ]; then
    echo "/opt/kafka/bin/$1.sh"
  fi
}

KAFKA_TOPICS_BIN="$(resolve_tool kafka-topics)"
[ -n "$KAFKA_TOPICS_BIN" ] || fail "kafka-topics executable was not found"
KAFKA_CONFIGS_BIN="$(resolve_tool kafka-configs)"
[ -n "$KAFKA_CONFIGS_BIN" ] || fail "kafka-configs executable was not found"

# Creates the topic when it is missing, then applies the catalogue configuration so a topic that
# already exists with other settings converges. Partition counts only ever grow (HLD 12.3), so an
# existing topic keeps its count.
ensure_topic() {
  topic="$1"
  partitions="$2"
  retention_ms="$3"
  cleanup_policy="$4"

  "$KAFKA_TOPICS_BIN" \
    --bootstrap-server "$BOOTSTRAP_SERVER" \
    --create \
    --if-not-exists \
    --topic "$topic" \
    --partitions "$partitions" \
    --replication-factor "$REPLICATION_FACTOR" \
    --config "cleanup.policy=$cleanup_policy" \
    --config "retention.ms=$retention_ms" \
    --config "min.insync.replicas=$MIN_INSYNC_REPLICAS"

  "$KAFKA_CONFIGS_BIN" \
    --bootstrap-server "$BOOTSTRAP_SERVER" \
    --entity-type topics \
    --entity-name "$topic" \
    --alter \
    --add-config "cleanup.policy=$cleanup_policy,retention.ms=$retention_ms,min.insync.replicas=$MIN_INSYNC_REPLICAS"
}

ensure_topic "openfinance.provider.payment.v1" "$PARTITIONS" "604800000" "delete"
ensure_topic "openfinance.provider.consent.v1" "$PARTITIONS" "604800000" "delete"
ensure_topic "openfinance.provider.account-data.v1" "$PARTITIONS" "-1" "compact"
ensure_topic "openfinance.command.payment-execution.v1" "$PARTITIONS" "604800000" "delete"
ensure_topic "openfinance.command.payment-execution.v1.retry.1m" "$PARTITIONS" "86400000" "delete"
ensure_topic "openfinance.command.payment-execution.v1.retry.15m" "$PARTITIONS" "172800000" "delete"
ensure_topic "openfinance.command.payment-execution.v1.retry.2h" "$PARTITIONS" "604800000" "delete"
ensure_topic "openfinance.command.payment-execution.v1.dlt" "$PARTITIONS" "1209600000" "delete"
# Debezium heartbeat topics of the payment and consent connectors (topic.heartbeat.prefix).
ensure_topic "open-finance-connect-heartbeat.opf" "1" "86400000" "delete"
ensure_topic "open-finance-connect-heartbeat.opf-consent" "1" "86400000" "delete"
