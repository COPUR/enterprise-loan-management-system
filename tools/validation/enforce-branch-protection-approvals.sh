#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
INVENTORY="${1:-$ROOT_DIR/docs/enterprisearchitecture/implementation-development/transformation/config/fintechbankx-steady-state-repos.csv}"
BRANCHES="${2:-main,dev,staging}"

if ! command -v gh >/dev/null 2>&1; then
  echo "ERROR: gh CLI is required." >&2
  exit 1
fi

if ! command -v jq >/dev/null 2>&1; then
  echo "ERROR: jq is required." >&2
  exit 1
fi

if [[ ! -f "$INVENTORY" ]]; then
  echo "ERROR: inventory not found: $INVENTORY" >&2
  exit 1
fi

IFS=',' read -r -a BRANCH_ARRAY <<< "$BRANCHES"

echo "Applying branch protection approval policy from inventory: $INVENTORY"

total=0
updated=0
skipped=0

while IFS=',' read -r owner repo strict_mtls_expected; do
  if [[ "$owner" == "owner" ]]; then
    continue
  fi
  if [[ -z "$owner" || -z "$repo" ]]; then
    continue
  fi

  for branch in "${BRANCH_ARRAY[@]}"; do
    branch="$(echo "$branch" | xargs)"
    if [[ -z "$branch" ]]; then
      continue
    fi
    total=$((total + 1))

    required_approvals=1
    if [[ "$branch" == "main" ]]; then
      required_approvals=2
    fi

    endpoint="repos/${owner}/${repo}/branches/${branch}/protection/required_pull_request_reviews"
    if ! current="$(gh api "$endpoint" 2>/dev/null)"; then
      echo "SKIP ${owner}/${repo}:${branch} (required_pull_request_reviews not available)"
      skipped=$((skipped + 1))
      continue
    fi

    dismiss_stale_reviews="$(jq -r '.dismiss_stale_reviews // false' <<< "$current")"
    require_code_owner_reviews="$(jq -r '.require_code_owner_reviews // false' <<< "$current")"
    require_last_push_approval="$(jq -r '.require_last_push_approval // false' <<< "$current")"
    current_count="$(jq -r '.required_approving_review_count // 0' <<< "$current")"

    if [[ "$current_count" == "$required_approvals" ]]; then
      echo "OK   ${owner}/${repo}:${branch} approvals=${current_count}"
      continue
    fi

    payload="$(
      jq -n \
        --argjson dismiss "$dismiss_stale_reviews" \
        --argjson codeowner "$require_code_owner_reviews" \
        --argjson lastpush "$require_last_push_approval" \
        --argjson count "$required_approvals" \
        '{
          dismiss_stale_reviews: $dismiss,
          require_code_owner_reviews: $codeowner,
          require_last_push_approval: $lastpush,
          required_approving_review_count: $count
        }'
    )"

    echo "$payload" | gh api -X PATCH "$endpoint" --input - >/dev/null
    echo "FIX  ${owner}/${repo}:${branch} approvals=${current_count} -> ${required_approvals}"
    updated=$((updated + 1))
  done
done < "$INVENTORY"

echo "Branch protection approval remediation completed."
echo "Rows processed: $total"
echo "Updated: $updated"
echo "Skipped: $skipped"
