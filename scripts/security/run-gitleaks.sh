#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
REPORT_PATH="${1:-$ROOT_DIR/build/reports/security/gitleaks-report.json}"

mkdir -p "$(dirname "$REPORT_PATH")"

platform="$(uname -s | tr '[:upper:]' '[:lower:]')"
arch="$(uname -m)"

case "$platform-$arch" in
  darwin-arm64) artifact="gitleaks_8.24.3_darwin_arm64.tar.gz" ;;
  darwin-x86_64) artifact="gitleaks_8.24.3_darwin_x64.tar.gz" ;;
  linux-x86_64) artifact="gitleaks_8.24.3_linux_x64.tar.gz" ;;
  linux-aarch64|linux-arm64) artifact="gitleaks_8.24.3_linux_arm64.tar.gz" ;;
  *)
    echo "Unsupported platform/arch for gitleaks auto-download: $platform-$arch" >&2
    exit 1
    ;;
esac

tmp_dir="$(mktemp -d)"
cleanup() { rm -rf "$tmp_dir"; }
trap cleanup EXIT

curl -sSfL "https://github.com/gitleaks/gitleaks/releases/download/v8.24.3/${artifact}" \
  | tar -xz -C "$tmp_dir"

"$tmp_dir/gitleaks" detect \
  --source "$ROOT_DIR" \
  --no-banner \
  --redact \
  --no-git \
  --config "$ROOT_DIR/.gitleaks.toml" \
  --report-format json \
  --report-path "$REPORT_PATH"

echo "Gitleaks report generated at: $REPORT_PATH"
