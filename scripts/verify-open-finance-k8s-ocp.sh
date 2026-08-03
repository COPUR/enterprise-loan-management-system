#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHART="${ROOT_DIR}/open-finance-context/open-finance-infrastructure/helm/open-finance-provider"
WORK_DIR="$(mktemp -d)"
K8S_RENDER="${WORK_DIR}/kubernetes.yaml"
OCP_RENDER="${WORK_DIR}/openshift.yaml"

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

helm lint "${CHART}" --strict
helm template open-finance-provider "${CHART}" \
  --namespace open-finance >"${K8S_RENDER}"
helm template open-finance-provider "${CHART}" \
  --namespace open-finance \
  --values "${CHART}/values-openshift.yaml" >"${OCP_RENDER}"

ruby -e '
  require "yaml"
  ARGV.each do |path|
    documents = YAML.load_stream(File.read(path)).compact
    abort "No Kubernetes resources rendered from #{path}" if documents.empty?
    documents.each do |document|
      %w[apiVersion kind metadata].each do |field|
        abort "#{path}: rendered resource is missing #{field}" unless document.key?(field)
      end
    end
  end
' "${K8S_RENDER}" "${OCP_RENDER}"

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

echo "Open Finance Kubernetes and OpenShift deployment gates passed."
