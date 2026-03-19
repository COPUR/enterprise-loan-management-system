#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

violations=0

report_violation() {
  local title="$1"
  local output="$2"
  if [[ -n "$output" ]]; then
    echo "❌ ${title}"
    echo "$output"
    echo
    violations=$((violations + 1))
  fi
}

# SWE context guardrail:
# Engineering documentation, source code, scripts, and config should be in English.
# Product localization bundles are explicitly excluded from this check.
turkish_character_hits="$(
  git grep -nI -E '[ÇĞİÖŞÜçğıöşü]' -- \
    ':!archive/**' \
    ':!**/node_modules/**' \
    ':!src/main/resources/messages_*.properties' \
    ':!tools/validation/validate-english-swe-context.sh' || true
)"
report_violation "Non-English (Turkish-character) text found in SWE context" "$turkish_character_hits"

turkish_keyword_hits="$(
  git grep -nI -E '\\b(Sorumluluk|Dokumantasyon|Dokümantasyon|Kapsam|Katki|Katkı|Guvenlik|Güvenlik|Uyumluluk|Akisi|Akışı|Yol Haritasi|Yol Haritası|Lutfen|Lütfen|Hayir|Hayır)\\b' -- \
    ':!archive/**' \
    ':!**/node_modules/**' \
    ':!src/main/resources/messages_*.properties' \
    ':!tools/validation/validate-english-swe-context.sh' || true
)"
report_violation "Turkish keywords found in SWE context" "$turkish_keyword_hits"

if [[ $violations -gt 0 ]]; then
  echo "English SWE context validation failed with ${violations} category violation(s)."
  exit 1
fi

echo "✅ English SWE context validation passed."
