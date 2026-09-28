#!/usr/bin/env bash
# Open Finance Kubernetes and OpenShift deployment gate.
#
# Renders the provider chart with ci/verify-values.yaml for Kubernetes and
# OpenShift, renders every deployable standalone service for both platforms,
# runs the negative (fail-closed) renders and then one set of named render
# assertions. Every failure is reported as "D<n>: <assertion>: <reason>".
#
# Requirements: docs/architecture/OPEN_FINANCE_DDD_EVENTING_PRINCIPLES.md § 10,
# docs/operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md § 12 and
# ADR-015 Decision 8.
#
# Some assertions read files owned by other workstreams (SMT image, connector
# definitions). The gate is expected to pass only after the Connect client and
# override contract (XD-05) and the image user contract (XD-20) are merged and
# the SMT jar is built.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHART="${ROOT_DIR}/open-finance-context/open-finance-infrastructure/helm/open-finance-provider"
VERIFY_VALUES="${CHART}/ci/verify-values.yaml"
SERVICES_CHART="${ROOT_DIR}/services/helm/open-finance-service"
WORK_DIR="$(mktemp -d)"
K8S_RENDER="${WORK_DIR}/kubernetes.yaml"
OCP_RENDER="${WORK_DIR}/openshift.yaml"
SERVICES_RENDER_DIR="${WORK_DIR}/services"

DEPLOYABLE_SERVICES=(
  openfinance-banking-metadata-service
  openfinance-business-financial-data-service
  openfinance-consent-authorization-service
  openfinance-personal-financial-data-service
)

GATE_FAILURES=()

cleanup() {
  rm -rf "${WORK_DIR}"
}
trap cleanup EXIT

for command in helm ruby; do
  command -v "${command}" >/dev/null || {
    echo "Required command is missing: ${command}" >&2
    exit 1
  }
done

test -f "${VERIFY_VALUES}" || {
  echo "Missing CI render values: ${VERIFY_VALUES}" >&2
  exit 1
}

# expect_render_failure <finding> <assertion> <exact fail message> <helm template args...>
# A fail-closed guard must reject the render with its documented message.
expect_render_failure() {
  local finding="$1" assertion="$2" expected="$3"
  shift 3
  local output
  if output="$(helm template open-finance-provider "${CHART}" --namespace open-finance "$@" 2>&1)"; then
    GATE_FAILURES+=("${finding}: ${assertion}: render unexpectedly succeeded")
  elif ! grep -Fq -- "${expected}" <<<"${output}"; then
    GATE_FAILURES+=("${finding}: ${assertion}: render failed without the message '${expected}'")
  fi
}

helm lint "${CHART}" --strict --values "${VERIFY_VALUES}"
helm template open-finance-provider "${CHART}" \
  --namespace open-finance \
  --values "${VERIFY_VALUES}" >"${K8S_RENDER}"
helm template open-finance-provider "${CHART}" \
  --namespace open-finance \
  --values "${CHART}/values-openshift.yaml" \
  --values "${VERIFY_VALUES}" \
  --api-versions route.openshift.io/v1 \
  --api-versions monitoring.coreos.com/v1 >"${OCP_RENDER}"

mkdir -p "${SERVICES_RENDER_DIR}"
for service in "${DEPLOYABLE_SERVICES[@]}"; do
  values="${ROOT_DIR}/services/${service}/deploy/values.yaml"
  helm template "${service}" "${SERVICES_CHART}" \
    --namespace open-finance \
    -f "${values}" >"${SERVICES_RENDER_DIR}/${service}-kubernetes.yaml"
  helm template "${service}" "${SERVICES_CHART}" \
    --namespace open-finance \
    -f "${values}" \
    -f "${SERVICES_CHART}/values-openshift.yaml" \
    --api-versions route.openshift.io/v1 \
    --api-versions monitoring.coreos.com/v1 >"${SERVICES_RENDER_DIR}/${service}-openshift.yaml"
done

grep -q 'kind: Deployment' "${K8S_RENDER}"
grep -q 'kind: NetworkPolicy' "${K8S_RENDER}"
grep -q 'kind: Route' "${OCP_RENDER}"
grep -q 'runAsNonRoot: true' "${K8S_RENDER}"
grep -q 'readOnlyRootFilesystem: true' "${K8S_RENDER}"
grep -q 'drop: \["ALL"\]' "${K8S_RENDER}"
if grep -q 'runAsUser:' "${K8S_RENDER}"; then
  echo "Fixed runAsUser is forbidden because OpenShift assigns an arbitrary UID." >&2
  exit 1
fi
if grep -q '^kind: Secret$' "${K8S_RENDER}"; then
  echo "The chart must reference externally managed secrets, not render credentials." >&2
  exit 1
fi

expect_render_failure "D9" "provider allowlist required" \
  "kafkaConnect.configProviderAllowlistPattern is required" \
  --values "${VERIFY_VALUES}" \
  --set kafkaConnect.configProviderAllowlistPattern=

ruby_status=0
ruby - "${K8S_RENDER}" "${OCP_RENDER}" "${SERVICES_RENDER_DIR}" "${#DEPLOYABLE_SERVICES[@]}" "${ROOT_DIR}" <<'RUBY' || ruby_status=$?
require "json"
require "yaml"

kubernetes_path, openshift_path, services_dir, service_count, root_dir = ARGV

def load_render(path)
  documents = YAML.load_stream(File.read(path)).compact
  abort "No Kubernetes resources rendered from #{path}" if documents.empty?
  documents.each do |document|
    %w[apiVersion kind metadata].each do |field|
      abort "#{path}: rendered resource is missing #{field}" unless document.key?(field)
    end
  end
  documents
end

FULLNAME = "open-finance-provider-open-finance-provider".freeze
PROVIDER_RENDERS = {
  "kubernetes" => load_render(kubernetes_path),
  "openshift" => load_render(openshift_path)
}.freeze
SERVICE_RENDERS = Dir.glob(File.join(services_dir, "*.yaml")).sort.map do |path|
  [File.basename(path, ".yaml"), load_render(path)]
end.to_h.freeze
expected_service_renders = Integer(service_count) * 2
unless SERVICE_RENDERS.size == expected_service_renders
  abort "Expected #{expected_service_renders} services renders, found #{SERVICE_RENDERS.size}"
end

$failures = []

# Runs one named assertion; every reason it collects is reported as
# "<finding>: <assertion>: <reason>".
def assertion(finding, name)
  reasons = []
  yield reasons
  reasons.each { |reason| $failures << "#{finding}: #{name}: #{reason}" }
end

def resources(documents, kind)
  documents.select { |document| document["kind"] == kind }
end

def resource(documents, kind, name)
  documents.find { |document| document["kind"] == kind && document.dig("metadata", "name") == name }
end

def containers(workload)
  workload.dig("spec", "template", "spec", "containers") || []
end

def container(workload, name)
  containers(workload).find { |candidate| candidate["name"] == name }
end

def env_entries(container)
  (container && container["env"] || []).map { |entry| [entry["name"], entry] }.to_h
end

def connect_worker(documents)
  deployment = resource(documents, "Deployment", "#{FULLNAME}-connect")
  deployment && container(deployment, "kafka-connect")
end

# Named assertions are added by the change that fixes each finding.

# D1: worker, producer, consumer and admin Kafka clients share one transport
# security posture, and producer durability is a worker default (HLD § 9,
# § 18.1, § 20; deployment doc § 5).
KAFKA_CLIENT_PREFIXES = ["", "PRODUCER_", "CONSUMER_", "ADMIN_"].freeze
# SENSITIVE_PROPERTIES replaces the Debezium image default list, so the
# defaults must stay covered.
IMAGE_DEFAULT_SENSITIVE_PROPERTIES = %w[
  CONNECT_SASL_JAAS_CONFIG CONNECT_CONSUMER_SASL_JAAS_CONFIG CONNECT_PRODUCER_SASL_JAAS_CONFIG
  CONNECT_SSL_KEYSTORE_PASSWORD CONNECT_PRODUCER_SSL_KEYSTORE_PASSWORD
  CONNECT_SSL_TRUSTSTORE_PASSWORD CONNECT_PRODUCER_SSL_TRUSTSTORE_PASSWORD
  CONNECT_SSL_KEY_PASSWORD CONNECT_PRODUCER_SSL_KEY_PASSWORD
  CONNECT_CONSUMER_SSL_TRUSTSTORE_PASSWORD CONNECT_CONSUMER_SSL_KEYSTORE_PASSWORD CONNECT_CONSUMER_SSL_KEY_PASSWORD
].freeze

assertion("D1", "client security parity") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    worker = connect_worker(documents)
    next reasons << "#{platform}: no kafka-connect container rendered" unless worker
    env = env_entries(worker)
    KAFKA_CLIENT_PREFIXES.each do |prefix|
      {
        "SECURITY_PROTOCOL" => "SASL_SSL",
        "SASL_MECHANISM" => "SCRAM-SHA-512",
        "SSL_TRUSTSTORE_LOCATION" => "/etc/open-finance/kafka-tls/truststore.p12",
        "SSL_TRUSTSTORE_TYPE" => "PKCS12",
        "SSL_ENDPOINT_IDENTIFICATION_ALGORITHM" => "https"
      }.each do |suffix, expected|
        name = "CONNECT_#{prefix}#{suffix}"
        actual = env.dig(name, "value")
        reasons << "#{platform}: #{name} is #{actual.inspect}, expected #{expected.inspect}" unless actual == expected
      end
      {
        "SASL_JAAS_CONFIG" => "kafka-sasl-jaas-config",
        "SSL_TRUSTSTORE_PASSWORD" => "kafka-truststore-password"
      }.each do |suffix, key|
        name = "CONNECT_#{prefix}#{suffix}"
        reference = env.dig(name, "valueFrom", "secretKeyRef") || {}
        unless reference["name"] == "open-finance-provider-secrets" && reference["key"] == key && !env[name].key?("value")
          reasons << "#{platform}: #{name} must come only from secret open-finance-provider-secrets key #{key}"
        end
      end
    end
  end
end

assertion("D1", "producer durability defaults") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    env = env_entries(connect_worker(documents))
    {
      "CONNECT_PRODUCER_ACKS" => "all",
      "CONNECT_PRODUCER_ENABLE_IDEMPOTENCE" => "true",
      "CONNECT_PRODUCER_COMPRESSION_TYPE" => "lz4",
      "CONNECT_PRODUCER_BATCH_SIZE" => "65536",
      "CONNECT_PRODUCER_LINGER_MS" => "5"
    }.each do |name, expected|
      actual = env.dig(name, "value")
      reasons << "#{platform}: #{name} is #{actual.inspect}, expected #{expected.inspect}" unless actual == expected
    end
  end
end

assertion("D1", "no secret echo") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    env = env_entries(connect_worker(documents))
    tokens = env.dig("SENSITIVE_PROPERTIES", "value").to_s.split(",", -1)
    next reasons << "#{platform}: SENSITIVE_PROPERTIES is not rendered" if tokens.empty?
    malformed = tokens.reject { |token| token.match?(/\ACONNECT_[A-Z0-9_]+\z/) }
    reasons << "#{platform}: SENSITIVE_PROPERTIES has malformed tokens #{malformed.inspect}" unless malformed.empty?
    secret_backed = env.select do |name, entry|
      name.start_with?("CONNECT_") && entry.dig("valueFrom", "secretKeyRef")
    end.keys
    (secret_backed - tokens).each do |name|
      reasons << "#{platform}: secret-backed #{name} is not an exact SENSITIVE_PROPERTIES token"
    end
    (IMAGE_DEFAULT_SENSITIVE_PROPERTIES - tokens).each do |name|
      reasons << "#{platform}: SENSITIVE_PROPERTIES drops the image default #{name}"
    end
  end
end

# D9: Connect REST is cluster-internal and constrained by NetworkPolicy, and
# connectors can neither override worker client settings nor resolve worker
# secrets through the env ConfigProvider (DDD § 7 items 2 and 7; HLD § 11.3,
# § 18.2).
def connect_selector(documents)
  deployment = resource(documents, "Deployment", "#{FULLNAME}-connect")
  deployment && deployment.dig("spec", "selector", "matchLabels")
end

assertion("D9", "REST ingress") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    worker_labels = connect_selector(documents)
    policy = resource(documents, "NetworkPolicy", "#{FULLNAME}-connect")
    next reasons << "#{platform}: the Connect NetworkPolicy or Deployment is not rendered" unless worker_labels && policy
    registration_labels = worker_labels.merge("app.kubernetes.io/component" => "connector-registration")
    allowed = [registration_labels, worker_labels]
    rest_rules = (policy.dig("spec", "ingress") || []).select do |rule|
      ports = rule["ports"] || []
      ports.empty? || ports.any? { |port| [8083, "connect"].include?(port["port"]) }
    end
    reasons << "#{platform}: no ingress rule admits the registration Job to 8083" if rest_rules.empty?
    peers = rest_rules.flat_map { |rule| rule["from"] || [] }
    reasons << "#{platform}: an 8083 ingress rule has no peers, which admits every source" if rest_rules.any? { |rule| (rule["from"] || []).empty? }
    peers.each do |peer|
      exact = peer.keys == ["podSelector"] &&
              peer["podSelector"].keys == ["matchLabels"] &&
              allowed.include?(peer.dig("podSelector", "matchLabels"))
      reasons << "#{platform}: 8083 peer #{peer.inspect} is not an exact registration or Connect pod selector" unless exact
    end
    allowed.each do |labels|
      unless peers.any? { |peer| peer.dig("podSelector", "matchLabels") == labels }
        reasons << "#{platform}: no 8083 peer selects #{labels['app.kubernetes.io/component']} pods"
      end
    end
  end
end

assertion("D9", "override policy") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    actual = env_entries(connect_worker(documents)).dig("CONNECT_CONNECTOR_CLIENT_CONFIG_OVERRIDE_POLICY", "value")
    reasons << "#{platform}: CONNECT_CONNECTOR_CLIENT_CONFIG_OVERRIDE_POLICY is #{actual.inspect}, expected \"None\"" unless actual == "None"
  end
end

# Mirrors EnvVarConfigProvider, which admits a variable only when the whole
# name matches allowlist.pattern (java.util.regex Matcher#matches).
def allowlisted?(pattern, name)
  Regexp.new("\\A(?:#{pattern})\\z").match?(name)
end

assertion("D9", "provider allowlist") do |reasons|
  consent_connector = JSON.parse(File.read(File.join(root_dir,
    "services/openfinance-consent-authorization-service/deploy/debezium-connector.json")))
  consent_references = consent_connector.fetch("config").values.join("\n").scan(/\$\{env:([A-Za-z0-9_]+)\}/).flatten
  PROVIDER_RENDERS.each do |platform, documents|
    env = env_entries(connect_worker(documents))
    pattern = env.dig("CONNECT_CONFIG_PROVIDERS_ENV_PARAM_ALLOWLIST_PATTERN", "value")
    next reasons << "#{platform}: CONNECT_CONFIG_PROVIDERS_ENV_PARAM_ALLOWLIST_PATTERN is not rendered" if pattern.to_s.empty?
    connector = resource(documents, "ConfigMap", "#{FULLNAME}-connector")
    provider_references = connector.to_h.fetch("data", {}).values.join("\n").scan(/\$\{env:([A-Za-z0-9_]+)\}/).flatten
    required = %w[OPF_DB_PASSWORD OPF_PII_HASH_SALT OPF_CONSENT_DB_USER] |
               env.keys.grep(/\AOPF_/) | provider_references | consent_references
    required.each do |name|
      reasons << "#{platform}: the allowlist does not admit #{name}" unless allowlisted?(pattern, name)
    end
    (%w[CONNECT_SASL_JAAS_CONFIG CONNECT_SSL_TRUSTSTORE_PASSWORD] | env.keys.reject { |name| name.start_with?("OPF_") }).each do |name|
      reasons << "#{platform}: the allowlist admits the worker variable #{name}" if allowlisted?(pattern, name)
    end
  end
end

if $failures.empty?
  puts "Render assertions passed."
else
  $failures.each { |failure| warn failure }
  exit 1
end
RUBY

if [[ "${ruby_status}" -ne 0 || "${#GATE_FAILURES[@]}" -gt 0 ]]; then
  if [[ "${#GATE_FAILURES[@]}" -gt 0 ]]; then
    printf '%s\n' "${GATE_FAILURES[@]}" >&2
  fi
  echo "Open Finance Kubernetes and OpenShift deployment gates FAILED." >&2
  exit 1
fi

echo "Open Finance Kubernetes and OpenShift deployment gates passed."
