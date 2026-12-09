#!/usr/bin/env bash
# Start / stop the local Keycloak IAM stack through the single config loader (ADR-019).
#   CBDC_IAM_ENV_FILE=iam/keycloak/.env.iam bash iam/keycloak/iam-up.sh up|down|purge|status
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=iam-config.sh
. "$here/iam-config.sh"
compose=(docker compose -p cbdc-iam -f "$here/docker-compose.iam.yml" --profile iam)
case "${1:-up}" in
  up)     "${compose[@]}" up -d --wait keycloak ;;
  down)   "${compose[@]}" down ;;
  purge)  "${compose[@]}" down -v ;;
  status) "${compose[@]}" ps ;;
  *) echo "usage: iam-up.sh up|down|purge|status" >&2; exit 64 ;;
esac
