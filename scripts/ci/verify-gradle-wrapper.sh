#!/usr/bin/env bash
# Verify every gradle-wrapper.jar in the repository against a pinned sha256 list, with no network
# calls. gradle/actions/wrapper-validation@v3 fetches the published checksum list from
# services.gradle.org even when allow-checksums is set, and that request times out on the fbx-ci
# runner. A jar that is not in the list, or no jar at all, fails the job.
#
# Usage: scripts/ci/verify-gradle-wrapper.sh
# Update the list below together with the wrapper (the sha256 is the one Gradle publishes for the
# matching version at https://services.gradle.org/distributions/gradle-<version>-wrapper.jar.sha256).
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"

# sha256  path
PINNED='55243ef57851f12b070ad14f7f5bb8302daceeebc5bce5ece5fa6edb23e1145c  gradle/wrapper/gradle-wrapper.jar
7d3a4ac4de1c32b59bc6a4eb8ecb8e612ccd0cf1ae1e99f66902da64df296172  amanahfi-platform/gradle/wrapper/gradle-wrapper.jar'

found=0
fail=0
while IFS= read -r jar; do
  found=$((found + 1))
  sum=$(sha256sum "$jar" | cut -d' ' -f1)
  want=$(printf '%s\n' "$PINNED" | awk -v p="$jar" '$2 == p { print $1 }')
  if [ -z "$want" ]; then
    echo "::error file=$jar::wrapper jar is not in the pinned list (sha256 $sum)"
    fail=1
  elif [ "$sum" != "$want" ]; then
    echo "::error file=$jar::wrapper jar sha256 $sum does not match the pinned $want"
    fail=1
  else
    echo "ok  $jar  $sum"
  fi
done < <(git ls-files '*gradle-wrapper.jar')

if [ "$found" -lt 1 ]; then
  echo "::error::no gradle-wrapper.jar found"
  exit 1
fi
exit "$fail"
