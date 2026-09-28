#!/usr/bin/env bash
# Open Finance observability, local-parity and Connect runtime gate.
#
# 1. Static assertions (ruby, no Docker): compose parity with the chart,
#    connector-definition guards and pinned gate images.
# 2. Docker-backed evidence, always with `--pull never --network none`:
#    promtool rule checks and rule unit tests, amtool check-config,
#    alloy validate, the Connect image tooling probe (sh and curl for the
#    registration hook and the Helm test) and the Debezium Connect
#    entrypoint probe.
#
# Every failure is reported as "D<n>: <assertion>: <reason>". Docker evidence is
# mandatory: when Docker or a pinned image is missing the gate FAILS. Only a
# local, non-CI run may set ALLOW_MISSING_DOCKER_EVIDENCE=true to skip it, and
# such a run is not production gate evidence.
#
# Requirements: docs/architecture/OPEN_FINANCE_DDD_EVENTING_PRINCIPLES.md § 10,
# docs/operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md § 12 and
# ADR-015 Decision 8.
#
# Some assertions read files owned by other workstreams (connector definitions,
# SMT image). The gate is expected to pass only after the Connect client and
# override contract (XD-05) and the image user contract (XD-20) are merged and
# the SMT jar is built.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHART="${ROOT_DIR}/open-finance-context/open-finance-infrastructure/helm/open-finance-provider"
VERIFY_VALUES="${CHART}/ci/verify-values.yaml"
WORK_DIR="$(mktemp -d)"
K8S_RENDER="${WORK_DIR}/kubernetes.yaml"
PROBE_OUTPUT="${WORK_DIR}/connect-entrypoint-probe.txt"

# Gate images are pinned to the versions of the local reference stack
# (docker-compose.yml); the static assertions fail when they drift apart.
PROMETHEUS_IMAGE="prom/prometheus:v3.12.0"
ALERTMANAGER_IMAGE="prom/alertmanager:v0.30.1"
ALLOY_IMAGE="grafana/alloy:v1.18.0"
DEBEZIUM_CONNECT_IMAGE="quay.io/debezium/connect:3.6.0.Final"
POSTGRES_IMAGE="postgres:15-alpine"
POSTGRES_EXPORTER_IMAGE="prometheuscommunity/postgres-exporter:v0.17.1"

# promtool rule unit tests, relative to monitoring/prometheus. Each listed file
# must exist; changes that add alert rules add their tests here.
PROMTOOL_RULE_TESTS=(
  rules/tests/open-finance-alerts.test.yml
)

# Containers started by the exporter scrape probe; only these are removed.
GATE_CONTAINERS=()

cleanup() {
  if [[ "${#GATE_CONTAINERS[@]}" -gt 0 ]]; then
    docker rm -f "${GATE_CONTAINERS[@]}" >/dev/null 2>&1 || true
  fi
  rm -rf "${WORK_DIR}"
}
trap cleanup EXIT

for command in helm ruby; do
  command -v "${command}" >/dev/null || {
    echo "Required command is missing: ${command}" >&2
    exit 1
  }
done

helm template open-finance-provider "${CHART}" \
  --namespace open-finance \
  --values "${VERIFY_VALUES}" >"${K8S_RENDER}"

status=0

echo "==> Static observability and parity assertions"
ruby - "${ROOT_DIR}" "${K8S_RENDER}" "${PROMETHEUS_IMAGE}" "${ALERTMANAGER_IMAGE}" \
  "${ALLOY_IMAGE}" "${DEBEZIUM_CONNECT_IMAGE}" "${POSTGRES_IMAGE}" "${POSTGRES_EXPORTER_IMAGE}" \
  "${PROMTOOL_RULE_TESTS[*]}" <<'RUBY' || status=1
require "json"
require "yaml"

root, render_path, prometheus_image, alertmanager_image, alloy_image, debezium_image, postgres_image,
  postgres_exporter_image, promtool_rule_tests = ARGV

$failures = []

# Runs one named assertion; every reason it collects is reported as
# "<finding>: <assertion>: <reason>".
def assertion(finding, name)
  reasons = []
  yield reasons
  reasons.each { |reason| $failures << "#{finding}: #{name}: #{reason}" }
end

def read(root, path)
  File.read(File.join(root, path))
end

COMPOSE = YAML.safe_load(read(root, "docker-compose.yml"), aliases: true)
EVENTING_COMPOSE = YAML.safe_load(read(root, "docker-compose.open-finance-eventing.yml"), aliases: true)
RENDER = YAML.load_stream(File.read(render_path)).compact

def compose_service(compose, name)
  compose.fetch("services").fetch(name)
end

assertion("GATE", "pinned image parity") do |reasons|
  {
    "docker-compose.yml prometheus" => [compose_service(COMPOSE, "prometheus")["image"], prometheus_image],
    "docker-compose.yml alertmanager" => [compose_service(COMPOSE, "alertmanager")["image"], alertmanager_image],
    "docker-compose.yml alloy" => [compose_service(COMPOSE, "alloy")["image"], alloy_image],
    "docker-compose.yml kafka-connect" => [compose_service(COMPOSE, "kafka-connect")["image"], debezium_image],
    "docker-compose.yml postgres" => [compose_service(COMPOSE, "postgres")["image"], postgres_image],
    "docker-compose.yml postgres-exporter" => [compose_service(COMPOSE, "postgres-exporter")["image"], postgres_exporter_image],
    "docker-compose.open-finance-eventing.yml opf-kafka-connect" =>
      [compose_service(EVENTING_COMPOSE, "opf-kafka-connect")["image"], debezium_image]
  }.each do |where, (actual, pinned)|
    reasons << "#{where} uses #{actual.inspect}, the gate pins #{pinned}" unless actual == pinned
  end
  base_images = read(root, "integration-context/kafka-connect-open-finance-smt/Dockerfile")
    .lines.grep(/\A\s*FROM\s+/i).map { |line| line.split[1] }
  unless base_images.last == debezium_image
    reasons << "the Connect image is built FROM #{base_images.last.inspect}, the probe uses #{debezium_image}"
  end
end

def chart_connect_env
  connect = RENDER.find do |document|
    document["kind"] == "Deployment" && document.dig("metadata", "name").to_s.end_with?("-connect")
  end
  worker = connect.dig("spec", "template", "spec", "containers").find { |candidate| candidate["name"] == "kafka-connect" }
  worker.fetch("env").map { |entry| [entry["name"], entry["value"]] }.to_h
end

# D9: the local Connect workers enforce the same connector restrictions and
# producer defaults as the chart, and publish REST on the loopback interface only.
assertion("D9", "compose parity") do |reasons|
  chart = chart_connect_env
  parity = %w[
    CONNECT_CONNECTOR_CLIENT_CONFIG_OVERRIDE_POLICY CONNECT_CONFIG_PROVIDERS_ENV_PARAM_ALLOWLIST_PATTERN
    CONNECT_PRODUCER_ACKS CONNECT_PRODUCER_ENABLE_IDEMPOTENCE CONNECT_PRODUCER_COMPRESSION_TYPE
    CONNECT_PRODUCER_BATCH_SIZE CONNECT_PRODUCER_LINGER_MS
  ]
  {
    "docker-compose.yml kafka-connect" => compose_service(COMPOSE, "kafka-connect"),
    "docker-compose.open-finance-eventing.yml opf-kafka-connect" => compose_service(EVENTING_COMPOSE, "opf-kafka-connect")
  }.each do |where, service|
    environment = service.fetch("environment", {})
    parity.each do |name|
      # Compose escapes a literal "$" as "$$".
      actual = environment[name].nil? ? nil : environment[name].to_s.gsub("$$", "$")
      reasons << "#{where}: #{name} is #{actual.inspect}, the chart renders #{chart[name].inspect}" unless actual == chart[name]
    end
    reasons << "#{where}: the override policy must be None" unless environment["CONNECT_CONNECTOR_CLIENT_CONFIG_OVERRIDE_POLICY"] == "None"
    (service["ports"] || []).each do |port|
      loopback = port.is_a?(Hash) ? port["host_ip"] == "127.0.0.1" : port.to_s.start_with?("127.0.0.1:")
      reasons << "#{where}: port #{port.inspect} is not bound to 127.0.0.1" unless loopback
    end
  end
end

# D9 (XD-05): with override policy None, no connector definition may carry a
# client override. Reads connector definitions owned by the connector workstream.
assertion("D9", "producer.override guard") do |reasons|
  override = /\A(producer|consumer|admin)\.override\./
  definitions = {}
  RENDER.select { |document| document["kind"] == "ConfigMap" && document.dig("metadata", "name").to_s.end_with?("-connector") }
    .each do |config_map|
      (config_map["data"] || {}).each do |key, json|
        definitions["chart #{config_map.dig('metadata', 'name')}/#{key}"] = JSON.parse(json)
      end
    end
  Dir.glob(File.join(root, "infrastructure/kafka-connect/connectors/*.json")).sort.each do |path|
    definitions[path.sub("#{root}/", "")] = JSON.parse(File.read(path))
  end
  consent = "services/openfinance-consent-authorization-service/deploy/debezium-connector.json"
  definitions[consent] = JSON.parse(read(root, consent)).fetch("config")
  reasons << "no connector definitions were found" if definitions.empty?
  definitions.each do |where, config|
    config.keys.grep(override).each { |key| reasons << "#{where} sets #{key}" }
  end
end

# D5 (XD-09, XD-08, XD-12): the local provider logs to stdout only (Alloy ships
# container logs, HLD § 21.5) and runs as the local sandbox tenant with the
# simulator funds adapter.
assertion("D5", "compose stdout and B env") do |reasons|
  environment = compose_service(COMPOSE, "banking-app").fetch("environment", {})
  {
    "OPF_LOG_FILE" => "",
    "OPF_TENANT_ID" => "local-lfi",
    "OPF_FUNDS_RESERVATION_MODE" => "simulator"
  }.each do |name, expected|
    actual = environment[name]
    reasons << "docker-compose.yml banking-app: #{name} is #{actual.inspect}, expected #{expected.inspect}" unless actual == expected
  end
end

# D7 (UAE-C04): every replication-slot metric used by the rules and dashboards is
# produced by the postgres_exporter query that compose mounts, and the query
# keeps an invalidated slot visible (HLD § 21.1 and § 21.3; deployment doc § 11).
EXPORTER_QUERIES_PATH = "monitoring/postgres-exporter/queries.yml".freeze
EXPORTER_QUERIES_MOUNT = "/etc/postgres-exporter/queries.yml".freeze
REQUIRED_SLOT_GAUGES = %w[
  active retained_wal_bytes confirmed_flush_lag_bytes safe_wal_size
  wal_status_reserved wal_status_extended wal_status_unreserved wal_status_lost
].freeze
EXPECTED_SLOTS = %w[open_finance_outbox_v1 open_finance_consent_outbox_v1].freeze
SLOT_SCOPE = 'slot_name=~"open_finance_.*_v1"'.freeze
RULE_FILES = Dir.glob(File.join(root, "monitoring/prometheus/rules/*.yml")).sort.freeze
ALERT_RULES = RULE_FILES.flat_map do |path|
  (YAML.safe_load(File.read(path)) || {}).fetch("groups", []).flat_map { |group| group["rules"] || [] }
end.select { |rule| rule["alert"] }.freeze

assertion("D7", "metric provenance") do |reasons|
  path = File.join(root, EXPORTER_QUERIES_PATH)
  next reasons << "#{EXPORTER_QUERIES_PATH} is missing" unless File.file?(path)
  query = (YAML.safe_load(File.read(path)) || {})["pg_replication_slots"]
  next reasons << "#{EXPORTER_QUERIES_PATH} defines no pg_replication_slots query" unless query.is_a?(Hash)
  reasons << "pg_replication_slots must set master: true" unless query["master"] == true
  if query["query"].to_s.match?(/restart_lsn\s+IS\s+NOT\s+NULL/i)
    reasons << "the query filters on restart_lsn IS NOT NULL, which hides an invalidated slot"
  end
  columns = (query["metrics"] || []).each_with_object({}) do |metric, all|
    metric.each { |name, spec| all[name] = spec.is_a?(Hash) ? spec["usage"] : nil }
  end
  reasons << "slot_name is not a LABEL column" unless columns["slot_name"] == "LABEL"
  REQUIRED_SLOT_GAUGES.each { |column| reasons << "#{column} is not a GAUGE column" unless columns[column] == "GAUGE" }
  sources = RULE_FILES + Dir.glob(File.join(root, "monitoring/grafana/dashboards/*.json")).sort
  references = sources.flat_map do |source|
    File.read(source).scan(/\bpg_replication_slots_([a-z0-9_]+)/).flatten.map { |column| [source.sub("#{root}/", ""), column] }
  end.uniq
  reasons << "no rule or dashboard references a pg_replication_slots_* metric" if references.empty?
  references.each do |source, column|
    next if %w[GAUGE COUNTER].include?(columns[column])
    reasons << "#{source} uses pg_replication_slots_#{column}, which the exporter query does not produce"
  end
  exporter = compose_service(COMPOSE, "postgres-exporter")
  query_path = exporter.fetch("environment", {})["PG_EXPORTER_EXTEND_QUERY_PATH"]
  unless query_path == EXPORTER_QUERIES_MOUNT
    reasons << "docker-compose.yml postgres-exporter PG_EXPORTER_EXTEND_QUERY_PATH is #{query_path.inspect}, expected #{EXPORTER_QUERIES_MOUNT}"
  end
  mount = "./#{EXPORTER_QUERIES_PATH}:#{EXPORTER_QUERIES_MOUNT}:ro"
  reasons << "docker-compose.yml postgres-exporter does not mount #{mount}" unless (exporter["volumes"] || []).include?(mount)
end

def size_bytes(setting)
  match = /\A(\d+)(kB|MB|GB|TB)\z/.match(setting.to_s)
  match && Integer(match[1]) * { "kB" => 1024, "MB" => 1024**2, "GB" => 1024**3, "TB" => 1024**4 }.fetch(match[2])
end

assertion("D7", "thresholds") do |reasons|
  retention = ALERT_RULES.select do |rule|
    rule["expr"].to_s.include?("pg_replication_slots_retained_wal_bytes") && !rule["expr"].to_s.include?("absent(")
  end
  thresholds = { "warning" => 536_870_912, "critical" => 1_073_741_824 }
  thresholds.each do |severity, threshold|
    rules = retention.select { |rule| rule.dig("labels", "severity") == severity }
    next reasons << "no #{severity} rule on pg_replication_slots_retained_wal_bytes (HLD § 21.3)" if rules.empty?
    rules.each do |rule|
      expr = rule["expr"].to_s.gsub(/\s+/, " ")
      reasons << "#{rule['alert']}: the threshold is not > #{threshold}" unless expr.match?(/>\s*#{threshold}\b/)
      unless expr.include?("max by (slot_name)") && expr.include?(SLOT_SCOPE)
        reasons << "#{rule['alert']}: the expression is not max by (slot_name) over #{SLOT_SCOPE}"
      end
    end
  end
  invalidation = ALERT_RULES.find { |rule| rule["alert"] == "PostgreSQLLogicalSlotInvalidatedOrUnreserved" }
  if invalidation.nil?
    reasons << "no PostgreSQLLogicalSlotInvalidatedOrUnreserved rule"
  else
    expr = invalidation["expr"].to_s
    reasons << "PostgreSQLLogicalSlotInvalidatedOrUnreserved is not critical" unless invalidation.dig("labels", "severity") == "critical"
    %w[pg_replication_slots_wal_status_lost pg_replication_slots_wal_status_unreserved].each do |metric|
      reasons << "PostgreSQLLogicalSlotInvalidatedOrUnreserved does not use #{metric}{#{SLOT_SCOPE}}" unless expr.include?("#{metric}{#{SLOT_SCOPE}}")
    end
  end
  missing = ALERT_RULES.find { |rule| rule["alert"] == "PostgreSQLLogicalSlotMissing" }
  if missing.nil?
    reasons << "no PostgreSQLLogicalSlotMissing rule"
  else
    EXPECTED_SLOTS.each do |slot|
      absent = "absent(pg_replication_slots_retained_wal_bytes{slot_name=\"#{slot}\"})"
      reasons << "PostgreSQLLogicalSlotMissing does not include #{absent}" unless missing["expr"].to_s.include?(absent)
    end
    reasons << "PostgreSQLLogicalSlotMissing must hold for 10m" unless missing["for"] == "10m"
  end
  # Alerts fire well before the slot cap: exceeding max_slot_wal_keep_size
  # invalidates the slot (deployment doc § 2).
  { "docker-compose.yml" => COMPOSE, "docker-compose.open-finance-eventing.yml" => EVENTING_COMPOSE }.each do |file, compose|
    caps = compose.fetch("services").values.flat_map do |service|
      Array(service["command"]).join(" ").scan(/max_slot_wal_keep_size=(\S+)/).flatten
    end
    next reasons << "#{file}: PostgreSQL sets no max_slot_wal_keep_size" if caps.empty?
    caps.each do |cap|
      bytes = size_bytes(cap)
      unless bytes && bytes >= 2 * thresholds["critical"]
        reasons << "#{file}: max_slot_wal_keep_size=#{cap} is not at least twice the critical threshold"
      end
    end
  end
  unless promtool_rule_tests.split.include?("rules/tests/open-finance-alerts.test.yml")
    reasons << "the gate does not run the promtool rule tests rules/tests/open-finance-alerts.test.yml"
  end
end

if $failures.empty?
  puts "Static observability assertions passed."
else
  $failures.each { |failure| warn failure }
  exit 1
end
RUBY

docker_evidence=true
docker_evidence_unavailable() {
  local reason="$1"
  if [[ "${CI:-false}" == "true" ]]; then
    echo "GATE: docker evidence: ${reason}; Docker-backed evidence is mandatory when CI=true." >&2
    exit 1
  fi
  if [[ "${ALLOW_MISSING_DOCKER_EVIDENCE:-false}" == "true" ]]; then
    echo "WARNING (non-production run): ${reason}; Docker-backed checks were skipped because" \
      "ALLOW_MISSING_DOCKER_EVIDENCE=true. This run is not production gate evidence." >&2
    docker_evidence=false
    return 0
  fi
  echo "GATE: docker evidence: ${reason}. Only a local non-CI run may set" \
    "ALLOW_MISSING_DOCKER_EVIDENCE=true to skip Docker-backed checks." >&2
  exit 1
}

if [[ "${CI:-false}" == "true" && "${ALLOW_MISSING_DOCKER_EVIDENCE:-false}" == "true" ]]; then
  echo "GATE: docker evidence: ALLOW_MISSING_DOCKER_EVIDENCE is for local runs only and is rejected when CI=true." >&2
  exit 1
fi

if ! command -v docker >/dev/null 2>&1; then
  docker_evidence_unavailable "the docker command is not installed"
elif ! docker info >/dev/null 2>&1; then
  docker_evidence_unavailable "the Docker daemon is not reachable"
else
  for image in "${PROMETHEUS_IMAGE}" "${ALERTMANAGER_IMAGE}" "${ALLOY_IMAGE}" "${DEBEZIUM_CONNECT_IMAGE}" \
    "${POSTGRES_IMAGE}" "${POSTGRES_EXPORTER_IMAGE}"; do
    if ! docker image inspect "${image}" >/dev/null 2>&1; then
      docker_evidence_unavailable "the pinned image ${image} is not present locally (the gate never pulls)"
      break
    fi
  done
fi

if [[ "${docker_evidence}" == "true" ]]; then
  echo "==> promtool check rules"
  if ! docker run --rm --pull never --network none \
    -v "${ROOT_DIR}/monitoring/prometheus:/prometheus-config:ro" \
    --entrypoint promtool "${PROMETHEUS_IMAGE}" \
    check rules /prometheus-config/rules/open-finance-alerts.yml; then
    echo "GATE: promtool check rules failed" >&2
    status=1
  fi

  if [[ "${#PROMTOOL_RULE_TESTS[@]}" -gt 0 ]]; then
    for rule_test in "${PROMTOOL_RULE_TESTS[@]}"; do
      echo "==> promtool test rules ${rule_test}"
      if [[ ! -f "${ROOT_DIR}/monitoring/prometheus/${rule_test}" ]]; then
        echo "GATE: promtool test rules: missing ${rule_test}" >&2
        status=1
      elif ! docker run --rm --pull never --network none \
        -v "${ROOT_DIR}/monitoring/prometheus:/prometheus-config:ro" \
        --workdir /prometheus-config \
        --entrypoint promtool "${PROMETHEUS_IMAGE}" \
        test rules "/prometheus-config/${rule_test}"; then
        echo "GATE: promtool test rules ${rule_test} failed" >&2
        status=1
      fi
    done
  fi

  echo "==> amtool check-config"
  if ! docker run --rm --pull never --network none \
    -v "${ROOT_DIR}/monitoring/alertmanager:/alertmanager-config:ro" \
    --entrypoint amtool "${ALERTMANAGER_IMAGE}" \
    check-config /alertmanager-config/alertmanager.yml; then
    echo "GATE: amtool check-config failed" >&2
    status=1
  fi

  echo "==> alloy validate"
  if ! docker run --rm --pull never --network none \
    -v "${ROOT_DIR}/monitoring/alloy:/alloy-config:ro" \
    "${ALLOY_IMAGE}" validate /alloy-config/config.alloy; then
    echo "GATE: alloy validate failed" >&2
    status=1
  fi

  echo "==> Connect image tooling probe"
  # The registration hook and the Helm test run in the Connect image (XD-20).
  # As under OpenShift restricted-v2: an arbitrary UID with GID 0, a read-only
  # root filesystem and no capabilities. /bin/sh and curl must work.
  if ! docker run --rm --pull never --network none \
    --read-only --cap-drop ALL --security-opt no-new-privileges \
    --user 1000680000:0 --tmpfs /tmp \
    --entrypoint /bin/sh "${DEBEZIUM_CONNECT_IMAGE}" \
    -ec 'command -v curl; curl --version | head -n 1'; then
    echo "D4: tooling image: /bin/sh or curl is not usable in ${DEBEZIUM_CONNECT_IMAGE}" >&2
    status=1
  fi

  echo "==> Debezium Connect entrypoint probe"
  # The probe runs the image's own /docker-entrypoint.sh with the rendered
  # kafka-connect environment. Every secret-backed variable carries a unique
  # canary value. Only the final `exec connect-distributed.sh` is replaced, so
  # no JVM starts; the generated worker properties are printed after a marker.
  probe_env="${WORK_DIR}/connect-probe.env"
  probe_canaries="${WORK_DIR}/connect-probe.canaries"
  probe_tmpfs="${WORK_DIR}/connect-probe.tmpfs"
  ruby - "${K8S_RENDER}" "${probe_env}" "${probe_canaries}" "${probe_tmpfs}" <<'RUBY' || status=1
require "yaml"
require "securerandom"

render_path, env_path, canaries_path, tmpfs_path = ARGV
documents = YAML.load_stream(File.read(render_path)).compact
connect = documents.find do |document|
  document["kind"] == "Deployment" && document.dig("metadata", "name").to_s.end_with?("-connect")
end
abort "GATE: Connect entrypoint probe: no Connect Deployment rendered" unless connect
pod = connect.dig("spec", "template", "spec")
worker = (pod["containers"] || []).find { |candidate| candidate["name"] == "kafka-connect" }
abort "GATE: Connect entrypoint probe: no kafka-connect container rendered" unless worker

env_lines = []
canaries = []
(worker["env"] || []).each do |entry|
  name = entry.fetch("name")
  if entry.key?("value")
    env_lines << "#{name}=#{entry['value']}"
  elsif entry.dig("valueFrom", "secretKeyRef")
    canary = "ofcanary#{SecureRandom.hex(12)}"
    canaries << "#{name}=#{canary}"
    env_lines << "#{name}=#{canary}"
  else
    abort "GATE: Connect entrypoint probe: #{name} uses an env source the probe does not model"
  end
end
env_lines << "HOST_NAME=127.0.0.1" unless env_lines.any? { |line| line.start_with?("HOST_NAME=") }

empty_dirs = (pod["volumes"] || []).select { |volume| volume.key?("emptyDir") }.map { |volume| volume["name"] }
mounts = (worker["volumeMounts"] || []).select { |mount| empty_dirs.include?(mount["name"]) }.map { |mount| mount["mountPath"] }

File.write(env_path, env_lines.join("\n") + "\n")
File.write(canaries_path, canaries.join("\n") + (canaries.empty? ? "" : "\n"))
File.write(tmpfs_path, mounts.join("\n") + "\n")
RUBY

  probe_args=()
  while IFS= read -r mount_path; do
    [[ -n "${mount_path}" ]] && probe_args+=(--tmpfs "${mount_path}")
  done <"${probe_tmpfs}"

  # shellcheck disable=SC2016 # expanded inside the container
  probe_script='
    set -e
    target="exec \$KAFKA_HOME/bin/connect-distributed.sh "
    count="$(grep -c "^ *${target}" /docker-entrypoint.sh || true)"
    if [ "${count}" != "1" ]; then
      echo "probe: expected one connect-distributed exec line in /docker-entrypoint.sh, found ${count}" >&2
      exit 3
    fi
    sed "s#^\( *\)${target}.*#\1exit 0#" /docker-entrypoint.sh >/tmp/open-finance-entrypoint-probe.sh
    bash /tmp/open-finance-entrypoint-probe.sh start
    echo "@@@OPEN_FINANCE_CONNECT_PROPERTIES@@@"
    cat "${KAFKA_HOME}/config/connect-distributed.properties"
  '
  if ! docker run --rm --pull never --network none \
    --read-only --cap-drop ALL --security-opt no-new-privileges \
    ${probe_args[@]+"${probe_args[@]}"} \
    --env-file "${probe_env}" \
    --entrypoint /bin/bash \
    "${DEBEZIUM_CONNECT_IMAGE}" -c "${probe_script}" >"${PROBE_OUTPUT}" 2>&1; then
    echo "GATE: Connect entrypoint probe: the entrypoint failed" >&2
    cat "${PROBE_OUTPUT}" >&2
    status=1
  fi

  ruby - "${K8S_RENDER}" "${PROBE_OUTPUT}" "${probe_canaries}" <<'RUBY' || status=1
require "yaml"

render_path, probe_path, canaries_path = ARGV
documents = YAML.load_stream(File.read(render_path)).compact
connect = documents.find do |document|
  document["kind"] == "Deployment" && document.dig("metadata", "name").to_s.end_with?("-connect")
end
worker = connect.dig("spec", "template", "spec", "containers").find { |candidate| candidate["name"] == "kafka-connect" }
RENDERED_ENV = (worker["env"] || []).map { |entry| [entry["name"], entry] }.to_h.freeze

MARKER = "@@@OPEN_FINANCE_CONNECT_PROPERTIES@@@".freeze
output = File.read(probe_path)
abort "GATE: Connect entrypoint probe: the probe did not reach the properties marker" unless output.include?(MARKER)
ENTRYPOINT_OUTPUT, properties_text = output.split(/^#{Regexp.escape(MARKER)}$/, 2)
PROPERTIES = properties_text.lines.each_with_object({}) do |line, properties|
  line = line.strip
  next if line.empty? || line.start_with?("#", "!")
  key, value = line.split("=", 2)
  properties[key.strip] = value.to_s.strip if value
end.freeze
CANARIES = File.read(canaries_path).lines.map(&:strip).reject(&:empty?).map { |line| line.split("=", 2) }.to_h.freeze

$failures = []

def assertion(finding, name)
  reasons = []
  yield reasons
  reasons.each { |reason| $failures << "#{finding}: #{name}: #{reason}" }
end

assertion("GATE", "Connect entrypoint probe") do |reasons|
  {
    "bootstrap.servers" => RENDERED_ENV.dig("BOOTSTRAP_SERVERS", "value"),
    "group.id" => RENDERED_ENV.dig("GROUP_ID", "value")
  }.each do |property, expected|
    actual = PROPERTIES[property]
    reasons << "#{property} is #{actual.inspect}, rendered #{expected.inspect}" unless actual == expected
  end
end

# The Debezium entrypoint echoes every CONNECT_* variable that is not listed in
# SENSITIVE_PROPERTIES; container stdout must never carry a secret (HLD § 18.3).
assertion("D1", "no secret echo (entrypoint canary)") do |reasons|
  CANARIES.each do |name, canary|
    reasons << "container stdout contains the canary of #{name}" if ENTRYPOINT_OUTPUT.include?(canary)
  end
end

# Every rendered CONNECT_* variable reaches the worker properties, and the
# producer carries SASL_SSL, hostname verification and the durability defaults.
assertion("D1", "entrypoint mapping") do |reasons|
  RENDERED_ENV.each do |name, entry|
    next unless name.start_with?("CONNECT_")
    property = name.sub(/\ACONNECT_/, "").downcase.tr("_", ".")
    expected = entry.key?("value") ? entry["value"] : CANARIES[name]
    reasons << "#{name} did not map to #{property}" unless PROPERTIES[property] == expected
  end
  {
    "producer.security.protocol" => "SASL_SSL",
    "producer.ssl.endpoint.identification.algorithm" => "https",
    "producer.acks" => "all",
    "producer.enable.idempotence" => "true"
  }.each do |property, expected|
    actual = PROPERTIES[property]
    reasons << "#{property} is #{actual.inspect}, expected #{expected.inspect}" unless actual == expected
  end
end

if $failures.empty?
  puts "Connect entrypoint probe assertions passed."
else
  $failures.each { |failure| warn failure }
  exit 1
end
RUBY

  echo "==> postgres_exporter replication-slot scrape"
  # D7 (UAE-C04): the compose PostgreSQL image and postgres_exporter with the
  # repository query. Both Open Finance slots are created with pgoutput, the
  # plugin the Debezium connectors use; a 1MB max_slot_wal_keep_size then
  # invalidates the consent slot before the outbox slot is created. The scrape
  # must keep the lost slot visible. PostgreSQL has no network; the exporter
  # shares its network namespace and trusts only local connections.
  scrape_output="${WORK_DIR}/postgres-exporter-metrics.txt"
  scrape_log="${WORK_DIR}/postgres-exporter.log"
  postgres_container="open-finance-gate-postgres-$$-${RANDOM}"
  exporter_container="open-finance-gate-postgres-exporter-$$-${RANDOM}"
  scrape_status=0
  GATE_CONTAINERS+=("${exporter_container}" "${postgres_container}")
  psql_gate() {
    docker exec "${postgres_container}" psql -U postgres -d postgres -h 127.0.0.1 -qAt -v ON_ERROR_STOP=1 "$@"
  }
  if ! docker run -d --pull never --network none --name "${postgres_container}" \
    -e POSTGRES_HOST_AUTH_METHOD=trust \
    "${POSTGRES_IMAGE}" postgres -c wal_level=logical -c max_slot_wal_keep_size=1MB \
    -c max_wal_size=32MB -c min_wal_size=32MB >/dev/null; then
    scrape_status=1
  else
    for _ in $(seq 1 60); do
      psql_gate -c 'SELECT 1' >/dev/null 2>&1 && break
      sleep 1
    done
    # A subshell, so a failed step stops only this probe.
    (
      psql_gate -c "SELECT pg_create_logical_replication_slot('open_finance_consent_outbox_v1', 'pgoutput')" || exit 1
      psql_gate -c 'CREATE TABLE wal_filler (payload text)' || exit 1
      for _ in 1 2 3 4; do
        psql_gate -c "INSERT INTO wal_filler SELECT repeat('x', 1000) FROM generate_series(1, 20000)" \
          -c 'SELECT pg_switch_wal()' || exit 1
      done
      psql_gate -c 'CHECKPOINT' || exit 1
      psql_gate -c "SELECT pg_create_logical_replication_slot('open_finance_outbox_v1', 'pgoutput')" || exit 1
    ) >/dev/null || scrape_status=1
  fi
  # --mount fails on a missing source file; -v would create a directory there.
  if [[ "${scrape_status}" -eq 0 ]] && ! docker run -d --pull never --network "container:${postgres_container}" \
    --name "${exporter_container}" --read-only --cap-drop ALL --security-opt no-new-privileges \
    --mount "type=bind,source=${ROOT_DIR}/monitoring/postgres-exporter/queries.yml,target=/etc/postgres-exporter/queries.yml,readonly" \
    -e DATA_SOURCE_NAME='postgresql://postgres@127.0.0.1:5432/postgres?sslmode=disable' \
    -e PG_EXPORTER_EXTEND_QUERY_PATH=/etc/postgres-exporter/queries.yml \
    "${POSTGRES_EXPORTER_IMAGE}" >/dev/null; then
    scrape_status=1
  fi
  if [[ "${scrape_status}" -eq 0 ]]; then
    for _ in $(seq 1 30); do
      if docker exec "${postgres_container}" wget -qO- http://127.0.0.1:9187/metrics >"${scrape_output}" 2>/dev/null &&
        grep -q '^pg_replication_slots_' "${scrape_output}"; then
        break
      fi
      sleep 1
    done
    docker logs "${exporter_container}" >"${scrape_log}" 2>&1 || true
    ruby - "${scrape_output}" "${scrape_log}" <<'RUBY' || scrape_status=1
metrics_path, log_path = ARGV
samples = File.exist?(metrics_path) ? File.readlines(metrics_path) : []
SERIES = samples.each_with_object({}) do |line, all|
  match = /\A(pg_replication_slots_[a-z0-9_]+)\{([^}]*)\} (\S+)\z/.match(line.strip)
  next unless match
  slot = match[2][/slot_name="([^"]+)"/, 1]
  all[[match[1], slot]] = match[3]
end.freeze

failures = []
{
  "open_finance_outbox_v1" => { "wal_status_reserved" => "1", "wal_status_lost" => "0" },
  "open_finance_consent_outbox_v1" => {
    "retained_wal_bytes" => "-1", "safe_wal_size" => "NaN", "wal_status_lost" => "1", "wal_status_reserved" => "0"
  }
}.each do |slot, expected|
  %w[active retained_wal_bytes confirmed_flush_lag_bytes safe_wal_size wal_status_reserved wal_status_extended
     wal_status_unreserved wal_status_lost].each do |column|
    failures << "#{slot}: pg_replication_slots_#{column} is not scraped" unless SERIES.key?(["pg_replication_slots_#{column}", slot])
  end
  expected.each do |column, value|
    actual = SERIES[["pg_replication_slots_#{column}", slot]]
    failures << "#{slot}: pg_replication_slots_#{column} is #{actual.inspect}, expected #{value}" unless actual == value
  end
end
retained = SERIES[["pg_replication_slots_retained_wal_bytes", "open_finance_outbox_v1"]]
failures << "open_finance_outbox_v1: retained_wal_bytes #{retained.inspect} is not a byte count" unless retained.to_s.match?(/\A\d+(\.\d+)?(e\+\d+)?\z/)
query_errors = File.read(log_path).lines.grep(/level=(ERROR|WARN)/).grep(/pg_replication_slots|queries\.yml|Error running query/i)
query_errors.reject! { |line| line.include?("DEPRECATED") }
failures.concat(query_errors.map { |line| "exporter log: #{line.strip}" })

if failures.empty?
  puts "postgres_exporter replication-slot scrape assertions passed."
else
  failures.each { |failure| warn "D7: exporter scrape: #{failure}" }
  exit 1
end
RUBY
  fi
  if [[ "${scrape_status}" -ne 0 ]]; then
    echo "D7: exporter scrape: the replication-slot metrics were not scraped as expected" >&2
    [[ -s "${scrape_log}" ]] && tail -n 20 "${scrape_log}" >&2
    status=1
  fi
fi

if [[ "${status}" -ne 0 ]]; then
  echo "Open Finance observability gates FAILED." >&2
  exit 1
fi

if [[ "${docker_evidence}" == "true" ]]; then
  echo "Open Finance observability gates passed."
else
  echo "Open Finance observability static gates passed; Docker-backed evidence was skipped (non-production run)."
fi
