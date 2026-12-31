#!/usr/bin/env bash
# Compiles every module in settings.gradle across sequential bounded single-use Gradle
# invocations so no single Gradle JVM accumulates Metaspace/caches across all 35 subprojects.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "${ROOT_DIR}"

GRADLE_JVM_ARGS="-Xmx512m -Xms128m -XX:MaxMetaspaceSize=192m -Dfile.encoding=UTF-8 -XX:+UseSerialGC"

run_batch() {
  echo "=== CodeQL manual batch: $* ==="
  ./gradlew --no-daemon --max-workers=1 --no-build-cache \
    -Dorg.gradle.configuration-cache=false \
    -Dorg.gradle.jvmargs="${GRADLE_JVM_ARGS}" \
    -I scripts/ci/codeql-gradle-init.gradle \
    "$@"
}

run_batch \
  :shared-kernel:compileJava \
  :shared-infrastructure:compileJava \
  :common:common-domain:compileJava \
  :common:common-infrastructure:compileJava \
  :common:common-test:compileJava \
  :masrufi-framework:compileJava \
  :test-plugin-compatibility:compileJava

run_batch \
  :customer-context:customer-domain:compileJava \
  :customer-context:customer-application:compileJava \
  :customer-context:customer-infrastructure:compileJava \
  :compliance-context:compliance-domain:compileJava \
  :compliance-context:compliance-application:compileJava \
  :compliance-context:compliance-infrastructure:compileJava

run_batch \
  :loan-context:loan-domain:compileJava \
  :loan-context:loan-application:compileJava \
  :loan-context:loan-infrastructure:compileJava \
  :payment-context:payment-domain:compileJava \
  :payment-context:payment-application:compileJava \
  :payment-context:payment-infrastructure:compileJava

run_batch \
  :risk-context:risk-domain:compileJava \
  :risk-context:risk-application:compileJava \
  :risk-context:risk-infrastructure:compileJava \
  :integration-context:kafka-connect-open-finance-smt:compileJava

run_batch \
  :open-finance-context:open-finance-domain:compileJava \
  :open-finance-context:open-finance-application:compileJava

run_batch \
  :open-finance-context:open-finance-infrastructure:compileJava

run_batch \
  :amanahfi-platform:shared-kernel:compileJava \
  :amanahfi-platform:onboarding-context:compileJava \
  :amanahfi-platform:accounts-context:compileJava \
  :amanahfi-platform:payments-context:compileJava \
  :amanahfi-platform:murabaha-context:compileJava

run_batch \
  :amanahfi-platform:compliance-context:compileJava \
  :amanahfi-platform:event-streaming:compileJava \
  :amanahfi-platform:cbdc-journeys:compileJava \
  :amanahfi-platform:api-gateway:compileJava
