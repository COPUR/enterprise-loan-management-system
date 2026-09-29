#!/usr/bin/env bash
# Open Finance standalone-service and eventing-evidence gate.
#
# Runs the SMT contract, connector-chain and Connect runtime suites, the
# provider's Testcontainers durability suites and every standalone service's
# tests, coverage gate and executable jar, then renders each deployable service.
# Test tasks run through the repository's Gradle wrapper with --rerun, and every
# evidence suite must leave a JUnit report written by this run: a report restored
# from the build cache or left over from an earlier build (UP-TO-DATE) is not
# evidence, because the Connect image and the Docker runtime are not task inputs.
#
# Requirements: docs/architecture/OPEN_FINANCE_DDD_EVENTING_PRINCIPLES.md § 10,
# docs/architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md § 23.1 and § 23.2,
# docs/operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md § 12 and § 13.
set -euo pipefail

REPOSITORY_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHART="$REPOSITORY_ROOT/services/helm/open-finance-service"
# The wrapper pins the Gradle version the build is verified with; a system
# Gradle of another version is not the build under test.
GRADLE="$REPOSITORY_ROOT/gradlew"
RENDER_DIR="$(mktemp -d)"
trap 'rm -rf "$RENDER_DIR"' EXIT
# JUnit report timestamps are UTC; a report older than this run was not executed by it.
GATE_STARTED_AT="$(date -u +%Y-%m-%dT%H:%M:%S)"
EVIDENCE_FAILURES=()

SERVICES=(
  openfinance-atm-directory-service
  openfinance-banking-metadata-service
  openfinance-business-financial-data-service
  openfinance-confirmation-of-payee-service
  openfinance-consent-authorization-service
  openfinance-open-products-service
  openfinance-personal-financial-data-service
)

DEPLOYABLE_SERVICES=(
  openfinance-banking-metadata-service
  openfinance-business-financial-data-service
  openfinance-consent-authorization-service
  openfinance-personal-financial-data-service
)

PACKAGEABLE_SERVICES=(
  openfinance-banking-metadata-service
  openfinance-business-financial-data-service
  openfinance-consent-authorization-service
  openfinance-personal-financial-data-service
)

for command in helm jq git ruby; do
  command -v "$command" >/dev/null || {
    echo "Required command is unavailable: $command" >&2
    exit 1
  }
done
test -x "$GRADLE" || {
  echo "The Gradle wrapper is missing or not executable: $GRADLE" >&2
  exit 1
}

# Testcontainers durability and atomicity suites are production evidence
# (DDD principles § 10, HLD § 23). They must run, never skip, in CI.
# ALLOW_MISSING_DURABILITY_EVIDENCE=true is accepted for local runs only.
if [[ "${CI:-false}" == "true" && "${ALLOW_MISSING_DURABILITY_EVIDENCE:-false}" == "true" ]]; then
  echo "ALLOW_MISSING_DURABILITY_EVIDENCE is for local runs only and is rejected when CI=true." >&2
  exit 1
fi
docker_available=true
if ! command -v docker >/dev/null 2>&1 || ! docker info >/dev/null 2>&1; then
  docker_available=false
  if [[ "${CI:-false}" == "true" ]]; then
    echo "Docker is required when CI=true: Testcontainers durability evidence must run, not skip." >&2
    exit 1
  fi
  if [[ "${ALLOW_MISSING_DURABILITY_EVIDENCE:-false}" != "true" ]]; then
    echo "Docker is unavailable. Start Docker, or set ALLOW_MISSING_DURABILITY_EVIDENCE=true for a local non-production run." >&2
    exit 1
  fi
  echo "WARNING (non-production run): Docker is unavailable, so Testcontainers durability suites may be skipped." \
    "This run is not production gate evidence." >&2
fi

# require_test_evidence <label> <JUnit XML directory> <report glob> <docker|local>
#   [required suite simple name...]
# Every report matching the glob must have been written by this run (its
# testsuite timestamp is not older than the gate start), and must record at
# least one test and no failure. A "docker" suite (Testcontainers or the Connect
# runtime) must also skip no test: a skipped durability test is a missing proof,
# not a pass (XD-17, UAE-C32). Only a local run without Docker that set
# ALLOW_MISSING_DURABILITY_EVIDENCE=true may miss docker evidence, with a warning.
# Each required suite name must have a report.
require_test_evidence() {
  local label="$1" results_dir="$2" report_glob="$3" kind="$4"
  shift 4
  local problems
  if problems="$(ruby - "$results_dir" "$report_glob" "$kind" "$GATE_STARTED_AT" "$@" <<'RUBY'
dir, glob, kind, started, *required = ARGV
reports = Dir.glob(File.join(dir, glob)).sort
problems = []
names = []
problems << "no JUnit report matches #{glob} in #{dir}" if reports.empty?
reports.each do |report|
  suite = File.foreach(report).find { |line| line.include?("<testsuite ") }.to_s
  attributes = suite.scan(/\s([\w-]+)="([^"]*)"/).to_h
  # Gradle shortens long report file names, so the suite name comes from the XML.
  name = attributes.fetch("name", File.basename(report, ".xml"))
  names << name.split(".").last
  tests = attributes["tests"].to_i
  skipped = attributes["skipped"].to_i
  failed = attributes["failures"].to_i + attributes["errors"].to_i
  ran_at = attributes["timestamp"].to_s[0, 19]
  problems << "#{name}: no test ran" if tests.zero?
  problems << "#{name}: #{failed} of #{tests} tests failed" if failed.positive?
  problems << "#{name}: #{skipped} of #{tests} tests skipped" if kind == "docker" && skipped.positive?
  if ran_at < started
    problems << "#{name}: the report dates from #{ran_at.empty? ? 'an unknown time' : "#{ran_at}Z"}, " \
                "before this run started at #{started}Z; it was restored or left over, not executed"
  end
end
required.each do |suite|
  problems << "#{suite}: no JUnit report in #{dir}" unless names.include?(suite)
end
if problems.empty?
  puts reports.size
  exit 0
end
puts problems
exit 1
RUBY
  )"; then
    echo "Evidence: ${label}: ${problems} report(s) written by this run"
    return 0
  fi
  if [[ "$kind" == docker && "$docker_available" != true ]]; then
    echo "WARNING (non-production run): ${label}: Docker-backed evidence is missing without Docker:" >&2
    sed 's/^/  /' <<<"$problems" >&2
    return 0
  fi
  while IFS= read -r problem; do
    EVIDENCE_FAILURES+=("${label}: ${problem}")
  done <<<"$problems"
}

consent_connector="$REPOSITORY_ROOT/services/openfinance-consent-authorization-service/deploy/debezium-connector.json"

echo "==> Checking consent connector control-topic predicate"
# The privacy SMT skips only this connector's Debezium heartbeat topic; every
# other record, routed or not, is still classified and fails closed.
jq -e '
  .config as $c
  | ($c["predicates.isDebeziumControl.pattern"] // "") as $pattern
  | $c["transforms.privacy.predicate"] == "isDebeziumControl"
    and $c["transforms.privacy.negate"] == "true"
    and $c["predicates.isDebeziumControl.type"] == "org.apache.kafka.connect.transforms.predicates.TopicNameMatches"
    and ($pattern | length) > 0
    and ("open-finance-connect-heartbeat.opf-consent" | test("^(?:" + $pattern + ")$"))
    and (("openfinance.provider.consent.v1" | test("^(?:" + $pattern + ")$")) | not)
    and (("opf-consent.consent_authorization.event_outbox" | test("^(?:" + $pattern + ")$")) | not)
' "$consent_connector" >/dev/null || {
  echo "The consent connector must gate transforms.privacy with the negated isDebeziumControl predicate that matches only its heartbeat topic." >&2
  exit 1
}

echo "==> Checking that migrations and test configuration are not hidden by .gitignore"
migration_dirs=(
  open-finance-context/open-finance-infrastructure/src/main/resources/db/migration/openfinance
  services/openfinance-consent-authorization-service/src/main/resources/db/migration
)
ignore_candidates=(services/openfinance-consent-authorization-service/src/test/resources/application-test.yml)
for migration_dir in "${migration_dirs[@]}"; do
  while IFS= read -r tracked_migration; do
    ignore_candidates+=("$tracked_migration")
  done < <(git -C "$REPOSITORY_ROOT" ls-files -- "$migration_dir")
  # Probe names for the next single- and double-digit Flyway versions.
  ignore_candidates+=("$migration_dir/V9__gitignore_probe.sql" "$migration_dir/V99__gitignore_probe.sql")
done
for candidate in "${ignore_candidates[@]}"; do
  if git -C "$REPOSITORY_ROOT" check-ignore --no-index -q "$candidate"; then
    echo "Source path is hidden by .gitignore: $candidate" >&2
    exit 1
  fi
done

echo "==> Testing Open Finance Kafka Connect contract and privacy SMTs"
smt_module="$REPOSITORY_ROOT/integration-context/kafka-connect-open-finance-smt"
# --rerun executes each test task even when Gradle holds an up-to-date or cached
# result: the evidence is this run's, not a restored one.
smt_tasks=(
  :integration-context:kafka-connect-open-finance-smt:test --rerun
  :integration-context:kafka-connect-open-finance-smt:connectorChainTest --rerun
  :integration-context:kafka-connect-open-finance-smt:jacocoTestCoverageVerification
)
# connectRuntimeTest registers the committed connectors on the real Connect image
# and fails when a resolved secret reaches the worker logs (HLD § 18.3). It needs
# Docker, which CI always has.
if [[ "$docker_available" == "true" ]]; then
  smt_tasks+=(:integration-context:kafka-connect-open-finance-smt:connectRuntimeTest --rerun)
else
  echo "WARNING (non-production run): the Connect runtime secret-logging gate needs Docker and is not run." >&2
fi
"$GRADLE" -p "$REPOSITORY_ROOT" "${smt_tasks[@]}" --no-daemon --no-configuration-cache
require_test_evidence "SMT contract and privacy tests" "$smt_module/build/test-results/test" "TEST-*.xml" local
require_test_evidence "SMT connector-chain tests" "$smt_module/build/test-results/connectorChainTest" "TEST-*.xml" local
if [[ "$docker_available" == "true" ]]; then
  require_test_evidence "Connect runtime tests (HLD § 18.3)" \
    "$smt_module/build/test-results/connectRuntimeTest" "TEST-*.xml" docker
fi

echo "==> Testing the Open Finance provider durability suites"
# The provider's Testcontainers PostgreSQL and embedded-Kafka suites
# (integrationTest) are the executable proof of outbox atomicity, the
# idempotency binding and lock, retry routing and the DLT audit trail (DDD
# principles § 10; HLD § 23.2). RequireDockerInCi fails them, rather than
# skipping them, when CI=true and Docker is unavailable (XD-17).
provider_module="$REPOSITORY_ROOT/open-finance-context/open-finance-infrastructure"
"$GRADLE" -p "$REPOSITORY_ROOT" :open-finance-context:open-finance-infrastructure:integrationTest --rerun \
  --no-daemon --no-configuration-cache
require_test_evidence "provider durability suites (HLD § 23.2)" \
  "$provider_module/build/test-results/integrationTest" "TEST-*.xml" docker \
  RequireDockerInCiTest TransactionalOutboxPaymentEventAdapterIntegrationTest \
  'PaymentInitiationDurableModeIntegrationTest$JdbcMode' 'PaymentInitiationDurableModeIntegrationTest$JpaMode' \
  PaymentIdempotencyBindingIntegrationTest IdempotencyLockMixedVersionRaceIntegrationTest \
  PaymentExecutionRetryRoutingIntegrationTest JdbcDltAuditTrailIntegrationTest

# container_evidence <service> prints "<test task> <report glob> [required suite...]"
# for a service with Docker-backed suites: Consent Authorization's PostgreSQL
# integrationTest and the account-information services' real-Redis and
# real-MongoDB container suites (HLD § 23.1 and § 23.2; XD-17; UAE-C32). A
# skipped test in them is a missing proof, not a pass.
container_evidence() {
  case "$1" in
    openfinance-consent-authorization-service) echo "integrationTest TEST-*.xml" ;;
    openfinance-banking-metadata-service) echo "test TEST-*ContainerIntegrationTest.xml RealAdapterContainerIntegrationTest" ;;
    openfinance-business-financial-data-service) echo "test TEST-*ContainerIntegrationTest.xml RealAdapterContainerIntegrationTest" ;;
    openfinance-personal-financial-data-service) echo "test TEST-*ContainerIntegrationTest.xml RealAdapterContainerIntegrationTest" ;;
  esac
}

for service in "${SERVICES[@]}"; do
  echo "==> Testing $service"
  service_dir="$REPOSITORY_ROOT/services/$service"
  evidence_task="" evidence_glob="" evidence_required=""
  read -r evidence_task evidence_glob evidence_required <<<"$(container_evidence "$service")" || true
  service_tasks=(test --rerun)
  if [[ -n "$evidence_task" && "$evidence_task" != test ]]; then
    service_tasks+=("$evidence_task" --rerun)
  fi
  "$GRADLE" -p "$service_dir" \
    "${service_tasks[@]}" jacocoTestCoverageVerification bootJar \
    --no-daemon --no-configuration-cache
  require_test_evidence "$service tests" "$service_dir/build/test-results/test" "TEST-*.xml" local
  if [[ -n "$evidence_task" ]]; then
    # shellcheck disable=SC2086 # the required suite names are single words
    require_test_evidence "$service container suites" \
      "$service_dir/build/test-results/$evidence_task" "$evidence_glob" docker $evidence_required
  fi
done

for service in "${PACKAGEABLE_SERVICES[@]}"; do
  test -f "$REPOSITORY_ROOT/services/$service/Dockerfile"
  test -f "$REPOSITORY_ROOT/services/$service/build/libs/$service-0.1.0.jar"

  if [[ "${BUILD_IMAGES:-false}" == "true" ]]; then
    command -v docker >/dev/null || {
      echo "BUILD_IMAGES=true requires Docker" >&2
      exit 1
    }
    image_name="${service#openfinance-}"
    image_name="${image_name%-service}"
    docker build \
      -t "openfinance/$image_name:0.1.0" \
      "$REPOSITORY_ROOT/services/$service"
  fi
done

for service in "${DEPLOYABLE_SERVICES[@]}"; do
  values="$REPOSITORY_ROOT/services/$service/deploy/values.yaml"
  kubernetes_render="$RENDER_DIR/$service-kubernetes.yaml"
  openshift_render="$RENDER_DIR/$service-openshift.yaml"

  echo "==> Rendering $service for Kubernetes"
  helm lint "$CHART" -f "$values"
  helm template "$service" "$CHART" \
    --namespace open-finance \
    -f "$values" >"$kubernetes_render"

  echo "==> Rendering $service for OpenShift"
  helm template "$service" "$CHART" \
    --namespace open-finance \
    -f "$values" \
    -f "$CHART/values-openshift.yaml" \
    --api-versions route.openshift.io/v1 >"$openshift_render"

  for kind in Deployment Service HorizontalPodAutoscaler PodDisruptionBudget NetworkPolicy; do
    grep -q "^kind: $kind$" "$kubernetes_render" || {
      echo "$service is missing rendered $kind" >&2
      exit 1
    }
  done

  grep -q '^kind: Route$' "$openshift_render" || {
    echo "$service is missing an OpenShift Route" >&2
    exit 1
  }
  grep -q 'runAsNonRoot: true' "$kubernetes_render"
  grep -q 'readOnlyRootFilesystem: true' "$kubernetes_render"
  grep -q 'allowPrivilegeEscalation: false' "$kubernetes_render"
  grep -q 'drop: \["ALL"\]' "$kubernetes_render"

  if grep -Eq 'runAsUser:|fsGroup:|kind: Secret' "$kubernetes_render"; then
    echo "$service render violates arbitrary-UID or external-secret policy" >&2
    exit 1
  fi
done

consent_values="$REPOSITORY_ROOT/services/openfinance-consent-authorization-service/deploy/values.yaml"
consent_profile="$REPOSITORY_ROOT/services/openfinance-consent-authorization-service/src/main/resources/application-production.yml"
consent_migration="$REPOSITORY_ROOT/services/openfinance-consent-authorization-service/src/main/resources/db/migration/V1__create_consent_authorization_schema.sql"
test -f "$consent_profile"
test -f "$consent_migration"
grep -q '^  OPENFINANCE_CA_PERSISTENCE_MODE: database$' "$consent_values"
grep -q '^  OPENFINANCE_CA_OUTBOX_ENABLED: "true"$' "$consent_values"
grep -q '^  OPENFINANCE_INTERNAL_TOKENS_STORAGE: database$' "$consent_values"
jq empty "$consent_connector"
grep -q 'consent_authorization.event_outbox' "$consent_connector"
grep -q 'openfinance.consent-lifecycle:1' "$consent_connector"
grep -Fq 'RESTRICTED|HASH|**.customerReference' "$consent_connector"

for source_artifact in "$consent_profile" "$consent_migration"; do
  if git -C "$REPOSITORY_ROOT" check-ignore -q "$source_artifact"; then
    echo "Required Consent source artifact is hidden by .gitignore: $source_artifact" >&2
    exit 1
  fi
done

if [[ "${#EVIDENCE_FAILURES[@]}" -gt 0 ]]; then
  echo "Test evidence is missing or incomplete:" >&2
  printf '  %s\n' "${EVIDENCE_FAILURES[@]}" >&2
  exit 1
fi

echo "Open Finance standalone service gates passed."
