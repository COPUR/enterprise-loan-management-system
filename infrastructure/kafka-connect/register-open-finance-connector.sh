#!/usr/bin/env sh
set -eu

CONNECT_URL="${CONNECT_URL:-http://localhost:18083}"
CONNECTOR_NAME="${CONNECTOR_NAME:-open-finance-outbox}"
CONFIG_FILE="${1:-infrastructure/kafka-connect/connectors/open-finance-outbox-postgres.json}"
MAX_ATTEMPTS="${MAX_ATTEMPTS:-30}"

attempt=1
until curl --fail --silent --show-error "$CONNECT_URL/connectors" >/dev/null 2>&1; do
  if [ "$attempt" -ge "$MAX_ATTEMPTS" ]; then
    echo "Kafka Connect did not become ready at $CONNECT_URL after $MAX_ATTEMPTS attempts" >&2
    exit 1
  fi

  echo "Waiting for Kafka Connect at $CONNECT_URL ($attempt/$MAX_ATTEMPTS)"
  attempt=$((attempt + 1))
  sleep 2
done

curl --fail --silent --show-error \
  --request PUT \
  --header "Content-Type: application/json" \
  --data-binary "@$CONFIG_FILE" \
  "$CONNECT_URL/connectors/$CONNECTOR_NAME/config"

echo

curl --fail --silent --show-error \
  "$CONNECT_URL/connectors/$CONNECTOR_NAME/status"

echo
