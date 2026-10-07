#!/usr/bin/env bash
# Open Finance Kubernetes and OpenShift deployment gate.
#
# Renders the provider chart with ci/verify-values.yaml for Kubernetes and
# OpenShift, renders every deployable standalone service for both platforms,
# runs the negative (fail-closed) renders and then one set of named render
# assertions, followed by the deployment guide's approval-wording assertions
# (the chart guards check an exception record's fields, never its approval).
# Every failure is reported as "D<n>: <assertion>: <reason>".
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
PULL_SECRET_RENDER="${WORK_DIR}/kubernetes-pull-secret.yaml"
SERVICES_RENDER_DIR="${WORK_DIR}/services"
EXPOSURE_RENDER_DIR="${WORK_DIR}/exposure"
MONITORING_RENDER_DIR="${WORK_DIR}/servicemonitor"
CONSENT_VALUES="${ROOT_DIR}/services/openfinance-consent-authorization-service/deploy/values.yaml"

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
# RENDER_CHART selects another chart (default: the provider chart).
expect_render_failure() {
  local finding="$1" assertion="$2" expected="$3"
  shift 3
  local output
  if output="$(helm template open-finance-under-test "${RENDER_CHART:-${CHART}}" --namespace open-finance "$@" 2>&1)"; then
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
# Documentation-only pull secret name: every pod the chart renders must carry it.
helm template open-finance-provider "${CHART}" \
  --namespace open-finance \
  --values "${VERIFY_VALUES}" \
  --set-json 'global.imagePullSecrets=[{"name":"open-finance-registry"}]' >"${PULL_SECRET_RENDER}"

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

# Kubernetes renders with the Ingress enabled; the OpenShift renders above carry
# the Routes. Assertion "D8: public paths only" reads both.
mkdir -p "${EXPOSURE_RENDER_DIR}"
helm template open-finance-provider "${CHART}" \
  --namespace open-finance \
  --values "${VERIFY_VALUES}" \
  --set ingress.enabled=true >"${EXPOSURE_RENDER_DIR}/provider-kubernetes-ingress.yaml"
for service in "${DEPLOYABLE_SERVICES[@]}"; do
  helm template "${service}" "${SERVICES_CHART}" \
    --namespace open-finance \
    -f "${ROOT_DIR}/services/${service}/deploy/values.yaml" \
    --set ingress.enabled=true >"${EXPOSURE_RENDER_DIR}/services-${service}-kubernetes-ingress.yaml"
done

# values-openshift.yaml enables the services ServiceMonitors (OpenShift
# user-workload monitoring discovers only ServiceMonitors and PodMonitors);
# a Kubernetes release enables one explicitly. Assertion "D9: consent
# management port" reads these renders and the default ones; "D9: OpenShift
# ServiceMonitors" reads the default OpenShift render of every service.
mkdir -p "${MONITORING_RENDER_DIR}"
helm template openfinance-consent-authorization-service "${SERVICES_CHART}" \
  --namespace open-finance \
  -f "${CONSENT_VALUES}" \
  --set observability.serviceMonitor.enabled=true \
  --api-versions monitoring.coreos.com/v1 >"${MONITORING_RENDER_DIR}/consent-kubernetes-servicemonitor.yaml"
helm template openfinance-consent-authorization-service "${SERVICES_CHART}" \
  --namespace open-finance \
  -f "${CONSENT_VALUES}" \
  -f "${SERVICES_CHART}/values-openshift.yaml" \
  --api-versions route.openshift.io/v1 \
  --api-versions monitoring.coreos.com/v1 >"${MONITORING_RENDER_DIR}/consent-openshift-servicemonitor.yaml"

grep -q 'kind: Deployment' "${K8S_RENDER}"
grep -q 'kind: NetworkPolicy' "${K8S_RENDER}"
grep -q 'kind: Route' "${OCP_RENDER}"
grep -q 'runAsNonRoot: true' "${K8S_RENDER}"
grep -q 'readOnlyRootFilesystem: true' "${K8S_RENDER}"
grep -q 'drop: \["ALL"\]' "${K8S_RENDER}"
# Fixed runAsUser, runAsGroup and fsGroup are rejected in every render by the
# named assertion "D4: no fixed UID".
if grep -q '^kind: Secret$' "${K8S_RENDER}"; then
  echo "The chart must reference externally managed secrets, not render credentials." >&2
  exit 1
fi

expect_render_failure "D9" "provider allowlist required" \
  "kafkaConnect.configProviderAllowlistPattern is required" \
  --values "${VERIFY_VALUES}" \
  --set kafkaConnect.configProviderAllowlistPattern=

# An empty DNS peer or port list would render an egress rule that admits every
# destination or every port. The template guard holds even without the schema.
for dns_field in namespaces ports; do
  expect_render_failure "D3" "provider DNS ${dns_field} required" \
    "networkPolicy.dns.${dns_field} must not be empty" \
    --values "${VERIFY_VALUES}" --skip-schema-validation \
    --set-json "networkPolicy.dns.${dns_field}=[]"
  RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D3" "services DNS ${dns_field} required" \
    "networkPolicy.dns.${dns_field} must not be empty" \
    --values "${ROOT_DIR}/services/${DEPLOYABLE_SERVICES[0]}/deploy/values.yaml" --skip-schema-validation \
    --set-json "networkPolicy.dns.${dns_field}=[]"
done

# An empty or null monitoring peer list would render "from: []" or "from:" on
# the provider 8080 and Connect 9404 rules, which admits every source (DDD § 8
# item 8). The schema rejects an empty list; the template rejects it again, and
# also a null that removes the key, because schema validation can be skipped.
MONITORING_REQUIRED="networkPolicy.monitoringNamespaces must not be empty"
EMPTY_MONITORING=("--set-json=networkPolicy.monitoringNamespaces=[]" "--set=networkPolicy.monitoringNamespaces=null")
for empty_monitoring in "${EMPTY_MONITORING[@]}"; do
  expect_render_failure "D3" "provider monitoring peers required: template rejects ${empty_monitoring}" \
    "${MONITORING_REQUIRED}" \
    --values "${VERIFY_VALUES}" --skip-schema-validation "${empty_monitoring}"
done
expect_render_failure "D3" "provider monitoring peers required: schema rejects []" \
  "at '/networkPolicy/monitoringNamespaces'" \
  --values "${VERIFY_VALUES}" --set-json 'networkPolicy.monitoringNamespaces=[]'
# A null removes the key, which the schema cannot see; the template still fails.
expect_render_failure "D3" "provider monitoring peers required: null with schema" \
  "${MONITORING_REQUIRED}" \
  --values "${VERIFY_VALUES}" --set 'networkPolicy.monitoringNamespaces=null'

# The services chart admits Actuator (the consent management port 8081) only
# from the monitoring namespaces (XD-14; UAE-C33), so the same guard applies.
for empty_monitoring in "${EMPTY_MONITORING[@]}"; do
  RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D9" "services monitoring peers required: template rejects ${empty_monitoring}" \
    "${MONITORING_REQUIRED}" \
    --values "${CONSENT_VALUES}" --skip-schema-validation "${empty_monitoring}"
done
RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D9" "services monitoring peers required: schema rejects []" \
  "at '/networkPolicy/monitoringNamespaces'" \
  --values "${CONSENT_VALUES}" --set-json 'networkPolicy.monitoringNamespaces=[]'
RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D9" "services monitoring peers required: null with schema" \
  "${MONITORING_REQUIRED}" \
  --values "${CONSENT_VALUES}" --set 'networkPolicy.monitoringNamespaces=null'

# D10: the provider fetches OIDC discovery and the JWKS for identity.issuerUri,
# so a render without identity egress fails closed, and additionalEgressCidrs
# does not satisfy it. A /0 CIDR is rejected by the schema and again by the
# template, because schema validation can be skipped (DDD § 7 item 1, § 8
# item 8; deployment doc § 5; UAE-C36).
if helm template open-finance-under-test "${CHART}" --namespace open-finance >/dev/null 2>&1; then
  GATE_FAILURES+=("D10: defaults fail closed: the render with chart defaults unexpectedly succeeded")
fi
IDENTITY_EGRESS_REQUIRED="networkPolicy.identityEgress needs namespaces or cidrs: identity.issuerUri requires egress for OIDC discovery and JWKS (deployment doc section 5)"
expect_render_failure "D10" "identity egress fail-closed" "${IDENTITY_EGRESS_REQUIRED}" \
  --values "${VERIFY_VALUES}" \
  --set-json 'networkPolicy.identityEgress.namespaces=[]' \
  --set-json 'networkPolicy.identityEgress.cidrs=[]' \
  --set-json 'networkPolicy.additionalEgressCidrs=["198.51.100.0/28"]'
expect_render_failure "D10" "identity egress ports required" \
  "networkPolicy.identityEgress.ports must not be empty" \
  --values "${VERIFY_VALUES}" --skip-schema-validation \
  --set-json 'networkPolicy.identityEgress.ports=[]'
# One blanket-CIDR list for both charts (MIN-DUPLICATION): the schema and the
# template of each chart reject every entry in both CIDR fields.
BLANKET_CIDRS=(0.0.0.0/0 ::/0)
for chart_case in provider services; do
  if [[ "${chart_case}" == provider ]]; then
    chart_path="${CHART}"; chart_values="${VERIFY_VALUES}"; case_label=""
  else
    chart_path="${SERVICES_CHART}"; chart_values="${CONSENT_VALUES}"; case_label="services "
  fi
  for cidr_field in identityEgress.cidrs additionalEgressCidrs; do
    for blanket_cidr in "${BLANKET_CIDRS[@]}"; do
      RENDER_CHART="${chart_path}" expect_render_failure "D10" "${case_label}no /0: schema rejects ${cidr_field} ${blanket_cidr}" \
        "at '/networkPolicy/${cidr_field//./\/}/0'" \
        --values "${chart_values}" --set-json "networkPolicy.${cidr_field}=[\"${blanket_cidr}\"]"
      RENDER_CHART="${chart_path}" expect_render_failure "D10" "${case_label}no /0: template rejects ${cidr_field} ${blanket_cidr}" \
        "networkPolicy egress CIDR ${blanket_cidr} admits every address; list only approved CIDRs, never 0.0.0.0/0 or ::/0" \
        --values "${chart_values}" --skip-schema-validation --set-json "networkPolicy.${cidr_field}=[\"${blanket_cidr}\"]"
    done
  done
done

# D10 (X-06, SEC-02): the services chart gets the provider's identity-egress
# and CIDR controls. A release that validates JWTs against an OAuth 2.0 issuer
# (any config or extraEnv key ending in _ISSUER_URI or _JWK_SET_URI, or
# networkPolicy.identityEgress.required) fails closed without an identity
# provider peer; additionalEgressCidrs does not satisfy it. A /0 CIDR, an empty
# egress namespace list and an empty egress port list are rejected by the
# schema and again by the template, because schema validation can be skipped;
# a null removes the key, which only the template sees (DDD § 7 item 1, § 8
# item 8; deployment doc § 5 and § 13; UAE-C36).
SERVICES_IDENTITY_REQUIRED="networkPolicy.identityEgress needs namespaces or cidrs: this release validates JWTs against an OAuth 2.0 issuer and requires egress for OIDC discovery and JWKS (deployment doc section 13)"
for schema_mode in "" "--skip-schema-validation"; do
  RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D10" "services identity egress fail-closed ${schema_mode:-with schema}" \
    "${SERVICES_IDENTITY_REQUIRED}" \
    --values "${CONSENT_VALUES}" ${schema_mode} \
    --set-json 'networkPolicy.identityEgress.cidrs=[]' \
    --set-json 'networkPolicy.additionalEgressCidrs=["198.51.100.0/28"]'
  # The issuer key alone requires it, even when the explicit flag is off.
  RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D10" "services identity egress detected from the issuer ${schema_mode:-with schema}" \
    "${SERVICES_IDENTITY_REQUIRED}" \
    --values "${CONSENT_VALUES}" ${schema_mode} \
    --set networkPolicy.identityEgress.required=false --set-json 'networkPolicy.identityEgress.cidrs=[]'
  RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D10" "services identity egress required by flag ${schema_mode:-with schema}" \
    "${SERVICES_IDENTITY_REQUIRED}" \
    --values "${ROOT_DIR}/services/${DEPLOYABLE_SERVICES[0]}/deploy/values.yaml" ${schema_mode} \
    --set networkPolicy.identityEgress.required=true
done
RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D10" "services identity egress ports required" \
  "networkPolicy.identityEgress.ports must not be empty" \
  --values "${CONSENT_VALUES}" --skip-schema-validation --set-json 'networkPolicy.identityEgress.ports=[]'
for egress_field in egressNamespaces egressPorts; do
  RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D10" "services ${egress_field} required: schema rejects []" \
    "at '/networkPolicy/${egress_field}'" \
    --values "${CONSENT_VALUES}" --set-json "networkPolicy.${egress_field}=[]"
  for empty_egress in "--set-json=networkPolicy.${egress_field}=[]" "--set=networkPolicy.${egress_field}=null"; do
    RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D10" "services ${egress_field} required: template rejects ${empty_egress}" \
      "networkPolicy.${egress_field} must not be empty" \
      --values "${CONSENT_VALUES}" --skip-schema-validation "${empty_egress}"
  done
done

# AIS-RUNTIME (deployment doc § 13.2): the guide says that the services chart
# admits additionalEgressCidrs on TCP 443 only, and that identityEgress, meant
# only for OIDC discovery and JWKS, renders its CIDRs on every port in its
# ports list, so it would admit MongoDB or Redis outside the cluster. Both are
# chart behaviour: a chart change fails here until the guide follows it.
if ais_egress_render="$(helm template ais-egress-under-test "${SERVICES_CHART}" --namespace open-finance \
  --values "${ROOT_DIR}/services/${DEPLOYABLE_SERVICES[0]}/deploy/values.yaml" \
  --set-json 'networkPolicy.identityEgress.cidrs=["203.0.113.5/32"]' \
  --set-json 'networkPolicy.identityEgress.ports=[27017,6379]' \
  --set-json 'networkPolicy.additionalEgressCidrs=["198.51.100.0/28"]' 2>&1)"; then
  ais_egress_ports="$(ruby -ryaml -e '
    policy = YAML.load_stream(STDIN.read).compact.find { |doc| doc["kind"] == "NetworkPolicy" } || {}
    rules = policy.dig("spec", "egress") || []
    ports = lambda do |cidr|
      rules.select { |rule| (rule["to"] || []).any? { |peer| peer.dig("ipBlock", "cidr") == cidr } }
           .flat_map { |rule| (rule["ports"] || []).map { |port| port["port"] } }.sort.join(",")
    end
    puts "identity=#{ports.call("203.0.113.5/32")} additional=#{ports.call("198.51.100.0/28")}"
  ' <<<"${ais_egress_render}")"
  if [[ "${ais_egress_ports}" != "identity=6379,27017 additional=443" ]]; then
    GATE_FAILURES+=("AIS-RUNTIME: services chart CIDR egress: expected identityEgress CIDR ports 6379,27017 and additionalEgressCidrs port 443 as § 13.2 states, got '${ais_egress_ports}'")
  fi
else
  GATE_FAILURES+=("AIS-RUNTIME: services chart CIDR egress: render failed: $(head -n 1 <<<"${ais_egress_render}")")
fi

# D10 (XD-08, XD-12): tenant.id and funds.reservationMode are required
# environment values. The schema rejects a missing or malformed value, and the
# template rejects it again because schema validation can be skipped. The
# simulator funds adapter never renders for a production environment (HLD § 3
# principle 5; implementation plan, Data parity; deployment doc § 5).
tenant_rejected() {
  printf 'tenant.id "%s" must match ^[A-Za-z0-9._:-]{1,120}$: set the deployment-configured tenant (XD-08)' "$1"
}
funds_mode_rejected() {
  printf 'funds.reservationMode "%s" must be unavailable or simulator (XD-12)' "$1"
}
for bad_tenant in "" "tenant with space" "tenant/slash"; do
  expect_render_failure "D10" "tenant required: schema rejects '${bad_tenant}'" "at '/tenant/id'" \
    --values "${VERIFY_VALUES}" --set-string "tenant.id=${bad_tenant}"
  expect_render_failure "D10" "tenant required: template rejects '${bad_tenant}'" "$(tenant_rejected "${bad_tenant}")" \
    --values "${VERIFY_VALUES}" --skip-schema-validation --set-string "tenant.id=${bad_tenant}"
done
for bad_mode in "" "memory"; do
  expect_render_failure "D10" "funds mode: schema rejects '${bad_mode}'" "at '/funds/reservationMode'" \
    --values "${VERIFY_VALUES}" --set-string "funds.reservationMode=${bad_mode}"
  expect_render_failure "D10" "funds mode: template rejects '${bad_mode}'" "$(funds_mode_rejected "${bad_mode}")" \
    --values "${VERIFY_VALUES}" --skip-schema-validation --set-string "funds.reservationMode=${bad_mode}"
done
# K8S-04 (XD-12 "sandbox only"; implementation plan, Data parity): the
# simulator renders only for an allow-listed sandbox-class environment, local,
# dev, test, ci or sandbox with optional -<suffix> tokens and no production
# token (prod, prd, production, live, dr, preprod). Every other name, including
# DR, regional, staging and unknown names, is production-like and fails closed.
simulator_rejected() {
  printf 'funds.reservationMode=simulator is not allowed when global.environment is "%s": the simulator is sandbox-only (local, dev, test, ci or sandbox, optionally with -<suffix>), and every other environment uses unavailable (XD-12)' "$1"
}
PRODUCTION_LIKE_ENVIRONMENTS=(
  production prod prd PROD " prod " prod-dr production-uae prod-ae live Production-DR preprod staging
  uat dev-prod sandbox-live test-dr acme ""
)
for production_environment in "${PRODUCTION_LIKE_ENVIRONMENTS[@]}"; do
  expect_render_failure "K8S-04" "funds mode: simulator rejected for '${production_environment}'" \
    "$(simulator_rejected "${production_environment}")" \
    --values "${VERIFY_VALUES}" --set-string "global.environment=${production_environment}" \
    --set-string funds.reservationMode=simulator
done
# The guard is scoped to sandbox-class environments: they may use the simulator.
for sandbox_environment in sandbox local dev test ci dev-2 sandbox-eu " Sandbox "; do
  if ! sandbox_render="$(helm template open-finance-under-test "${CHART}" --namespace open-finance \
    --values "${VERIFY_VALUES}" --set-string "global.environment=${sandbox_environment}" \
    --set-string funds.reservationMode=simulator 2>&1)"; then
    GATE_FAILURES+=("K8S-04: funds mode: simulator does not render for global.environment='${sandbox_environment}'")
  elif ! grep -A1 -- '- name: OPF_FUNDS_RESERVATION_MODE' <<<"${sandbox_render}" | grep -Fq 'value: "simulator"'; then
    GATE_FAILURES+=("K8S-04: funds mode: the '${sandbox_environment}' render does not set OPF_FUNDS_RESERVATION_MODE to simulator")
  fi
done

# K8S-03 (ADR-015 § Compliance; deployment doc § 6 and § 13; XD-19;
# XD-24(b); DDD § 7 item 7 and § 8 item 8): NetworkPolicy is the primary
# control for Connect REST, the JMX port and Actuator, and the compensating
# control of the Connect REST exception, so neither chart renders a
# production-like release without it (the K8S-04 environment class), unless
# networkPolicy.disabledException records an ADR-015 exception with an id, an
# owner, a compensating control and an expiry date that has not passed. The
# template guard holds with schema validation on and off. A sandbox-class
# environment may disable it.
network_policy_exception_missing() {
  printf 'networkPolicy.enabled=false is not allowed when global.environment is "%s": NetworkPolicy is the primary control for Connect REST, JMX and Actuator (deployment doc section %s). Record an ARB-approved ADR-015 exception in networkPolicy.disabledException (id, owner, compensatingControl, expires); missing: %s' "$1" "$2" "$3"
}
NETWORK_POLICY_EXCEPTION=(
  --set-string networkPolicy.disabledException.id=ADR-015-EX-GATE
  --set-string networkPolicy.disabledException.owner=platform-deployment
  --set-string "networkPolicy.disabledException.compensatingControl=gate render only"
)
for schema_mode in "" "--skip-schema-validation"; do
  for chart_case in provider services; do
    if [[ "${chart_case}" == provider ]]; then
      chart_path="${CHART}"; chart_values="${VERIFY_VALUES}"; doc_section=6
    else
      chart_path="${SERVICES_CHART}"; chart_values="${CONSENT_VALUES}"; doc_section=13
    fi
    for environment in production prod-dr acme; do
      RENDER_CHART="${chart_path}" expect_render_failure "K8S-03" \
        "${chart_case} NetworkPolicy disabled for '${environment}' ${schema_mode:-with schema}" \
        "$(network_policy_exception_missing "${environment}" "${doc_section}" "id, owner, compensatingControl, expires")" \
        --values "${chart_values}" ${schema_mode} --set-string "global.environment=${environment}" \
        --set networkPolicy.enabled=false
    done
    RENDER_CHART="${chart_path}" expect_render_failure "K8S-03" \
      "${chart_case} NetworkPolicy exception without an expiry ${schema_mode:-with schema}" \
      "$(network_policy_exception_missing production "${doc_section}" expires)" \
      --values "${chart_values}" ${schema_mode} --set networkPolicy.enabled=false "${NETWORK_POLICY_EXCEPTION[@]}"
    RENDER_CHART="${chart_path}" expect_render_failure "K8S-03" \
      "${chart_case} NetworkPolicy exception expired ${schema_mode:-with schema}" \
      'networkPolicy.disabledException "ADR-015-EX-GATE" expired on 2000-01-01; renew it with the ARB or enable networkPolicy (ADR-015 Compliance)' \
      --values "${chart_values}" ${schema_mode} --set networkPolicy.enabled=false "${NETWORK_POLICY_EXCEPTION[@]}" \
      --set-string networkPolicy.disabledException.expires=2000-01-01
    if [[ -z "${schema_mode}" ]]; then
      expiry_format_rejected="at '/networkPolicy/disabledException/expires'"
    else
      expiry_format_rejected='networkPolicy.disabledException.expires "next sprint" must be a YYYY-MM-DD date'
    fi
    RENDER_CHART="${chart_path}" expect_render_failure "K8S-03" \
      "${chart_case} NetworkPolicy exception expiry format ${schema_mode:-with schema}" "${expiry_format_rejected}" \
      --values "${chart_values}" ${schema_mode} --set networkPolicy.enabled=false "${NETWORK_POLICY_EXCEPTION[@]}" \
      --set-string "networkPolicy.disabledException.expires=next sprint"
  done
done
# A recorded, unexpired exception and a sandbox-class environment may render
# without NetworkPolicy; the enabled default renders the Connect policy.
for chart_case in provider services; do
  if [[ "${chart_case}" == provider ]]; then
    chart_path="${CHART}"; chart_values="${VERIFY_VALUES}"
  else
    chart_path="${SERVICES_CHART}"; chart_values="${CONSENT_VALUES}"
  fi
  for allowed in "exception" "sandbox"; do
    if [[ "${allowed}" == exception ]]; then
      allowed_args=("${NETWORK_POLICY_EXCEPTION[@]}" --set-string networkPolicy.disabledException.expires=2999-12-31)
    else
      allowed_args=(--set-string global.environment=sandbox --set-string funds.reservationMode=unavailable)
    fi
    if ! allowed_render="$(helm template open-finance-under-test "${chart_path}" --namespace open-finance \
      --values "${chart_values}" --set networkPolicy.enabled=false "${allowed_args[@]}" 2>&1)"; then
      GATE_FAILURES+=("K8S-03: ${chart_case} NetworkPolicy disabled with ${allowed}: render failed: $(head -n 1 <<<"${allowed_render}")")
    elif grep -q '^kind: NetworkPolicy$' <<<"${allowed_render}"; then
      GATE_FAILURES+=("K8S-03: ${chart_case} NetworkPolicy disabled with ${allowed}: a NetworkPolicy is still rendered")
    fi
  done
done

# D8: Route and Ingress publish only the public API prefix in both charts. The
# guard has no switch, so neither values-openshift.yaml nor a skipped schema
# can relax it (XD-14; UAE-C25, UAE-C26, UAE-C33).
public_path_rejected() {
  printf '%s "%s" is not a public API path: Route and Ingress must not publish /, /actuator, /internal or /oauth2' "$1" "$2"
}
for exposure in route ingress; do
  for bad_path in "/" "/actuator" "/actuator/prometheus" "/internal/v1" "/oauth2/authorize" ""; do
    expected="$(public_path_rejected "${exposure}.path" "${bad_path}")"
    expect_render_failure "D8" "guard: provider ${exposure}.path '${bad_path}'" "${expected}" \
      --values "${CHART}/values-openshift.yaml" --values "${VERIFY_VALUES}" --skip-schema-validation \
      --set "${exposure}.enabled=true" --set-string "${exposure}.path=${bad_path}"
    RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D8" "guard: services ${exposure}.path '${bad_path}'" "${expected}" \
      --values "${ROOT_DIR}/services/openfinance-consent-authorization-service/deploy/values.yaml" \
      --values "${SERVICES_CHART}/values-openshift.yaml" --skip-schema-validation \
      --set "${exposure}.enabled=true" --set-string "${exposure}.path=${bad_path}"
  done
done
# The same rejections with schema validation on.
expect_render_failure "D8" "guard: provider route.path=/ with schema" "$(public_path_rejected route.path /)" \
  --values "${CHART}/values-openshift.yaml" --values "${VERIFY_VALUES}" --set-string route.path=/
expect_render_failure "D8" "guard: provider ingress.path=/actuator with schema" "$(public_path_rejected ingress.path /actuator)" \
  --values "${VERIFY_VALUES}" --set ingress.enabled=true --set-string ingress.path=/actuator
RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D8" "guard: services route.path=/ with schema" \
  "$(public_path_rejected route.path /)" \
  --values "${ROOT_DIR}/services/openfinance-consent-authorization-service/deploy/values.yaml" \
  --values "${SERVICES_CHART}/values-openshift.yaml" --set-string route.path=/
RENDER_CHART="${SERVICES_CHART}" expect_render_failure "D8" "guard: services ingress.path=/actuator with schema" \
  "$(public_path_rejected ingress.path /actuator)" \
  --values "${ROOT_DIR}/services/openfinance-consent-authorization-service/deploy/values.yaml" \
  --set ingress.enabled=true --set-string ingress.path=/actuator

# D12: global.imagePolicy.requireDigest=true makes every rendered image an
# immutable digest reference (deployment doc § 3 and § 5; HLD § 18.4). Each
# negative render pins every other image, so one guard's exact message is
# asserted; "): " anchors the key at the start of Helm's message. The schema
# rejects a malformed digest, and the template rejects it again because schema
# validation can be skipped. Documentation-only digests, never real images.
PROVIDER_DIGEST="sha256:$(printf '1%.0s' $(seq 64))"
CONNECT_DIGEST="sha256:$(printf '2%.0s' $(seq 64))"
MIRROR_DIGEST="sha256:$(printf '3%.0s' $(seq 64))"
REQUIRE_DIGEST=(--set global.imagePolicy.requireDigest=true)
PROVIDER_PINNED=(--set-string "image.digest=${PROVIDER_DIGEST}")
CONNECT_PINNED=(--set-string "kafkaConnect.image.digest=${CONNECT_DIGEST}")
MIRRORED_TOOLING=(
  --set-string "kafkaConnect.jmxExporter.image=registry.example.com/mirror/jmx-exporter@${MIRROR_DIGEST}"
  --set-string "tests.image=registry.example.com/mirror/kafka-connect-open-finance@${MIRROR_DIGEST}"
  --set-string "kafkaConnect.connector.registrationImage=registry.example.com/mirror/kafka-connect-open-finance@${MIRROR_DIGEST}"
)
digest_required() {
  printf '): %s.digest is required when global.imagePolicy.requireDigest=true (deployment doc section 3)' "$1"
}
digest_malformed() {
  printf '): %s.digest "%s" must be sha256:<64 hex> when global.imagePolicy.requireDigest=true (deployment doc section 3)' "$1" "$2"
}
image_unpinned() {
  printf '): %s "%s" must be pinned by digest (<repository>@sha256:<64 hex>) when global.imagePolicy.requireDigest=true (deployment doc section 3)' "$1" "$2"
}
expect_render_failure "D12" "digest policy: CI values without digests" \
  "is required when global.imagePolicy.requireDigest=true (deployment doc section 3)" \
  --values "${VERIFY_VALUES}" "${REQUIRE_DIGEST[@]}"
expect_render_failure "D12" "digest policy: image.digest required" "$(digest_required image)" \
  --values "${VERIFY_VALUES}" "${REQUIRE_DIGEST[@]}" "${CONNECT_PINNED[@]}"
expect_render_failure "D12" "digest policy: kafkaConnect.image.digest required" "$(digest_required kafkaConnect.image)" \
  --values "${VERIFY_VALUES}" "${REQUIRE_DIGEST[@]}" "${PROVIDER_PINNED[@]}"
for malformed in "sha256:abc" "sha256:$(printf 'A%.0s' $(seq 64))" "md5:$(printf '1%.0s' $(seq 32))"; do
  expect_render_failure "D12" "digest policy: template rejects image.digest '${malformed}'" \
    "$(digest_malformed image "${malformed}")" \
    --values "${VERIFY_VALUES}" --skip-schema-validation "${REQUIRE_DIGEST[@]}" "${CONNECT_PINNED[@]}" \
    --set-string "image.digest=${malformed}"
  expect_render_failure "D12" "digest policy: template rejects kafkaConnect.image.digest '${malformed}'" \
    "$(digest_malformed kafkaConnect.image "${malformed}")" \
    --values "${VERIFY_VALUES}" --skip-schema-validation "${REQUIRE_DIGEST[@]}" "${PROVIDER_PINNED[@]}" \
    --set-string "kafkaConnect.image.digest=${malformed}"
done
for image_key in kafkaConnect.jmxExporter.image tests.image kafkaConnect.connector.registrationImage; do
  for unpinned in "registry.example.com/mirror/tool:1.0" "registry.example.com/mirror/tool@sha256:abc"; do
    expect_render_failure "D12" "digest policy: ${image_key} '${unpinned}'" "$(image_unpinned "${image_key}" "${unpinned}")" \
      --values "${VERIFY_VALUES}" "${REQUIRE_DIGEST[@]}" "${PROVIDER_PINNED[@]}" "${CONNECT_PINNED[@]}" \
      --set-string "${image_key}=${unpinned}"
  done
done
for digest_key in image kafkaConnect.image; do
  expect_render_failure "D12" "digest policy: schema rejects ${digest_key}.digest sha256:abc" \
    "at '/${digest_key//./\/}/digest'" \
    --values "${VERIFY_VALUES}" --set-string "${digest_key}.digest=sha256:abc"
done
expect_render_failure "D12" "digest policy: schema requires a boolean requireDigest" \
  "at '/global/imagePolicy/requireDigest'" \
  --values "${VERIFY_VALUES}" --set-string global.imagePolicy.requireDigest=yes
if helm lint "${CHART}" --strict --values "${VERIFY_VALUES}" --set-string image.digest=sha256:abc >/dev/null 2>&1; then
  GATE_FAILURES+=("D12: digest policy: helm lint --strict accepts the malformed digest sha256:abc")
fi
# Positive renders: the two digests alone (the tooling images default to the
# Connect image and the jmx-exporter default is digest-pinned), on both
# platforms, and every configured image mirrored by digest.
DIGEST_RENDER_DIR="${WORK_DIR}/digest"
mkdir -p "${DIGEST_RENDER_DIR}"
render_pinned() {
  local name="$1"
  shift
  if ! helm template open-finance-provider "${CHART}" --namespace open-finance "$@" \
    >"${DIGEST_RENDER_DIR}/${name}.yaml" 2>"${DIGEST_RENDER_DIR}/${name}.err"; then
    GATE_FAILURES+=("D12: digest policy: the pinned ${name} render failed: $(head -n 1 "${DIGEST_RENDER_DIR}/${name}.err")")
  fi
}
render_pinned kubernetes-digests --values "${VERIFY_VALUES}" \
  "${REQUIRE_DIGEST[@]}" "${PROVIDER_PINNED[@]}" "${CONNECT_PINNED[@]}"
render_pinned openshift-digests --values "${CHART}/values-openshift.yaml" --values "${VERIFY_VALUES}" \
  --api-versions route.openshift.io/v1 --api-versions monitoring.coreos.com/v1 \
  "${REQUIRE_DIGEST[@]}" "${PROVIDER_PINNED[@]}" "${CONNECT_PINNED[@]}"
render_pinned kubernetes-mirrored --values "${VERIFY_VALUES}" \
  "${REQUIRE_DIGEST[@]}" "${PROVIDER_PINNED[@]}" "${CONNECT_PINNED[@]}" "${MIRRORED_TOOLING[@]}"

# DLT-RETENTION (XD-06; HLD § 12.2, § 14.2 and § 22.3; deployment doc
# § 11.1): an environment whose DLT ran at 30 days holds it there during the
# § 11.1 phase 1 with one override of strimziTopics.topics.paymentExecutionDlt,
# given with --set or in a values file. The topics are a map keyed by role,
# which Helm merges; a list would be replaced by the override and render one
# KafkaTopic, dropping the others, the Connect internal topics included.
STRIMZI_RENDER_DIR="${WORK_DIR}/strimzi"
mkdir -p "${STRIMZI_RENDER_DIR}"
cat >"${STRIMZI_RENDER_DIR}/hold-dlt-values.yaml" <<'YAML'
strimziTopics:
  topics:
    paymentExecutionDlt:
      retentionMs: 2592000000
YAML
for strimzi_case in default set file; do
  strimzi_args=(--values "${VERIFY_VALUES}" --set strimziTopics.enabled=true)
  case "${strimzi_case}" in
    set) strimzi_args+=(--set strimziTopics.topics.paymentExecutionDlt.retentionMs=2592000000) ;;
    file) strimzi_args+=(--values "${STRIMZI_RENDER_DIR}/hold-dlt-values.yaml") ;;
  esac
  if ! helm template open-finance-provider "${CHART}" --namespace open-finance "${strimzi_args[@]}" \
    >"${STRIMZI_RENDER_DIR}/${strimzi_case}.yaml" 2>"${STRIMZI_RENDER_DIR}/${strimzi_case}.err"; then
    GATE_FAILURES+=("DLT-RETENTION: the ${strimzi_case} Strimzi render failed: $(head -n 1 "${STRIMZI_RENDER_DIR}/${strimzi_case}.err")")
  fi
done

ruby_status=0
ruby - "${K8S_RENDER}" "${OCP_RENDER}" "${SERVICES_RENDER_DIR}" "${#DEPLOYABLE_SERVICES[@]}" "${ROOT_DIR}" \
  "${PULL_SECRET_RENDER}" "${CHART}" "${EXPOSURE_RENDER_DIR}" "${MONITORING_RENDER_DIR}" \
  "${SERVICES_CHART}" "${DIGEST_RENDER_DIR}" "${PROVIDER_DIGEST}" "${CONNECT_DIGEST}" "${MIRROR_DIGEST}" \
  "${STRIMZI_RENDER_DIR}" <<'RUBY' || ruby_status=$?
require "json"
require "yaml"

kubernetes_path, openshift_path, services_dir, service_count, root_dir, pull_secret_path, chart_dir, exposure_dir,
  monitoring_dir, services_chart_dir, digest_dir, provider_digest, connect_digest, mirror_digest, strimzi_dir = ARGV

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
# An assertion that raises is reported as its own failure, so one exception
# cannot hide the rest of the failure list.
def assertion(finding, name)
  reasons = []
  begin
    yield reasons
  rescue StandardError => error
    reasons << "the assertion raised #{error.class}: #{error.message}"
  end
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

def connect_selector(documents)
  deployment = resource(documents, "Deployment", "#{FULLNAME}-connect")
  deployment && deployment.dig("spec", "selector", "matchLabels")
end

def rule_ports(rule)
  (rule["ports"] || []).map { |port| [port["protocol"] || "TCP", port["port"]] }
end

def exact_pod_peer?(peer, labels)
  peer.keys == ["podSelector"] &&
    peer["podSelector"].keys == ["matchLabels"] &&
    peer.dig("podSelector", "matchLabels") == labels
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

# D2: the connector registration Job has its own isolation domain. Its pods
# carry the connector-registration component, so no Service, PDB, Deployment,
# topology spread or Connect NetworkPolicy selects them. Their own policy
# admits no ingress and only DNS and Connect REST egress, workers can forward
# REST writes to the group leader, and every run is traceable to the release
# revision and the connector checksum (deployment doc § 8 step 5; DDD § 7
# item 7; HLD § 3 principle 10, § 18.4, § 19.1).
REGISTRATION_JOB = "#{FULLNAME}-register-connector".freeze
REGISTRATION_POLICY = "#{FULLNAME}-connector-registration".freeze
RELEASE_REVISION_ANNOTATION = "open-finance.example.com/release-revision".freeze
CONNECTOR_CHECKSUM_ANNOTATION = "checksum/connector".freeze

def expression_matches?(expression, labels)
  key = expression["key"]
  values = expression["values"] || []
  case expression["operator"]
  when "In" then labels.key?(key) && values.include?(labels[key])
  when "NotIn" then !labels.key?(key) || !values.include?(labels[key])
  when "Exists" then labels.key?(key)
  when "DoesNotExist" then !labels.key?(key)
  else false
  end
end

# LabelSelector semantics: a null selector selects nothing, an empty one
# selects every pod.
def label_selector_matches?(selector, labels)
  return false if selector.nil?
  (selector["matchLabels"] || {}).all? { |key, value| labels[key] == value } &&
    (selector["matchExpressions"] || []).all? { |expression| expression_matches?(expression, labels) }
end

# Every pod selector in a render as [description, predicate on pod labels].
def pod_selectors(documents)
  documents.flat_map do |document|
    kind = document["kind"]
    name = document.dig("metadata", "name")
    spec = document["spec"] || {}
    case kind
    when "Service"
      selector = spec["selector"] || {}
      next [] if selector.empty?
      [["Service #{name} selector", ->(labels) { selector.all? { |key, value| labels[key] == value } }]]
    when "PodDisruptionBudget"
      [["PodDisruptionBudget #{name} selector", ->(labels) { label_selector_matches?(spec["selector"], labels) }]]
    when "NetworkPolicy"
      [["NetworkPolicy #{name} podSelector", ->(labels) { label_selector_matches?(spec["podSelector"], labels) }]]
    when "Deployment", "StatefulSet", "DaemonSet", "ReplicaSet"
      constraints = spec.dig("template", "spec", "topologySpreadConstraints") || []
      [["#{kind} #{name} selector", ->(labels) { label_selector_matches?(spec["selector"], labels) }]] +
        constraints.map do |constraint|
          ["#{kind} #{name} topologySpreadConstraints labelSelector",
           ->(labels) { label_selector_matches?(constraint["labelSelector"], labels) }]
        end
    else
      []
    end
  end
end

def job_script(job)
  register = container(job, "register")
  register ? [register["command"], register["args"]].flatten.compact.join("\n") : ""
end

def dns_rule?(rule)
  peers = rule["to"] || []
  ports = rule_ports(rule)
  !peers.empty? && !ports.empty? &&
    peers.all? { |peer| peer.keys == ["namespaceSelector"] } &&
    ports.all? { |protocol, port| %w[UDP TCP].include?(protocol) && [53, 5353].include?(port) }
end

def connect_rest_rule?(rule, worker_labels)
  peers = rule["to"] || []
  !peers.empty? && peers.all? { |peer| exact_pod_peer?(peer, worker_labels) } && rule_ports(rule) == [["TCP", 8083]]
end

assertion("D2", "job isolation") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    job = resource(documents, "Job", REGISTRATION_JOB)
    next reasons << "#{platform}: the Job #{REGISTRATION_JOB} is not rendered" unless job
    labels = job.dig("spec", "template", "metadata", "labels") || {}
    component = labels["app.kubernetes.io/component"]
    unless component == "connector-registration"
      reasons << "#{platform}: the Job pod component is #{component.inspect}, expected \"connector-registration\""
    end
    own_policy = "NetworkPolicy #{REGISTRATION_POLICY} podSelector"
    selecting = pod_selectors(documents).select { |_, selects| selects.call(labels) }.map(&:first)
    (selecting - [own_policy]).each { |description| reasons << "#{platform}: #{description} selects the Job pod" }
    reasons << "#{platform}: #{own_policy} does not select the Job pod" unless selecting.include?(own_policy)
  end
end

assertion("D2", "job egress") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    worker_labels = connect_selector(documents)
    policy = resource(documents, "NetworkPolicy", REGISTRATION_POLICY)
    next reasons << "#{platform}: NetworkPolicy #{REGISTRATION_POLICY} or the Connect Deployment is not rendered" unless worker_labels && policy
    spec = policy["spec"] || {}
    registration_labels = worker_labels.merge("app.kubernetes.io/component" => "connector-registration")
    unless spec["podSelector"] == { "matchLabels" => registration_labels }
      reasons << "#{platform}: podSelector is #{spec['podSelector'].inspect}, expected exactly #{registration_labels.inspect}"
    end
    reasons << "#{platform}: policyTypes must be Ingress and Egress" unless (spec["policyTypes"] || []).sort == %w[Egress Ingress]
    reasons << "#{platform}: the policy admits ingress" unless (spec["ingress"] || []).empty?
    egress = spec["egress"] || []
    reasons << "#{platform}: no DNS egress rule" unless egress.any? { |rule| dns_rule?(rule) }
    unless egress.any? { |rule| connect_rest_rule?(rule, worker_labels) }
      reasons << "#{platform}: no egress rule to the exact Connect pod selector on TCP 8083"
    end
    egress.reject { |rule| dns_rule?(rule) || connect_rest_rule?(rule, worker_labels) }.each do |rule|
      reasons << "#{platform}: egress rule #{rule.inspect} is neither DNS nor Connect REST"
    end
  end
end

assertion("D2", "worker forwarding") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    worker_labels = connect_selector(documents)
    policy = resource(documents, "NetworkPolicy", "#{FULLNAME}-connect")
    next reasons << "#{platform}: the Connect NetworkPolicy or Deployment is not rendered" unless worker_labels && policy
    { "ingress" => "from", "egress" => "to" }.each do |direction, peers_key|
      forwarding = (policy.dig("spec", direction) || []).any? do |rule|
        rule_ports(rule).include?(["TCP", 8083]) &&
          (rule[peers_key] || []).any? { |peer| exact_pod_peer?(peer, worker_labels) }
      end
      reasons << "#{platform}: no #{direction} rule between Connect workers on TCP 8083" unless forwarding
    end
  end
end

assertion("D2", "registration traceability") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    job = resource(documents, "Job", REGISTRATION_JOB)
    connect = resource(documents, "Deployment", "#{FULLNAME}-connect")
    next reasons << "#{platform}: the Job or the Connect Deployment is not rendered" unless job && connect
    annotations = job.dig("spec", "template", "metadata", "annotations") || {}
    revision = annotations[RELEASE_REVISION_ANNOTATION]
    # `helm template` renders release revision 1.
    reasons << "#{platform}: #{RELEASE_REVISION_ANNOTATION} is #{revision.inspect}, expected \"1\"" unless revision == "1"
    checksum = annotations[CONNECTOR_CHECKSUM_ANNOTATION]
    worker_checksum = connect.dig("spec", "template", "metadata", "annotations", CONNECTOR_CHECKSUM_ANNOTATION)
    unless checksum.to_s.match?(/\A[0-9a-f]{64}\z/) && checksum == worker_checksum
      reasons << "#{platform}: #{CONNECTOR_CHECKSUM_ANNOTATION} is #{checksum.inspect}, the Connect workers carry #{worker_checksum.inspect}"
    end
    env = env_entries(container(job, "register"))
    script = job_script(job)
    put_at = script.index("-X PUT")
    next reasons << "#{platform}: the Job script sends no PUT" unless put_at
    echoes = script[0...put_at].scan(/\b(?:echo|printf)\b[^;\n]*/)
    [RELEASE_REVISION_ANNOTATION, CONNECTOR_CHECKSUM_ANNOTATION].each do |annotation|
      field_path = "metadata.annotations['#{annotation}']"
      variable = env.keys.find { |name| env.dig(name, "valueFrom", "fieldRef", "fieldPath") == field_path }
      next reasons << "#{platform}: no env variable reads #{field_path} through the Downward API" unless variable
      unless echoes.any? { |statement| statement.match?(/\$\{?#{variable}\b/) }
        reasons << "#{platform}: the Job does not echo #{variable} before the PUT"
      end
    end
  end
end

# The deployment doc runs `helm upgrade --atomic --timeout 15m`; the hook must
# fail with a clear Job status well before that, and no call may hang.
assertion("D2", "bounded hook") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    job = resource(documents, "Job", REGISTRATION_JOB)
    next reasons << "#{platform}: the Job #{REGISTRATION_JOB} is not rendered" unless job
    deadline = job.dig("spec", "activeDeadlineSeconds")
    unless deadline.is_a?(Integer) && deadline.positive? && deadline <= 600
      reasons << "#{platform}: activeDeadlineSeconds is #{deadline.inspect}, expected 1..600 (below the 15m Helm timeout)"
    end
    calls = job_script(job).scan(/\bcurl\b[^;]*/)
    reasons << "#{platform}: the Job script makes no curl call" if calls.empty?
    calls.reject { |call| call.match?(/--max-time\s+10\b/) }.each do |call|
      reasons << "#{platform}: curl call without --max-time 10: #{call.split.first(4).join(' ')} ..."
    end
  end
end

# D3: one NetworkPolicy rule set serves Kubernetes and OpenShift (ADR-015
# Consequences and Rejected alternatives; DDD § 8 item 8). DNS egress admits
# CoreDNS in kube-system and dns-default in openshift-dns on the pod ports 53
# and 5353 (NetworkPolicy applies after Service DNAT), and every monitoring
# ingress rule admits the OpenShift user-workload Prometheus.
ALL_RENDERS = PROVIDER_RENDERS.merge(SERVICE_RENDERS.map { |name, documents| ["services/#{name}", documents] }.to_h).freeze
DNS_NAMESPACES = %w[kube-system openshift-dns].freeze
DNS_PORTS = [53, 5353].product(%w[UDP TCP]).map { |port, protocol| [protocol, port] }.freeze
MONITORING_NAMESPACES = %w[monitoring openshift-monitoring].freeze
USER_WORKLOAD_MONITORING = "openshift-user-workload-monitoring".freeze

def peer_namespace(peer)
  return nil unless peer.keys == ["namespaceSelector"] && peer["namespaceSelector"].keys == ["matchLabels"]
  labels = peer.dig("namespaceSelector", "matchLabels")
  labels.keys == ["kubernetes.io/metadata.name"] ? labels["kubernetes.io/metadata.name"] : nil
end

assertion("D3", "DNS portability") do |reasons|
  ALL_RENDERS.each do |render, documents|
    policies = resources(documents, "NetworkPolicy")
    reasons << "#{render}: no NetworkPolicy rendered" if policies.empty?
    policies.each do |policy|
      name = policy.dig("metadata", "name")
      egress = policy.dig("spec", "egress") || []
      portable = egress.any? do |rule|
        namespaces = (rule["to"] || []).map { |peer| peer_namespace(peer) }
        ports = rule_ports(rule)
        (DNS_NAMESPACES - namespaces).empty? && (DNS_PORTS - ports).empty?
      end
      unless portable
        reasons << "#{render}: NetworkPolicy #{name} has no egress rule to #{DNS_NAMESPACES.join(' and ')} on UDP and TCP 53 and 5353"
      end
      egress.each do |rule|
        namespaces = (rule["to"] || []).map { |peer| peer_namespace(peer) }
        next if (namespaces & DNS_NAMESPACES).empty?
        extra = rule_ports(rule) - DNS_PORTS
        reasons << "#{render}: NetworkPolicy #{name} opens #{extra.inspect} to a DNS namespace" unless extra.empty? && !rule_ports(rule).empty?
      end
    end
  end
end

assertion("D3", "user-workload monitoring") do |reasons|
  expected_policies = {
    "kubernetes" => [FULLNAME, "#{FULLNAME}-connect"],
    "openshift" => [FULLNAME, "#{FULLNAME}-connect"]
  }
  ALL_RENDERS.each do |render, documents|
    policies = resources(documents, "NetworkPolicy")
    monitored = []
    policies.each do |policy|
      name = policy.dig("metadata", "name")
      (policy.dig("spec", "ingress") || []).each do |rule|
        namespaces = (rule["from"] || []).map { |peer| peer_namespace(peer) }
        next if (namespaces & MONITORING_NAMESPACES).empty?
        monitored << name
        ports = rule_ports(rule).map(&:last)
        unless namespaces.include?(USER_WORKLOAD_MONITORING)
          reasons << "#{render}: NetworkPolicy #{name} admits monitoring on #{ports.inspect} without #{USER_WORKLOAD_MONITORING}"
        end
      end
    end
    required = expected_policies.fetch(render) { policies.map { |policy| policy.dig("metadata", "name") } }
    (required - monitored).each { |name| reasons << "#{render}: NetworkPolicy #{name} admits no monitoring namespace" }
  end
end

# D4 and D12: images run as a numeric non-root USER and no manifest fixes a
# UID or GID, so kubelet can verify runAsNonRoot and OpenShift restricted-v2 can
# assign an arbitrary UID (DDD § 8 items 2 and 3; HLD § 28; deployment doc § 7).
# Tooling pods use the Connect image (/bin/sh and curl) instead of an unpinned
# third-party image (HLD § 18.4; XD-20).
FORBIDDEN_IDENTITY_KEYS = %w[runAsUser runAsGroup fsGroup].freeze
DIGEST_IMAGE = /@sha256:[0-9a-f]{64}\z/.freeze

def forbidden_identity_paths(node, path = [])
  case node
  when Hash
    node.flat_map do |key, value|
      here = path + [key]
      (FORBIDDEN_IDENTITY_KEYS.include?(key) ? [here.join(".")] : []) + forbidden_identity_paths(value, here)
    end
  when Array
    node.each_with_index.flat_map { |value, index| forbidden_identity_paths(value, path + [index]) }
  else
    []
  end
end

def deep_merge(base, overlay)
  base.merge(overlay) { |_, left, right| left.is_a?(Hash) && right.is_a?(Hash) ? deep_merge(left, right) : right }
end

def image_reference(image)
  digest = image["digest"].to_s
  digest.empty? ? "#{image['repository']}:#{image['tag']}" : "#{image['repository']}@#{digest}"
end

def pod_specs(documents)
  documents.map do |document|
    spec = case document["kind"]
           when "Deployment", "StatefulSet", "DaemonSet", "Job" then document.dig("spec", "template", "spec")
           when "Pod" then document["spec"]
           end
    spec && ["#{document['kind']} #{document.dig('metadata', 'name')}", spec]
  end.compact
end

def pod_images(spec)
  ((spec["initContainers"] || []) + (spec["containers"] || [])).map { |entry| [entry["name"], entry["image"]] }
end

CHART_VALUES = YAML.safe_load(File.read(File.join(chart_dir, "values.yaml")))
PLATFORM_VALUES = {
  "kubernetes" => [File.join(chart_dir, "ci/verify-values.yaml")],
  "openshift" => [File.join(chart_dir, "values-openshift.yaml"), File.join(chart_dir, "ci/verify-values.yaml")]
}.freeze

assertion("D4", "no fixed UID") do |reasons|
  ALL_RENDERS.each do |render, documents|
    documents.each do |document|
      forbidden_identity_paths(document).each do |path|
        reasons << "#{render}: #{document['kind']} #{document.dig('metadata', 'name')} sets #{path}"
      end
    end
  end
end

assertion("D4", "image provenance") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    values = PLATFORM_VALUES.fetch(platform).reduce(CHART_VALUES) do |merged, path|
      deep_merge(merged, YAML.safe_load(File.read(path)) || {})
    end
    provider_image = image_reference(values.fetch("image"))
    connect_image = image_reference(values.fetch("kafkaConnect").fetch("image"))
    reasons << "#{platform}: the render references curlimages/curl" if documents.to_yaml.include?("curlimages/curl")
    pod_specs(documents).each do |workload, spec|
      pod_images(spec).each do |name, image|
        next if [provider_image, connect_image].include?(image) || image.to_s.match?(DIGEST_IMAGE)
        reasons << "#{platform}: #{workload} container #{name} uses #{image.inspect}, which is neither the provider image, the Connect image nor a digest"
      end
    end
    {
      ["Job", REGISTRATION_JOB, "register"] => connect_image,
      ["Pod", "#{FULLNAME}-health-test", "health"] => connect_image
    }.each do |(kind, name, container_name), expected|
      workload = resource(documents, kind, name)
      next reasons << "#{platform}: #{kind} #{name} is not rendered" unless workload
      spec = kind == "Pod" ? workload["spec"] : workload.dig("spec", "template", "spec")
      actual = pod_images(spec).to_h[container_name]
      reasons << "#{platform}: #{kind} #{name} uses #{actual.inspect}, expected the Connect image #{expected}" unless actual == expected
    end
  end
end

assertion("D4", "image pull secrets") do |reasons|
  expected = [{ "name" => "open-finance-registry" }]
  pod_specs(load_render(pull_secret_path)).each do |workload, spec|
    reasons << "#{workload} does not use global.imagePullSecrets" unless spec["imagePullSecrets"] == expected
  end
end

# The kubelet verifies runAsNonRoot only for a numeric USER; the last USER of
# the final stage counts, and a final stage without USER fails. The SMT image
# is owned by the connector workstream (XD-20).
USER_DOCKERFILES = [
  "open-finance-context/open-finance-infrastructure/Dockerfile",
  *Dir.glob(File.join(root_dir, "services/*/Dockerfile")).sort.map { |path| path.sub("#{root_dir}/", "") },
  "integration-context/kafka-connect-open-finance-smt/Dockerfile"
].freeze

def dockerfile_instructions(path)
  instructions = []
  buffer = +""
  File.readlines(path).each do |line|
    stripped = line.strip
    next if stripped.start_with?("#") || (buffer.empty? && stripped.empty?)
    if stripped.end_with?("\\")
      buffer << stripped.chomp("\\") << " "
    else
      instructions << (buffer << stripped).strip
      buffer = +""
    end
  end
  instructions << buffer.strip unless buffer.strip.empty?
  instructions
end

assertion("D4", "numeric USER") do |reasons|
  USER_DOCKERFILES.each do |path|
    full_path = File.join(root_dir, path)
    next reasons << "#{path} is missing" unless File.file?(full_path)
    instructions = dockerfile_instructions(full_path)
    last_from = instructions.rindex { |instruction| instruction.match?(/\AFROM\s/i) }
    next reasons << "#{path} has no FROM instruction" unless last_from
    user = instructions[(last_from + 1)..-1].select { |instruction| instruction.match?(/\AUSER\s/i) }.last
    next reasons << "#{path}: the final stage declares no USER" unless user
    unless user.match?(/\AUSER\s+[1-9][0-9]*(:[0-9]+)?\z/i)
      reasons << "#{path}: the final stage ends with #{user.inspect}, not a numeric non-root USER"
    end
  end
end

# D9: Connect REST is cluster-internal and constrained by NetworkPolicy, and
# connectors can neither override worker client settings nor resolve worker
# secrets through the env ConfigProvider (DDD § 7 items 2 and 7; HLD § 11.3,
# § 18.2).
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

# D10: the provider reaches the identity provider for OIDC discovery and JWKS
# only through the approved identity egress, and no NetworkPolicy in any render
# opens a blanket route (DDD § 7 item 1 and § 8 item 8; deployment doc § 5;
# UAE-C36). ci/verify-values.yaml uses the RFC 5737 address 192.0.2.10/32.
IDENTITY_EGRESS_RULE = {
  "to" => [{ "ipBlock" => { "cidr" => "192.0.2.10/32" } }],
  "ports" => [{ "protocol" => "TCP", "port" => 443 }]
}.freeze

assertion("D10", "identity egress rendered") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    policy = resource(documents, "NetworkPolicy", FULLNAME)
    next reasons << "#{platform}: NetworkPolicy #{FULLNAME} is not rendered" unless policy
    unless (policy.dig("spec", "egress") || []).include?(IDENTITY_EGRESS_RULE)
      reasons << "#{platform}: NetworkPolicy #{FULLNAME} has no egress rule #{IDENTITY_EGRESS_RULE.inspect}"
    end
  end
end

# The consent release validates JWTs against its issuer, so its policy carries
# the identity egress rule of deploy/values.yaml (the RFC 5737 placeholder
# 192.0.2.10/32 on TCP 443) on both platforms.
assertion("D10", "services identity egress rendered") do |reasons|
  SERVICE_RENDERS.select { |name, _| name.start_with?("openfinance-consent-authorization-service-") }.each do |render, documents|
    policy = resources(documents, "NetworkPolicy").first
    next reasons << "#{render}: no NetworkPolicy rendered" unless policy
    unless (policy.dig("spec", "egress") || []).include?(IDENTITY_EGRESS_RULE)
      reasons << "#{render}: NetworkPolicy #{policy.dig('metadata', 'name')} has no egress rule #{IDENTITY_EGRESS_RULE.inspect}"
    end
  end
end

assertion("D10", "no blanket egress") do |reasons|
  ALL_RENDERS.each do |render, documents|
    resources(documents, "NetworkPolicy").each do |policy|
      name = policy.dig("metadata", "name")
      (policy.dig("spec", "egress") || []).each do |rule|
        peers = rule["to"] || []
        next reasons << "#{render}: NetworkPolicy #{name} has an egress rule without peers, which admits every destination" if peers.empty?
        peers.each do |peer|
          cidr = peer.dig("ipBlock", "cidr").to_s
          reasons << "#{render}: NetworkPolicy #{name} opens #{cidr}" if cidr.match?(%r{/0+\z})
        end
      end
    end
  end
end

# D5 (XD-09): the provider logs ECS JSON to stdout only; an empty OPF_LOG_FILE
# disables the file appender, and the writable emptyDir volumes stay below the
# container ephemeral-storage limit together with kubelet log rotation (HLD
# § 21.5; DDD § 8 item 2; observability runbook, Production Controls).
def provider_container(documents)
  deployment = resource(documents, "Deployment", FULLNAME)
  [deployment, deployment && container(deployment, "provider")]
end

QUANTITY_FACTORS = {
  "" => 1, "k" => 1000, "M" => 1000**2, "G" => 1000**3, "T" => 1000**4,
  "Ki" => 1024, "Mi" => 1024**2, "Gi" => 1024**3, "Ti" => 1024**4
}.freeze

def quantity_bytes(quantity)
  match = /\A(\d+)(Ki|Mi|Gi|Ti|k|M|G|T)?\z/.match(quantity.to_s)
  match && Integer(match[1]) * QUANTITY_FACTORS.fetch(match[2].to_s)
end

assertion("D5", "stdout logging") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    _, provider = provider_container(documents)
    next reasons << "#{platform}: no provider container rendered" unless provider
    entry = env_entries(provider)["OPF_LOG_FILE"]
    unless entry && entry.keys.sort == %w[name value] && entry["value"] == ""
      reasons << "#{platform}: OPF_LOG_FILE is #{entry.inspect}, expected the explicit empty value \"\""
    end
  end
end

assertion("D5", "ephemeral budget") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    deployment, provider = provider_container(documents)
    next reasons << "#{platform}: no provider container rendered" unless provider
    limit = quantity_bytes(provider.dig("resources", "limits", "ephemeral-storage"))
    next reasons << "#{platform}: the provider container has no parseable ephemeral-storage limit" unless limit
    empty_dirs = (deployment.dig("spec", "template", "spec", "volumes") || []).select { |volume| volume.key?("emptyDir") }
    total = empty_dirs.sum do |volume|
      size = quantity_bytes((volume["emptyDir"] || {})["sizeLimit"])
      reasons << "#{platform}: emptyDir #{volume['name']} has no parseable sizeLimit" unless size
      size.to_i
    end
    unless total < limit
      reasons << "#{platform}: emptyDir sizeLimits total #{total} bytes, not below the ephemeral-storage limit #{limit} bytes"
    end
  end
end

# D10 (XD-08, XD-12, XD-13): the deployment-configured tenant, the funds
# reservation posture and the DLT audit consumer group reach the provider.
# ci/verify-values.yaml models a production environment.
def provider_env_value(documents, name)
  _, provider = provider_container(documents)
  provider && env_entries(provider).dig(name, "value")
end

assertion("D10", "tenant required") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    actual = provider_env_value(documents, "OPF_TENANT_ID")
    reasons << "#{platform}: OPF_TENANT_ID is #{actual.inspect}, expected \"LFI-CI\"" unless actual == "LFI-CI"
  end
end

assertion("D10", "funds mode") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    actual = provider_env_value(documents, "OPF_FUNDS_RESERVATION_MODE")
    reasons << "#{platform}: OPF_FUNDS_RESERVATION_MODE is #{actual.inspect}, expected \"unavailable\"" unless actual == "unavailable"
  end
end

assertion("D10", "dlt audit group env present") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    audit_group = provider_env_value(documents, "OPF_PAYMENT_EXECUTION_DLT_AUDIT_GROUP_ID")
    unless audit_group == "open-finance-payment-execution-v1-dlt-audit"
      reasons << "#{platform}: OPF_PAYMENT_EXECUTION_DLT_AUDIT_GROUP_ID is #{audit_group.inspect}, expected \"open-finance-payment-execution-v1-dlt-audit\""
    end
    if audit_group && audit_group == provider_env_value(documents, "OPF_PAYMENT_EXECUTION_GROUP_ID")
      reasons << "#{platform}: the DLT audit consumer group equals the main payment-execution group"
    end
  end
end

# D8 (JMX): the exporter sidecar reads the Connect worker's remote JMX on the
# pod loopback (JMXHOST=127.0.0.1, hostPort 127.0.0.1:<JMXPORT>) with the
# chart-configured, digest-pinned image, and no NetworkPolicy admits the
# unauthenticated JMX port (HLD § 18.4, § 21.1 and § 21.5; DDD § 7 item 7).
# XD-19 ("JMX 9998 is never exposed"): the Debezium entrypoint turns JMXHOST
# into java.rmi.server.hostname only, so the worker binds the unauthenticated
# connector to the loopback through com.sun.management.jmxremote.host in
# KAFKA_OPTS, which the entrypoint appends after its JMX options. The
# observability gate proves the bind on a live worker (/proc/net/tcp{,6}).
JMX_CONFIG_MAP = "#{FULLNAME}-connect-jmx".freeze
JMX_EXPORTER_PORT = "9404".freeze
JMX_LOOPBACK_BIND = "-Dcom.sun.management.jmxremote.host=127.0.0.1".freeze

def platform_values(platform)
  PLATFORM_VALUES.fetch(platform).reduce(CHART_VALUES) do |merged, path|
    deep_merge(merged, YAML.safe_load(File.read(path)) || {})
  end
end

def rendered_jmx_port(documents)
  env_entries(connect_worker(documents)).dig("JMXPORT", "value")
end

assertion("D8", "jmx target") do |reasons|
  PROVIDER_RENDERS.each do |platform, documents|
    values = platform_values(platform)
    deployment = resource(documents, "Deployment", "#{FULLNAME}-connect")
    worker = connect_worker(documents)
    exporter = deployment && container(deployment, "jmx-exporter")
    next reasons << "#{platform}: the Connect worker or its jmx-exporter container is not rendered" unless worker && exporter
    env = env_entries(worker)
    jmx_host = env.dig("JMXHOST", "value")
    jmx_port = rendered_jmx_port(documents)
    expected_port = values.dig("kafkaConnect", "jmx", "port").to_s
    reasons << "#{platform}: JMXHOST is #{jmx_host.inspect}, expected \"127.0.0.1\"" unless jmx_host == "127.0.0.1"
    kafka_opts = env.dig("KAFKA_OPTS", "value").to_s.split
    unless kafka_opts.include?(JMX_LOOPBACK_BIND)
      reasons << "XD-19: #{platform}: the Connect worker's KAFKA_OPTS #{kafka_opts.join(' ').inspect} does not bind " \
                 "remote JMX to the pod loopback (#{JMX_LOOPBACK_BIND}); JMXHOST alone leaves it listening on every interface"
    end
    unless !expected_port.empty? && jmx_port == expected_port
      reasons << "#{platform}: JMXPORT is #{jmx_port.inspect}, expected kafkaConnect.jmx.port #{expected_port.inspect}"
    end
    config_map = resource(documents, "ConfigMap", JMX_CONFIG_MAP)
    next reasons << "#{platform}: ConfigMap #{JMX_CONFIG_MAP} is not rendered" unless config_map
    config = begin
      YAML.safe_load(config_map.dig("data", "config.yml").to_s)
    rescue Psych::Exception => error
      reasons << "#{platform}: #{JMX_CONFIG_MAP} config.yml is not YAML: #{error.message}"
      nil
    end
    next reasons << "#{platform}: #{JMX_CONFIG_MAP} config.yml is not a mapping" unless config.is_a?(Hash)
    unless config["hostPort"] == "127.0.0.1:#{jmx_port}"
      reasons << "#{platform}: hostPort is #{config['hostPort'].inspect}, expected \"127.0.0.1:#{jmx_port}\""
    end
    reasons << "#{platform}: #{JMX_CONFIG_MAP} config.yml has no rules" if Array(config["rules"]).empty?
    image = values.dig("kafkaConnect", "jmxExporter", "image")
    unless exporter["image"] == image && image.to_s.match?(DIGEST_IMAGE)
      reasons << "#{platform}: jmx-exporter image is #{exporter['image'].inspect}, expected the digest-pinned kafkaConnect.jmxExporter.image #{image.inspect}"
    end
    unless exporter["args"] == [JMX_EXPORTER_PORT, "/etc/jmx/config.yml"]
      reasons << "#{platform}: jmx-exporter args are #{exporter['args'].inspect}, expected [#{JMX_EXPORTER_PORT}, /etc/jmx/config.yml]"
    end
    unless (exporter["volumeMounts"] || []).any? { |mount| mount["name"] == "jmx-config" && mount["mountPath"] == "/etc/jmx" }
      reasons << "#{platform}: jmx-exporter does not mount jmx-config at /etc/jmx"
    end
    volumes = deployment.dig("spec", "template", "spec", "volumes") || []
    unless volumes.any? { |volume| volume["name"] == "jmx-config" && volume.dig("configMap", "name") == JMX_CONFIG_MAP }
      reasons << "#{platform}: volume jmx-config does not use ConfigMap #{JMX_CONFIG_MAP}"
    end
    annotations = deployment.dig("spec", "template", "metadata", "annotations") || {}
    unless annotations["prometheus.io/port"] == JMX_EXPORTER_PORT
      reasons << "#{platform}: prometheus.io/port is #{annotations['prometheus.io/port'].inspect}, expected #{JMX_EXPORTER_PORT}"
    end
    # A rule change must roll the pod: the standalone exporter reads its config once.
    unless annotations["checksum/jmx-config"].to_s.match?(/\A[0-9a-f]{64}\z/)
      reasons << "#{platform}: the Connect pod template has no checksum/jmx-config annotation"
    end
  end
end

# K8S-03: a rendered Connect worker always has its own NetworkPolicy, and
# every rendered provider or service Deployment is selected by one.
assertion("K8S-03", "workloads under NetworkPolicy") do |reasons|
  (PROVIDER_RENDERS.to_a + SERVICE_RENDERS.to_a).each do |render, documents|
    policies = resources(documents, "NetworkPolicy")
    resources(documents, "Deployment").each do |deployment|
      labels = deployment.dig("spec", "template", "metadata", "labels") || {}
      selected = policies.any? do |policy|
        (policy.dig("spec", "podSelector", "matchLabels") || {}).all? { |key, value| labels[key] == value }
      end
      reasons << "#{render}: Deployment #{deployment.dig('metadata', 'name')} is selected by no NetworkPolicy" unless selected
    end
  end
  PROVIDER_RENDERS.each do |platform, documents|
    next unless resource(documents, "Deployment", "#{FULLNAME}-connect")
    reasons << "#{platform}: the Connect Deployment is rendered without NetworkPolicy #{FULLNAME}-connect" unless
      resource(documents, "NetworkPolicy", "#{FULLNAME}-connect")
  end
end

# MIN-DUPLICATION (CCP-07): the provider and services charts are released
# independently, so they carry the public exposure, egress CIDR, environment
# class and NetworkPolicy posture guards as copies. The copies must stay
# identical apart from the chart prefix and the deployment-doc section number;
# a fix applied to one chart only fails here.
SHARED_HELPERS = %w[publicPath approvedCidr sandboxEnvironment validateNetworkPolicyPosture].freeze

# The define block of one named template, up to the next comment or define,
# with the chart prefix and the deployment-doc section number normalized.
def shared_helper_body(helpers_path, prefix, name)
  lines = File.readlines(helpers_path)
  start = lines.index { |line| line.include?("{{- define \"#{prefix}.#{name}\" -}}") }
  return nil unless start
  finish = ((start + 1)...lines.size).find { |index| lines[index].start_with?("{{/*", "{{- define ") } || lines.size
  lines[start...finish].join.rstrip.gsub("#{prefix}.", "CHART.").gsub(/deployment doc section \d+/, "deployment doc section N")
end

assertion("MIN-DUPLICATION", "shared chart guards identical") do |reasons|
  provider_helpers = File.join(chart_dir, "templates", "_helpers.tpl")
  services_helpers = File.join(services_chart_dir, "templates", "_helpers.tpl")
  SHARED_HELPERS.each do |name|
    provider = shared_helper_body(provider_helpers, "open-finance-provider", name)
    services = shared_helper_body(services_helpers, "open-finance-service", name)
    next reasons << "the provider chart has no #{name} helper" unless provider
    next reasons << "the services chart has no #{name} helper" unless services
    reasons << "#{name} differs between the provider and services charts" unless provider == services
  end
end

# MIN-D-OPS (HLD § 21.3; deployment doc § 7): the provider alert rules and
# dashboards select the job name of the local Prometheus scrape. The
# Prometheus Operator names a ServiceMonitor job after the Service
# (<release>-<chart>), so the provider endpoint relabels job to that name;
# otherwise the provider-down, API error-budget and Hikari alerts never
# evaluate on a chart deployment.
assertion("MIN-D-OPS", "provider ServiceMonitor job matches the alert rules") do |reasons|
  rules = YAML.safe_load(File.read(File.join(root_dir, "monitoring/prometheus/rules/open-finance-alerts.yml")))
              .fetch("groups").flat_map { |group| group["rules"] }
  provider_jobs = rules.flat_map { |rule| rule["expr"].to_s.scan(/\bjob="([^"]+)"/).flatten }.uniq
                       .select { |job| job.include?("provider") }
  next reasons << "no alert rule selects a provider job" if provider_jobs.empty?
  reasons << "the alert rules select several provider jobs: #{provider_jobs.join(', ')}" if provider_jobs.size > 1
  monitor = resource(PROVIDER_RENDERS["openshift"], "ServiceMonitor", FULLNAME)
  next reasons << "the OpenShift render has no ServiceMonitor #{FULLNAME}" unless monitor
  (monitor.dig("spec", "endpoints") || []).each do |endpoint|
    relabeled = (endpoint["relabelings"] || []).select { |relabel| relabel["targetLabel"] == "job" }.map { |relabel| relabel["replacement"] }
    unless relabeled == [provider_jobs.first]
      reasons << "ServiceMonitor #{FULLNAME} endpoint #{endpoint['port']} sets job to #{relabeled.inspect}, " \
                 "expected [#{provider_jobs.first.inspect}], the job every provider alert selects"
    end
  end
end

# DLT-RETENTION: the DLT hold override changes only the DLT's retention.ms,
# to 30 days, and keeps every other KafkaTopic of the default render as it is.
DLT_TOPIC = "openfinance.command.payment-execution.v1.dlt".freeze

def kafka_topics(path)
  return nil unless File.file?(path) && !File.zero?(path)
  YAML.load_stream(File.read(path)).compact.select { |document| document["kind"] == "KafkaTopic" }
      .to_h { |topic| [topic.dig("spec", "topicName"), topic] }
end

assertion("DLT-RETENTION", "DLT hold override") do |reasons|
  default = kafka_topics(File.join(strimzi_dir, "default.yaml"))
  next reasons << "the default Strimzi render is missing" unless default
  dlt = default[DLT_TOPIC]
  next reasons << "the default render has no KafkaTopic for #{DLT_TOPIC}" unless dlt
  unless dlt.dig("spec", "config", "retention.ms") == 1_209_600_000
    reasons << "the default #{DLT_TOPIC} retention.ms is #{dlt.dig('spec', 'config', 'retention.ms').inspect}, expected 1209600000 (14 days, HLD § 12.2)"
  end
  %w[set file].each do |override|
    held = kafka_topics(File.join(strimzi_dir, "#{override}.yaml"))
    next reasons << "the #{override} override render is missing" unless held
    unless held.keys.sort == default.keys.sort
      reasons << "the #{override} override renders #{held.size} KafkaTopics (#{(default.keys - held.keys).join(', ')} missing), expected the #{default.size} of the default render"
    end
    unless held.dig(DLT_TOPIC, "spec", "config", "retention.ms") == 2_592_000_000
      reasons << "the #{override} override renders #{DLT_TOPIC} retention.ms #{held.dig(DLT_TOPIC, 'spec', 'config', 'retention.ms').inspect}, expected 2592000000"
    end
    (default.keys & held.keys).each do |name|
      expected = name == DLT_TOPIC ? deep_merge(default[name], "spec" => { "config" => { "retention.ms" => 2_592_000_000 } }) : default[name]
      reasons << "the #{override} override changes KafkaTopic #{name} beyond the DLT retention" unless held[name] == expected
    end
  end
end

assertion("D8", "ports present and no 9998") do |reasons|
  jmx_ports = PROVIDER_RENDERS.values.map { |documents| rendered_jmx_port(documents) }.compact.map(&:to_i)
  forbidden = ([9998, "jmx"] | jmx_ports).freeze
  PROVIDER_RENDERS.each do |platform, documents|
    policy = resource(documents, "NetworkPolicy", "#{FULLNAME}-connect")
    next reasons << "#{platform}: NetworkPolicy #{FULLNAME}-connect is not rendered" unless policy
    (policy.dig("spec", "ingress") || []).each do |rule|
      reasons << "#{platform}: a Connect ingress rule has no ports, which admits every port including JMX: #{rule.inspect}" if rule_ports(rule).empty?
    end
  end
  ALL_RENDERS.each do |render, documents|
    resources(documents, "NetworkPolicy").each do |policy|
      (policy.dig("spec", "ingress") || []).each do |rule|
        admitted = rule_ports(rule).map(&:last) & forbidden
        next if admitted.empty?
        reasons << "#{render}: NetworkPolicy #{policy.dig('metadata', 'name')} admits the JMX port #{admitted.inspect}"
      end
    end
  end
end

# D8: Route and Ingress are presentation adapters around the ClusterIP Service
# that publish only the public API prefix. The root, Actuator, internal and
# OAuth 2.0 paths are never routed (DDD § 8 item 9; HLD § 5; ADR-006
# principles 1 and 2; XD-14; UAE-C25, UAE-C26, UAE-C33).
PUBLIC_API_PATH = "/open-finance/".freeze
EXPOSURE_RENDERS = ALL_RENDERS.merge(
  Dir.glob(File.join(exposure_dir, "*.yaml")).sort.map { |path| [File.basename(path, ".yaml"), load_render(path)] }.to_h
).freeze

assertion("D8", "public paths only") do |reasons|
  counts = Hash.new(0)
  EXPOSURE_RENDERS.each do |render, documents|
    resources(documents, "Route").each do |route|
      counts["Route"] += 1
      path = route.dig("spec", "path")
      unless path == PUBLIC_API_PATH
        reasons << "#{render}: Route #{route.dig('metadata', 'name')} path is #{path.inspect}, expected #{PUBLIC_API_PATH.inspect}"
      end
    end
    resources(documents, "Ingress").each do |ingress|
      counts["Ingress"] += 1
      name = ingress.dig("metadata", "name")
      reasons << "#{render}: Ingress #{name} has a defaultBackend, which routes every path" if ingress.dig("spec", "defaultBackend")
      paths = (ingress.dig("spec", "rules") || []).flat_map { |rule| rule.dig("http", "paths") || [] }
      reasons << "#{render}: Ingress #{name} has no HTTP paths" if paths.empty?
      paths.each do |entry|
        next if entry["path"] == PUBLIC_API_PATH && entry["pathType"] == "Prefix"
        reasons << "#{render}: Ingress #{name} path is #{entry['path'].inspect} (#{entry['pathType']}), expected #{PUBLIC_API_PATH.inspect} (Prefix)"
      end
    end
  end
  # The provider and every deployable service: one Route (OpenShift) and one Ingress each.
  expected = 1 + Integer(service_count)
  %w[Route Ingress].each do |kind|
    reasons << "expected #{expected} #{kind} resources across the renders, found #{counts[kind]}" unless counts[kind] == expected
  end
end

# D9 (XD-14): the consent service serves Actuator on the management port. Only
# the monitoring namespaces reach it, the ServiceMonitor scrapes it there, the
# kubelet probes /livez and /readyz on port http, and every configuration key
# the consent service requires is rendered; secrets come only from the external
# Secret (DDD § 8 items 5 and 8; HLD § 21.5; deployment doc § 5 and § 13;
# UAE-C31, UAE-C33).
CONSENT_SERVICE = "openfinance-consent-authorization-service".freeze
CONSENT_FULLNAME = "openfinance-consent-authorization".freeze
CONSENT_MANAGEMENT_PORT = 8081
SERVICES_MONITORING = YAML.safe_load(File.read(File.join(services_chart_dir, "values.yaml")))
  .dig("networkPolicy", "monitoringNamespaces").freeze
CONSENT_RENDERS = SERVICE_RENDERS.select { |name, _| name.start_with?("#{CONSENT_SERVICE}-") }.merge(
  Dir.glob(File.join(monitoring_dir, "*.yaml")).sort.map { |path| [File.basename(path, ".yaml"), load_render(path)] }.to_h
).freeze
CONSENT_REQUIRED_CONFIG = {
  "SPRING_PROFILES_ACTIVE" => "production",
  "OPENFINANCE_CA_MANAGEMENT_PORT" => CONSENT_MANAGEMENT_PORT.to_s,
  "OPENFINANCE_CA_FORWARD_HEADERS_STRATEGY" => "native",
  "OPENFINANCE_CA_OAUTH2_JWS_ALGORITHMS" => "PS256,ES256",
  "OPENFINANCE_CA_EMBEDDED_AS_ENABLED" => "false",
  "OPENFINANCE_CA_TENANT_ID" => /\A[A-Za-z0-9._:-]{1,120}\z/,
  "OPENFINANCE_CA_OAUTH2_ISSUER_URI" => %r{\Ahttps://[^/\s]+/\S*\z},
  "OPENFINANCE_CA_OAUTH2_AUDIENCE" => /\A\S+\z/,
  "OPENFINANCE_CA_REQUIRED_SCOPE" => /\A\S+\z/,
  "OPENFINANCE_CA_FIRST_PARTY_CLIENT_IDS" => /\A\S+\z/,
  "OPENFINANCE_CA_AUTHORIZE_REQUIRED_ACR" => /\A\S+\z/
}.freeze
CONSENT_SECRET_KEYS = %w[OPENFINANCE_INTERNAL_JWT_HMAC_SECRET OPENFINANCE_INTERNAL_USERNAME OPENFINANCE_INTERNAL_PASSWORD].freeze

def admits_port?(rule, number, name)
  ports = rule["ports"] || []
  ports.empty? || ports.any? { |entry| [number, name].include?(entry["port"]) }
end

# Plain env values plus the data of every ConfigMap the container reads through envFrom.
def rendered_config(documents, workload_container)
  config = {}
  (workload_container["envFrom"] || []).each do |source|
    name = source.dig("configMapRef", "name")
    config.merge!(resource(documents, "ConfigMap", name).to_h.fetch("data", {})) if name
  end
  (workload_container["env"] || []).each { |entry| config[entry["name"]] = entry["value"] if entry.key?("value") }
  config
end

def consent_workload(documents)
  deployment = resource(documents, "Deployment", CONSENT_FULLNAME)
  [deployment, deployment && container(deployment, "service")]
end

assertion("D9", "consent management port") do |reasons|
  reasons << "expected 4 consent renders, found #{CONSENT_RENDERS.size}" unless CONSENT_RENDERS.size == 4
  CONSENT_RENDERS.each do |render, documents|
    deployment, service_container = consent_workload(documents)
    next reasons << "#{render}: Deployment #{CONSENT_FULLNAME} is not rendered" unless service_container
    management = { "name" => "management", "containerPort" => CONSENT_MANAGEMENT_PORT, "protocol" => "TCP" }
    unless (service_container["ports"] || []).include?(management)
      reasons << "#{render}: the service container has no port #{management.inspect}"
    end
    scrape_port = deployment.dig("spec", "template", "metadata", "annotations", "prometheus.io/port")
    unless scrape_port.nil? || scrape_port == CONSENT_MANAGEMENT_PORT.to_s
      reasons << "#{render}: prometheus.io/port is #{scrape_port.inspect}, expected \"#{CONSENT_MANAGEMENT_PORT}\""
    end
    service_port = { "name" => "management", "port" => CONSENT_MANAGEMENT_PORT, "targetPort" => "management", "protocol" => "TCP" }
    service = resource(documents, "Service", CONSENT_FULLNAME)
    unless service && (service.dig("spec", "ports") || []).include?(service_port)
      reasons << "#{render}: Service #{CONSENT_FULLNAME} has no port #{service_port.inspect}"
    end
    policy = resource(documents, "NetworkPolicy", CONSENT_FULLNAME)
    next reasons << "#{render}: NetworkPolicy #{CONSENT_FULLNAME} is not rendered" unless policy
    rules = (policy.dig("spec", "ingress") || []).select { |rule| admits_port?(rule, CONSENT_MANAGEMENT_PORT, "management") }
    reasons << "#{render}: no ingress rule admits the management port #{CONSENT_MANAGEMENT_PORT}" if rules.empty?
    rules.each do |rule|
      namespaces = (rule["from"] || []).map { |peer| peer_namespace(peer) }
      if namespaces.empty? || namespaces.include?(nil) || !(namespaces - SERVICES_MONITORING).empty?
        reasons << "#{render}: an ingress rule admits #{CONSENT_MANAGEMENT_PORT} from #{rule['from'].inspect}, not only the monitoring namespaces"
      end
      (SERVICES_MONITORING - namespaces).each do |namespace|
        reasons << "#{render}: the management port rule does not admit the monitoring namespace #{namespace}"
      end
    end
    next unless render.end_with?("-servicemonitor")
    monitors = resources(documents, "ServiceMonitor")
    next reasons << "#{render}: expected one ServiceMonitor, found #{monitors.size}" unless monitors.size == 1
    endpoints = (monitors.first.dig("spec", "endpoints") || []).map { |endpoint| [endpoint["port"], endpoint["path"]] }
    unless endpoints == [["management", "/actuator/prometheus"]]
      reasons << "#{render}: ServiceMonitor endpoints are #{endpoints.inspect}, expected only management /actuator/prometheus"
    end
  end
end

assertion("D9", "consent probes") do |reasons|
  CONSENT_RENDERS.each do |render, documents|
    _, service_container = consent_workload(documents)
    next reasons << "#{render}: Deployment #{CONSENT_FULLNAME} is not rendered" unless service_container
    { "startupProbe" => "/livez", "livenessProbe" => "/livez", "readinessProbe" => "/readyz" }.each do |probe, path|
      get = service_container.dig(probe, "httpGet") || {}
      unless get["path"] == path && get["port"] == "http"
        reasons << "#{render}: #{probe} is #{get.inspect}, expected #{path} on port http"
      end
    end
  end
end

assertion("D9", "consent required config") do |reasons|
  CONSENT_RENDERS.each do |render, documents|
    _, service_container = consent_workload(documents)
    next reasons << "#{render}: Deployment #{CONSENT_FULLNAME} is not rendered" unless service_container
    config = rendered_config(documents, service_container)
    CONSENT_REQUIRED_CONFIG.each do |key, expected|
      actual = config[key]
      matches = expected.is_a?(Regexp) ? actual.is_a?(String) && expected.match?(actual) : actual == expected
      reasons << "#{render}: #{key} is #{actual.inspect}, expected #{expected.inspect}" unless matches
    end
    (CONSENT_SECRET_KEYS & config.keys).each do |key|
      reasons << "#{render}: #{key} is rendered as a plain value; it must come only from the external Secret"
    end
    secrets = (service_container["envFrom"] || []).map { |source| source.dig("secretRef", "name") }.compact
    reasons << "#{render}: the container reads no external Secret through envFrom" if secrets.empty?
  end
end

# D9 (XD-14, XD-18; HLD § 21.1): on OpenShift, user-workload monitoring scrapes
# only ServiceMonitors, so the default OpenShift render of every deployable
# service carries exactly one, with the provider overlay's monitoring label,
# on the port that serves /actuator/prometheus: management for a release with
# a management port (consent), http otherwise. Without it neither the consent
# scrape nor openfinance_cache_fallback_total is collected there.
PROVIDER_MONITOR_LABELS = YAML.safe_load(File.read(File.join(chart_dir, "values-openshift.yaml")))
  .dig("observability", "serviceMonitor", "labels").freeze

assertion("D9", "OpenShift ServiceMonitors") do |reasons|
  reasons << "the provider values-openshift.yaml sets no ServiceMonitor labels" if PROVIDER_MONITOR_LABELS.to_h.empty?
  SERVICE_RENDERS.select { |name, _| name.end_with?("-openshift") }.each do |render, documents|
    service = render.delete_suffix("-openshift")
    values = YAML.safe_load(File.read(File.join(root_dir, "services", service, "deploy", "values.yaml")))
    port = values.dig("management", "port") ? "management" : "http"
    monitors = resources(documents, "ServiceMonitor")
    next reasons << "#{render}: expected one ServiceMonitor, found #{monitors.size}" unless monitors.size == 1
    monitor = monitors.first
    labels = monitor.dig("metadata", "labels") || {}
    PROVIDER_MONITOR_LABELS.to_h.each do |key, value|
      reasons << "#{render}: ServiceMonitor label #{key}=#{labels[key].inspect}, expected #{value.inspect}" unless labels[key] == value
    end
    endpoints = (monitor.dig("spec", "endpoints") || []).map { |endpoint| [endpoint["port"], endpoint["path"]] }
    unless endpoints == [[port, "/actuator/prometheus"]]
      reasons << "#{render}: ServiceMonitor endpoints are #{endpoints.inspect}, expected only #{port} /actuator/prometheus"
    end
    selector = monitor.dig("spec", "selector", "matchLabels") || {}
    target = resources(documents, "Service").find { |entry| selector.all? { |key, value| entry.dig("metadata", "labels", key) == value } }
    ports = target ? (target.dig("spec", "ports") || []).map { |entry| entry["name"] } : []
    reasons << "#{render}: the ServiceMonitor selects no Service with port #{port}" unless ports.include?(port)
  end
end

# The other standalone services keep Actuator on port http (no management port).
assertion("D9", "services without management port") do |reasons|
  SERVICE_RENDERS.reject { |name, _| name.start_with?("#{CONSENT_SERVICE}-") }.each do |render, documents|
    documents.each do |document|
      ports = case document["kind"]
              when "Deployment" then containers(document).flat_map { |entry| entry["ports"] || [] }
              when "Service" then document.dig("spec", "ports") || []
              else []
              end
      next unless ports.any? { |port| port["name"] == "management" }
      reasons << "#{render}: #{document['kind']} #{document.dig('metadata', 'name')} renders a management port"
    end
  end
end

# D12: with global.imagePolicy.requireDigest=true and every image pinned, every
# rendered container image is a digest reference, and each workload uses the
# digest configured for it (deployment doc § 3; HLD § 18.4).
assertion("D12", "digest policy") do |reasons|
  provider_image = "registry.example.com/open-finance/open-finance-provider@#{provider_digest}"
  connect_image = "registry.example.com/open-finance/kafka-connect-open-finance@#{connect_digest}"
  mirrored_tool = "registry.example.com/mirror/kafka-connect-open-finance@#{mirror_digest}"
  jmx_default = CHART_VALUES.dig("kafkaConnect", "jmxExporter", "image")
  {
    "kubernetes-digests" => [jmx_default, connect_image, connect_image],
    "openshift-digests" => [jmx_default, connect_image, connect_image],
    "kubernetes-mirrored" => ["registry.example.com/mirror/jmx-exporter@#{mirror_digest}", mirrored_tool, mirrored_tool]
  }.each do |render, (jmx_image, test_image, registration_image)|
    path = File.join(digest_dir, "#{render}.yaml")
    next reasons << "#{render}: nothing rendered" unless File.file?(path) && !File.zero?(path)
    documents = YAML.load_stream(File.read(path)).compact
    specs = pod_specs(documents)
    reasons << "#{render}: no pod specs rendered" if specs.empty?
    specs.each do |workload, spec|
      pod_images(spec).each do |name, image|
        reasons << "#{render}: #{workload} container #{name} uses #{image.inspect}, not a digest reference" unless image.to_s.match?(DIGEST_IMAGE)
      end
    end
    {
      ["Deployment", FULLNAME, "provider"] => provider_image,
      ["Deployment", "#{FULLNAME}-connect", "kafka-connect"] => connect_image,
      ["Deployment", "#{FULLNAME}-connect", "jmx-exporter"] => jmx_image,
      ["Job", REGISTRATION_JOB, "register"] => registration_image,
      ["Pod", "#{FULLNAME}-health-test", "health"] => test_image
    }.each do |(kind, name, container_name), expected|
      workload = resource(documents, kind, name)
      next reasons << "#{render}: #{kind} #{name} is not rendered" unless workload
      spec = kind == "Pod" ? workload["spec"] : workload.dig("spec", "template", "spec")
      actual = pod_images(spec).to_h[container_name]
      reasons << "#{render}: #{kind} #{name} container #{container_name} uses #{actual.inspect}, expected #{expected}" unless actual == expected
    end
  end
end

# Deployment-guide approval wording (ADR-015 § Compliance; HLD § 3.1). No ADR-015
# exception or go-live blocker of this release has been submitted to the ARB or
# Technology Risk, and the chart guards can check a record's fields but never an
# approval, so the guide is the control: these assertions keep it from naming
# the ARB alone, describing an approval that does not exist, or letting an
# operator approve one.
DEPLOYMENT_GUIDE = "docs/operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md".freeze
GUIDE_TEXT = File.read(File.join(root_dir, DEPLOYMENT_GUIDE))

# The body under a Markdown heading, up to the next heading of the same or a higher level.
def guide_section(text, heading)
  level = heading[/\A#+/].size
  lines = text.lines
  start = lines.index { |line| line.chomp == heading }
  return nil unless start
  stop = lines[(start + 1)..-1].index { |line| line.match?(/\A\#{1,#{level}} /) }
  lines[(start + 1)...(stop ? start + 1 + stop : lines.size)].join
end

# Every paragraph, list item and table row of the guide is one physical line.
def guide_passages(text)
  text.lines.map(&:strip).reject(&:empty?)
end

# Sentences of a passage; a table row is split into its cells first.
def guide_sentences(passage)
  cells = passage.start_with?("|") ? passage.split("|").map(&:strip).reject(&:empty?) : [passage]
  cells.flat_map { |cell| cell.split(/(?<=\.)\s+(?=[A-Z`*(])|;\s+/) }
end

def excerpt(text)
  text.length > 90 ? "#{text[0, 90]}..." : text
end

# Quoted text (old wording, a reviewer's mutant) is cited, not stated, and a
# parenthetical is an aside: neither ends a sentence or a clause. The skeleton
# blanks both, keeping every position, so a break found in it cuts the text.
QUOTED = /"[^"]*"|“[^”]*”|`[^`]*`/.freeze
SENTENCE_BREAK = /(?<=\.)\s+(?=[A-Z*(])|;\s+/.freeze
# A clause ends at ; : or a dash, and at a comma that starts a new clause (a
# determiner, pronoun, conjunction or subordinator follows), not at a list comma.
CLAUSE_BREAK = /[;:—]|,\s+(?=(?:the|a|an|this|that|these|those|it|its|they|their|we|you|and|but|so|then|which|who|where|while|because|although|though|otherwise|instead|unless|until|if|when|once|before|after)\b)/i.freeze

def blank(text, pattern)
  text.gsub(pattern) { |span| " " * span.length }
end

def skeleton(text)
  shape = text.gsub(QUOTED) { |span| "Q" + " " * (span.length - 1) }
  loop do
    nested = shape.gsub(/\([^()]*\)/) { |aside| "{" + " " * (aside.length - 2) + "}" }
    break if nested == shape
    shape = nested
  end
  shape.tr("{}", "()")
end

# [stated text, skeleton] of each sentence of a passage; a table row is split
# into its cells first. Quoted spans are blanked in the stated text.
def stated_sentences(passage)
  stated = blank(passage, QUOTED)
  shape = skeleton(passage)
  cells = passage.start_with?("|") ? passage.to_enum(:scan, /[^|]+/).map { Regexp.last_match.offset(0) } : [[0, passage.length]]
  cells.flat_map do |from, to|
    cuts = shape[from...to].to_enum(:scan, SENTENCE_BREAK).map { Regexp.last_match.offset(0).map { |at| at + from } }
    [from, *cuts.flatten, to].each_slice(2).map { |first, last| [stated[first...last], shape[first...last]] }
                             .reject { |text, _| text.strip.empty? }
  end
end

# The clauses of one stated sentence, cut at the clause breaks of its skeleton.
def clauses(text, shape)
  cuts = shape.to_enum(:scan, CLAUSE_BREAK).map { Regexp.last_match.end(0) }
  [0, *cuts, text.length].each_cons(2).map { |first, last| text[first...last] }
end

# K8S-03: a production-like release may disable NetworkPolicy only with an
# ADR-015 exception that the ARB and Technology Risk approved. Every passage on
# networkPolicy.disabledException names both approvers, never "ARB-approved"
# alone, and § 6 says that the chart cannot check the approval and that no
# operator, release manager or change record can approve one.
assertion("K8S-03", "NetworkPolicy exception approvers in the deployment guide") do |reasons|
  passages = guide_passages(GUIDE_TEXT).select { |passage| passage.include?("networkPolicy.disabledException") }
  next reasons << "#{DEPLOYMENT_GUIDE} never mentions networkPolicy.disabledException" if passages.empty?
  passages.each do |passage|
    reasons << "'#{excerpt(passage)}' does not name the ARB as an approver" unless passage.match?(/\bARB\b/)
    reasons << "'#{excerpt(passage)}' does not name Technology Risk as an approver (HLD § 3.1)" unless passage.include?("Technology Risk")
    reasons << "'#{excerpt(passage)}' calls the exception ARB-approved, which leaves out Technology Risk" if passage.include?("ARB-approved")
  end
  section = guide_section(GUIDE_TEXT, "## 6. Kubernetes Deployment").to_s
  rule = guide_passages(section).find { |passage| passage.include?("networkPolicy.disabledException") }.to_s
  reasons << "§ 6 does not say that the chart cannot check the exception's approval" unless rule.include?("cannot check the approval")
  unless rule.match?(/An operator, a release manager or a change record cannot approve/)
    reasons << "§ 6 does not say that no operator, release manager or change record can approve the exception"
  end
end

# P-16 (API-SEC-01 residual): the consent service accepts any RSA or EC DPoP
# proof algorithm, so a deployment value can re-admit RS256. The guide keeps the
# FAPI 2.0 default and makes every override outside PS256 and ES256 wait for an
# approved ADR-015 exception. ADR-015 § Compliance needs ARB approval for every
# exception, so the ARB and Information Security approve before the override is
# used in any environment, and Technology Risk (HLD § 3.1) also before it is
# used in a production-like one. No sentence about an override may omit the
# exception, and no clause that names the ARB may limit it to production. The
# P-16 rows of traceability sections 7 and 9.7 follow the same rule.
P16_TRACEABILITY = "docs/architecture/open-finance/REMEDIATION_TRACEABILITY_FFE83796.md".freeze

assertion("P-16", "DPoP proof-algorithm override needs an approved exception") do |reasons|
  passages = guide_passages(GUIDE_TEXT).select { |passage| passage.include?("OPENFINANCE_CA_DPOP_PROOF_ALGORITHMS") }
  next reasons << "#{DEPLOYMENT_GUIDE} never mentions OPENFINANCE_CA_DPOP_PROOF_ALGORITHMS" if passages.empty?
  # The § 13 runtime contract states the whole rule; every other passage (the
  # § 12.1 precondition) must name P-16 and its three approvers.
  contract = guide_passages(guide_section(GUIDE_TEXT, "## 13. Standalone Bounded-Context Services").to_s)
  rules = passages & contract
  reasons << "§ 13 does not state the OPENFINANCE_CA_DPOP_PROOF_ALGORITHMS rule" if rules.empty?
  rows = guide_passages(File.read(File.join(root_dir, P16_TRACEABILITY))).select { |passage| passage.start_with?("| P-16 ") }
  reasons << "#{P16_TRACEABILITY} has no P-16 row in section 7 and section 9.7" if rows.size < 2
  approvers = [/\bARB\b/, /Technology Risk/, /Information Security/]
  passages.each do |passage|
    patterns = if rules.include?(passage)
                 [/P-16/, *approvers, /`PS256`, `ES256`/, /RS256/,
                  /an operator, a release manager or a change record cannot approve/]
               else
                 [/P-16/, *approvers]
               end
    patterns.each do |pattern|
      reasons << "'#{excerpt(passage)}' does not state #{pattern.source}" unless passage.match?(pattern)
    end
    guide_sentences(passage).select { |sentence| sentence.match?(/\boverrid/i) }.each do |sentence|
      next if sentence.match?(/P-16|\bexception\b/)
      reasons << "'#{excerpt(sentence)}' allows a DPoP algorithm override without the P-16 exception"
    end
  end
  rules.each do |rule|
    stated = skeleton(rule)
    unless stated.match?(/\bARB\b[^.;,]*\bmust approve the exception before the override is used in any environment\b/)
      reasons << "§ 13 does not require the ARB's approval before the override is used in any environment (ADR-015 § Compliance)"
    end
    unless stated.match?(/Technology Risk[^.;,]*\bmust also approve it before the override is used in a production-like environment\b/)
      reasons << "§ 13 does not require Technology Risk's approval before the override is used in a production-like environment (HLD § 3.1)"
    end
  end
  rows.each do |row|
    [*approvers, /\b(?:every|any) environment\b/].each do |pattern|
      reasons << "#{P16_TRACEABILITY} row '#{excerpt(row)}' does not state #{pattern.source}" unless row.match?(pattern)
    end
  end
  (passages + rows).each do |passage|
    stated_sentences(passage).each do |text, shape|
      clauses(text, shape).select { |clause| clause.match?(/\bARB\b/) && clause.match?(/production/i) }.each do |clause|
        reasons << "'#{excerpt(clause.strip.squeeze(' '))}' limits the ARB's approval of the P-16 exception to production; ADR-015 § Compliance needs it in every environment"
      end
    end
  end
end

# The ADR-015 exception records of the guide (tables with a Deviation row):
# XD-24(b) Connect REST in § 6 and P-07 DLT audit principal in § 8.1.
def exception_records(text)
  text.lines.chunk_while { |line, following| line.lstrip.start_with?("|") && following.lstrip.start_with?("|") }
      .select { |chunk| chunk.any? { |line| line.match?(/\A\s*\| Deviation \|/) } }
      .map do |chunk|
        chunk.map { |line| line.strip.split("|").map(&:strip).reject(&:empty?) }
             .select { |cells| cells.size >= 2 }
             .to_h { |cells| [cells[0], cells[1..].join(" | ")] }
      end
end

# G-45 (ADR-015 § Compliance; HLD § 3.1): every exception record names the ARB
# and Technology Risk as approvers, leaves the expiry date unset until the
# approval record fixes it (at most two sprints after approval), and is pending
# with no request submitted. Nothing may call it accepted, approved, granted or
# escalated.
EXPIRY_DATE = /\b\d{1,4}[-\/.]\d{1,2}[-\/.]\d{1,4}\b|\b(?:19|20)\d{2}\b|\bQ[1-4]\b|\b(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|June?|July?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\b/.freeze

assertion("G-45", "ADR-015 exception records are pending") do |reasons|
  records = exception_records(GUIDE_TEXT)
  { "Connect REST" => "XD-24(b) Connect REST (§ 6)", "DLT audit listener" => "P-07 DLT audit principal (§ 8.1)" }.each do |marker, name|
    reasons << "#{DEPLOYMENT_GUIDE} has no exception record for #{name}" unless records.any? { |record| record["Deviation"].to_s.include?(marker) }
  end
  records.each do |record|
    name = excerpt(record["Deviation"].to_s)
    ["Owner", "Approvers", "Compensating controls", "Residual risk", "Expiry", "Status"].each do |row|
      reasons << "record '#{name}' has no #{row} row" unless record.key?(row)
    end
    approvers = record["Approvers"].to_s
    reasons << "record '#{name}' does not name the ARB and Technology Risk as approvers" unless approvers.match?(/\bARB\b/) && approvers.include?("Technology Risk")
    expiry = record["Expiry"].to_s
    unless expiry.start_with?("Not set.") && expiry.include?("in the approval record at approval") && expiry.include?("at most two sprints")
      reasons << "record '#{name}' Expiry does not say that the expiry date is not set and is fixed in the approval record at approval, at most two sprints later"
    end
    # Any date form sets an expiry: an ISO or numeric date, a year, a month
    # name or a quarter ("31 December 2026", "Q1 2027", "31/12/2026").
    dated = expiry[EXPIRY_DATE]
    reasons << "record '#{name}' Expiry sets a date before any approval: '#{dated}'" if dated
    status = record["Status"].to_s
    reasons << "record '#{name}' Status is not 'Pending — request not yet submitted.'" unless status.start_with?("Pending — request not yet submitted.")
    reasons << "record '#{name}' Status does not say it is not accepted until the ARB and Technology Risk approve it" unless status.include?("not accepted until the ARB and Technology Risk approve it")
    claimed = status.gsub(/not accepted until[^.]*\./, "")[/\b(?:accepted|approved|granted|waived|escalated)\b/i]
    reasons << "record '#{name}' Status describes the exception as #{claimed}" if claimed
  end
end

# AIS-RUNTIME (cluster E hand-off; HLD § 6.5, § 15.3 and § 20; P-05): § 13.2
# states the account-information runtime contract exactly as each service's
# application.yml configures it. The MongoDB URI variables and their localhost
# defaults (unset, the service starts against localhost instead of failing
# closed), the Redis URL and the two Redis budgets come from the files, so a
# renamed variable or a changed default fails the gate until the guide follows:
# each is compared with the cells of its own table row.
AIS_SERVICES = {
  "BM" => ["openfinance-banking-metadata-service", "bankingmetadata"],
  "BFD" => ["openfinance-business-financial-data-service", "businessfinancialdata"],
  "PFD" => ["openfinance-personal-financial-data-service", "personalfinancialdata"]
}.freeze
AIS_SECTION = "### 13.2 Account-Information Services Runtime Contract".freeze

assertion("AIS-RUNTIME", "account-information runtime contract matches application.yml") do |reasons|
  section = guide_section(GUIDE_TEXT, AIS_SECTION)
  next reasons << "#{DEPLOYMENT_GUIDE} has no section '#{AIS_SECTION}'" unless section
  AIS_SERVICES.each do |ctx, (service, context)|
    config = YAML.safe_load(File.read(File.join(root_dir, "services", service, "src/main/resources/application.yml"))) || {}
    {
      "spring.mongodb.uri" => config.dig("spring", "mongodb", "uri"),
      "spring.data.redis.url" => config.dig("spring", "data", "redis", "url"),
      "spring.data.redis.timeout" => config.dig("spring", "data", "redis", "timeout"),
      "spring.data.redis.connect-timeout" => config.dig("spring", "data", "redis", "connect-timeout"),
      "openfinance.#{context}.cache.command-timeout" => config.dig("openfinance", context, "cache", "command-timeout")
    }.each do |key, value|
      variable, default = /\A\$\{([A-Z0-9_]+):([^}]*)\}\z/.match(value.to_s)&.captures
      next reasons << "#{service} application.yml #{key} is not a ${VARIABLE:default} placeholder: #{value.inspect}" unless variable
      named = key == "spring.mongodb.uri" ? variable : variable.sub(/\AOPENFINANCE_#{ctx}_/, "OPENFINANCE_<CTX>_")
      reasons << "#{service} #{key} variable #{variable} does not start with OPENFINANCE_#{ctx}_" unless variable.start_with?("OPENFINANCE_#{ctx}_")
      generic_key = key.sub(".#{context}.", ".<context>.")
      reasons << "§ 13.2 does not name #{generic_key}" unless section.include?("`#{generic_key}`")
      # The variable and its default are checked in their own table row (the
      # service's MongoDB row, or the Redis row of the setting), cell by cell,
      # so a default that another row also states cannot stand in for it.
      marker = key == "spring.mongodb.uri" ? "`#{variable}`" : "`#{generic_key}`"
      rows = guide_passages(section).select { |passage| passage.start_with?("|") && passage.include?(marker) }
      next reasons << "§ 13.2 has #{rows.size} table rows for #{marker} (#{service} #{key}), expected exactly 1" unless rows.size == 1
      cells = rows.first.split("|").map(&:strip).reject(&:empty?)
      reasons << "§ 13.2 row for #{marker} names #{cells[1].inspect}, not `#{named}` (#{service} #{key})" unless cells[1] == "`#{named}`"
      unless cells[2] == "`#{default}`"
        reasons << "§ 13.2 row for #{marker} states the default #{cells[2].inspect}, but #{service} application.yml sets `#{default}` (#{key})"
      end
    end
    values = YAML.safe_load(File.read(File.join(root_dir, "services", service, "deploy", "values.yaml"))) || {}
    secret = values.dig("existingSecret", "name").to_s
    reasons << "§ 13.2 does not name the #{service} Secret #{secret.inspect}" if secret.empty? || !section.include?("`#{secret}`")
    (values["config"] || {}).each_key do |name|
      reasons << "#{service} deploy/values.yaml config sets #{name}, which carries credentials and belongs in the Secret" if name.match?(/_(?:MONGODB_URI|REDIS_URL)\z/)
    end
  end
  [/does not fail closed/, /P-05/, /refuses to start/, /`OPENFINANCE_<CTX>_REDIS_TIMEOUT` is no longer read/,
   /`spring\.data\.mongodb\.uri` is no longer read/, /`networkPolicy\.egressNamespaces`/, /admits TCP 443 only/,
   /`networkPolicy\.identityEgress` is only for the identity provider's OIDC discovery and JWKS/,
   /any port from 1 to 65535, so it would admit such an endpoint/, /Never use it for MongoDB or Redis/].each do |pattern|
    reasons << "§ 13.2 does not state #{pattern.source}" unless section.match?(pattern)
  end
  # identityEgress admits any port to its CIDRs (the services gate render below
  # proves it), so "no chart value" holds only for the values meant for MongoDB
  # and Redis.
  guide_passages(section).flat_map { |passage| guide_sentences(passage) }.grep(/\bno chart value\b/i).each do |sentence|
    next if sentence.include?("meant for these dependencies")
    reasons << "§ 13.2 '#{excerpt(sentence)}' says that no chart value admits the endpoint, but networkPolicy.identityEgress would"
  end
end

# G-44 (remediation traceability § 7 and § 9.7): § 12.1 lists every pending
# approval and go-live blocker as an unchecked precondition, so an operator's
# production approval cannot miss one. The list is the union of this floor and
# every P-id that traceability § 7 and § 9.7 record, so a new pending item fails
# the gate until the guide lists it; a row of either section with another id
# form must still map to a § 12.1 item, which names the row's approvers. Every
# traceability § 8.4 limitation marked "before production" is § 12 evidence.
# Nothing is ticked in the guide.
PRODUCTION_PRECONDITIONS = ((1..19).map { |number| format("P-%02d", number) } + %w[K8S-03 MIN-B-FUNDS-HOLD]).freeze
TRACEABILITY = "docs/architecture/open-finance/REMEDIATION_TRACEABILITY_FFE83796.md".freeze
PENDING_LIST = "### 12.1 Pending Approvals and Go-Live Blockers".freeze
TRACE_ID = /\b[A-Z][A-Z0-9]*(?:-[A-Z0-9]+)+\b/.freeze
TRACE_APPROVERS = {
  "the ARB" => /\bARB\b/, "Technology Risk" => /Technology Risk/i, "Information Security" => /Information Security/i,
  "Data Protection" => /Data Protection/i, "Compliance" => /(?<!§ )\bCompliance\b/, "the product owner" => /product owner/i,
  "contract governance" => /contract governance/i, "the core-banking owner" => /core-banking owner/i,
  "the repository owner" => /repository owner/i, "the HLD owner" => /HLD owner/i
}.freeze

assertion("G-44", "production gate lists every pending approval and go-live blocker") do |reasons|
  gate = guide_section(GUIDE_TEXT, "## 12. Production Gate")
  next reasons << "#{DEPLOYMENT_GUIDE} has no section '## 12. Production Gate'" unless gate
  list = guide_section(GUIDE_TEXT, PENDING_LIST)
  next reasons << "§ 12 has no subsection '#{PENDING_LIST}'" unless list
  trace = File.read(File.join(root_dir, TRACEABILITY))
  pending = guide_section(trace, "## 7. Pending Decisions and Proposed Risk Exceptions")
  blockers = guide_section(trace, "### 9.7 Go-live blockers and pending approvals")
  reasons << "#{TRACEABILITY} has no section 7 'Pending Decisions and Proposed Risk Exceptions'" unless pending
  reasons << "#{TRACEABILITY} has no section 9.7 'Go-live blockers and pending approvals'" unless blockers
  recorded = pending.to_s.scan(/^\| (P-\d+) \|/).flatten | blockers.to_s.scan(/\bP-\d+\b/)
  (PRODUCTION_PRECONDITIONS | recorded).each do |id|
    next if list.match?(/^- \[ \] \*\*#{Regexp.escape(id)}\*\* /)
    reasons << "§ 12.1 does not list #{id} as an unchecked precondition ('- [ ] **#{id}** ...')"
  end
  # Every row of section 7 (by its Id) and of section 9.7 (by the ids its Item
  # cell names, or else by a § 12.1 item that names one of them, as P-15 names
  # DDD-05) maps to a § 12.1 precondition, whatever its id form, and that
  # precondition names every approver that the row names.
  preconditions = list.scan(/^- \[ \] \*\*(\S+)\*\* (.*)$/).to_h
  rows = pending.to_s.lines.grep(/^\| (?!Id \|)[A-Z][A-Z0-9]*(?:-[A-Z0-9]+)+ \|/).map { |line| ["section 7", line, 0, 2] } +
         blockers.to_s.lines.grep(/^\| (?!Item \|)(?!---)/).map { |line| ["section 9.7", line, 0, 3] }
  rows.each do |where, line, item_cell, approver_cell|
    cells = line.strip.split("|").map(&:strip).reject(&:empty?)
    ids = cells[item_cell].to_s.scan(TRACE_ID).uniq
    ids = ids.first(1) if where == "section 7"
    targets = ids & preconditions.keys
    targets = preconditions.select { |_, text| ids.any? { |id| text.match?(/\b#{Regexp.escape(id)}\b/) } }.keys if targets.empty?
    next reasons << "traceability #{where} row '#{excerpt(cells[item_cell].to_s)}' (#{ids.join(', ')}) has no unchecked precondition in § 12.1" if targets.empty?
    TRACE_APPROVERS.select { |_, pattern| cells[approver_cell].to_s.match?(pattern) }.each do |approver, pattern|
      targets.reject { |id| preconditions[id].match?(pattern) }.each do |id|
        reasons << "§ 12.1 #{id} does not name #{approver}, an approver that traceability #{where} names for it"
      end
    end
  end
  # Every traceability § 8.4 limitation that must be run before production is
  # evidence that § 12 asks for by its number (traceability § 8.4 #<n>).
  limits = guide_section(trace, "### 8.4 Known limitations of the evidence")
  reasons << "#{TRACEABILITY} has no section 8.4 'Known limitations of the evidence'" unless limits
  limits.to_s.lines.grep(/^\| \d+ \|/).each do |line|
    cells = line.strip.split("|").map(&:strip).reject(&:empty?)
    next unless cells.last.to_s.match?(/before production/i)
    reasons << "§ 12 does not ask for traceability § 8.4 ##{cells.first} ('#{excerpt(cells[1])}'), which must run before production" unless gate.include?("traceability § 8.4 ##{cells.first}")
  end
  gate.scan(/^\s*- \[[xX]\] .*$/).each { |line| reasons << "§ 12 ticks a precondition in the guide: #{excerpt(line.strip)}" }
  reasons << "§ 12.1 does not tie P-15 to DDD-05" unless list.match?(/^- \[ \] \*\*P-15\*\* .*DDD-05/)
  unless list.include?("None of the items below is approved or decided, and none has been submitted")
    reasons << "§ 12.1 does not say that none of its items is approved or submitted"
  end
  reasons << "§ 12.1 does not forbid ticking an item in the guide" unless list.include?("never tick an item in this guide")
  reasons << "§ 12 does not require every § 12.1 precondition as approval evidence" unless gate.include?("Every precondition of § 12.1")
end

# G-44 wording (ADR-015 § Compliance; HLD § 3.1): nothing has been submitted to
# the ARB or Technology Risk. In every operations document under docs/operations
# and in the remediation traceability document, no sentence that speaks of an
# approval, an exception or a pending item (P-07, P-16, XD-24(b), the
# NetworkPolicy exception and every other) may call it escalated, accepted,
# approved, granted, waived or signed off, by an auxiliary ("has been
# approved"), by a named approver ("the ARB approved", "Technology Risk signed
# off") or as "approved by"; let an operator, a release manager, a change
# record or a responder approve, accept or waive it, with or without a modal
# ("may accept", "Operators accept"); or name the ARB without Technology Risk
# for an ADR-015 exception. Negation and conditions are judged near the verb,
# in its own clause: a negation within the 10 words before it ("no operator or
# change record can accept it", "is not accepted until ...") clears any claim,
# and a condition in the clause ("unless ... an exception that the ARB and
# Technology Risk have approved") clears an approval claim but never
# "escalated" or a self-approval: "If no approver answers within one sprint,
# the on-call operator may accept the P-07 exception" fails. An aside before the
# match does not count. Quoted text (old wording, reviewer mutants) is cited,
# not stated, and is not judged. These are
# wording patterns, so a reworded claim can still pass; review stays the control.
WORDING_DOCUMENTS = (Dir.glob(File.join(root_dir, "docs/operations/**/*.md")).sort.map { |path| path.delete_prefix("#{root_dir}/") } +
                     ["docs/architecture/open-finance/REMEDIATION_TRACEABILITY_FFE83796.md"]).freeze
APPROVAL_CONTEXT = /\bARB\b|Technology Risk|Information Security|\bexception\b|approv|accept|waive|sign(?:ed)?[- ]off|escalat|\bP-\d{2}\b|XD-24|K8S-03|product owner/i.freeze
NEGATION = /\b(?:no|not|never|cannot|none|nothing|nobody|neither|nor|without)\b|n't\b/i.freeze
CONDITION = /\b(?:unless|only|if|when|once|until|before|after|whether)\b/i.freeze
APPROVER = /\bARB\b|Architecture Review Board|Technology Risk|Information Security|Data Protection|\bCompliance\b|product owner|contract governance|core-banking owner|HLD owner|\bapprovers?\b/i.freeze
APPROVAL_WORD = /(?:accepted|approved|granted|waived|signed off)/i.freeze
APPROVAL_CLAIMS = [
  /\b(?:is|are|was|were|has|have|had|now|already)\s+(?:(?:been|now|already|also)\s+)*#{APPROVAL_WORD.source}\b/i,
  /(?:#{APPROVER.source})(?:\s*\([^()]*\))?\s+(?:(?:has|have|had)\s+)?(?:(?:both|also|already|now)\s+)*#{APPROVAL_WORD.source}\b/i,
  /\b#{APPROVAL_WORD.source}\s+by\b/i
].freeze
ESCALATED = /\bescalated\b/i.freeze
SELF_APPROVAL = [
  /\b(?:operators?|release managers?|change records?|on-call(?:\s+operators?)?|responders?|you)\b[^.;|]{0,60}?\b(?:may|can|could|should|must|will|shall)\s+(?:also\s+)?(?:approve|accept|waive|self-approve|sign off)\b/i,
  /\b(?:operators?|release managers?|change records?|on-call(?:\s+operators?)?|responders?)\s+(?:\w+\s+){0,2}?(?:approve|accept|waive|sign off)s?\b/i,
  /\b(?:record|treat|log|mark|list)\w*\b[^.;|]*?\bas an? (?:accepted|approved)\b/i,
  /\b(?:accept|approve)s?\s+(?:it|them|the exception)\s+(?:yourself|themselves|on (?:their|your) own)\b/i,
  /\bself-approv/i
].freeze

# The clause of a match: from the last clause break of the skeleton before it
# to the end of the match. An aside in it, such as "(no CI job runs it)", is
# blanked, so its words neither negate nor condition the claim; only the
# parenthetical that holds the start of the match, if any, is kept.
def clause_of(text, shape, match)
  start = shape[0...match.begin(0)].to_enum(:scan, CLAUSE_BREAK).map { Regexp.last_match.end(0) }.last || 0
  open_parens = []
  text[0...match.begin(0)].each_char.with_index do |char, index|
    open_parens << index if char == "("
    open_parens.pop if char == ")" && !open_parens.empty?
  end
  kept = if open_parens.empty?
           (0...0)
         else
           close = text.index(")", match.begin(0)) || text.length
           (open_parens.last..close)
         end
  (start...match.end(0)).map { |index| kept.cover?(index) ? text[index] : shape[index] }.join
end

def negated_near?(text, shape, match)
  clause_of(text, shape, match).split.last(10 + match[0].split.size).join(" ").match?(NEGATION)
end

def matches(text, pattern)
  text.to_enum(:scan, pattern).map { Regexp.last_match }
end

assertion("G-44", "operations documents describe no approval and allow no self-approval") do |reasons|
  WORDING_DOCUMENTS.each do |document|
    passages = guide_passages(File.read(File.join(root_dir, document))).select { |passage| passage.match?(APPROVAL_CONTEXT) }
    passages.flat_map { |passage| stated_sentences(passage) }.each do |text, shape|
      sentence = excerpt(text.strip.squeeze(" "))
      matches(text, ESCALATED).reject { |match| negated_near?(text, shape, match) }.each do
        reasons << "#{document}: '#{sentence}' describes an approval, exception or blocker as escalated, although nothing was submitted"
      end
      APPROVAL_CLAIMS.flat_map { |pattern| matches(text, pattern) }.each do |match|
        next if negated_near?(text, shape, match) || clause_of(text, shape, match).match?(CONDITION)
        reasons << "#{document}: '#{sentence}' describes an approval or exception as '#{match[0].strip.squeeze(' ')}'"
      end
      SELF_APPROVAL.flat_map { |pattern| matches(text, pattern) }.reject { |match| negated_near?(text, shape, match) }.each do
        reasons << "#{document}: '#{sentence}' lets an operator, a release manager or a change record approve or accept it"
      end
      if text.match?(/\bARB\b/) && text.match?(/ADR-015|\bexception\b/i) && !text.include?("Technology Risk")
        reasons << "#{document}: '#{sentence}' names the ARB but not Technology Risk for an ADR-015 exception (HLD § 3.1)"
      end
    end
  end
  reasons.uniq!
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
