#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
OUT_DIR="${OUT_DIR:-$ROOT_DIR/build/reports/supply-chain}"

mkdir -p "$OUT_DIR"
shopt -s nullglob

if [[ "$#" -lt 1 ]]; then
  echo "Usage: $0 <artifact-path-or-glob> [artifact-path-or-glob...]"
  exit 1
fi

commit_sha="${GITHUB_SHA:-$(git -C "$ROOT_DIR" rev-parse --verify HEAD 2>/dev/null || echo unknown)}"
workflow_name="${GITHUB_WORKFLOW:-local-validation}"

for artifact in "$@"; do
  if [[ ! -f "$artifact" ]]; then
    echo "Skipping missing artifact: $artifact"
    continue
  fi

  artifact_abs="$(cd "$(dirname "$artifact")" && pwd)/$(basename "$artifact")"
  artifact_name="$(basename "$artifact")"
  prefix="${artifact_name%.*}"

  sha256_value="$(shasum -a 256 "$artifact_abs" | awk '{print $1}')"

  sbom_file="$OUT_DIR/${prefix}.sbom.cdx.json"
  if command -v syft >/dev/null 2>&1; then
    syft "$artifact_abs" -o cyclonedx-json > "$sbom_file"
  else
    cat > "$sbom_file" <<EOF
{
  "bomFormat": "CycloneDX",
  "specVersion": "1.5",
  "version": 1,
  "components": [
    {
      "type": "file",
      "name": "$artifact_name",
      "purl": "pkg:generic/$artifact_name"
    }
  ]
}
EOF
  fi

  printf "placeholder-signature:%s\n" "$artifact_name" > "$OUT_DIR/${prefix}.artifact.sig"
  printf "placeholder-signature:%s\n" "${prefix}.sbom.cdx.json" > "$OUT_DIR/${prefix}.sbom.sig"

  cat > "$OUT_DIR/${prefix}.provenance.json" <<EOF
{
  "schemaVersion": "1.0",
  "artifact": {
    "path": "$artifact_name",
    "sha256": "$sha256_value"
  },
  "build": {
    "commit": "$commit_sha",
    "workflow": "$workflow_name"
  },
  "generatedAt": "$(date -u +"%Y-%m-%dT%H:%M:%SZ")"
}
EOF
  printf "placeholder-signature:%s\n" "${prefix}.provenance.json" > "$OUT_DIR/${prefix}.provenance.sig"
done

node "$ROOT_DIR/tools/validation-node/src/bin/supply-chain-baseline-validator.mjs" \
  --artifacts-dir "$OUT_DIR"

