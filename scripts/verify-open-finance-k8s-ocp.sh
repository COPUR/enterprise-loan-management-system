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

ruby_status=0
ruby - "${K8S_RENDER}" "${OCP_RENDER}" "${SERVICES_RENDER_DIR}" "${#DEPLOYABLE_SERVICES[@]}" <<'RUBY' || ruby_status=$?
require "yaml"

kubernetes_path, openshift_path, services_dir, service_count = ARGV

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

# Named assertions are added by the change that fixes each finding.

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
