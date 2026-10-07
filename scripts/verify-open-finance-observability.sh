#!/usr/bin/env bash
# Open Finance observability, local-parity and Connect runtime gate.
#
# 1. Static assertions (ruby, no Docker): compose parity with the chart,
#    connector-definition guards, pinned gate images and the Flyway migration
#    order of both compose stacks.
# 2. Docker-backed evidence, always with `--pull never --network none`:
#    promtool rule checks and rule unit tests, amtool check-config, the
#    Alertmanager inhibition probe, alloy validate, `docker compose config`
#    for both compose files (reads the files only), the Open Finance Flyway
#    scope probe, the DLT audit header constants probe, the Connect image
#    tooling probe (sh and curl for the registration hook and the Helm test),
#    the Debezium Connect entrypoint probe, the replication-slot exporter
#    scrape and the Connect JMX exporter scrape.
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
# the SMT jar and the provider bootJar are built (deployment doc § 3).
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
KAFKA_IMAGE="apache/kafka:4.3.1"
# The chart's kafkaConnect.jmxExporter.image default (jmx_prometheus_standalone 1.6.0).
JMX_EXPORTER_IMAGE="bitnami/jmx-exporter@sha256:fa0e59d9accc76f2e881a36563de2dd83beadd7f42ef9c59561454059dae14bd"
# The one-shot migration service of both compose files: the Flyway version the
# provider's Boot 4.0.7 BOM manages (flyway.version 11.14.1). The gate never
# pulls it: the Flyway scope probe runs the same Flyway engine from the provider
# bootJar, configured from the compose FLYWAY_* variables as the CLI is.
FLYWAY_IMAGE="flyway/flyway:11.14.1"
# The provider bootJar (deployment doc § 3). Its Flyway engine, JDBC driver,
# Spring Boot binder and packaged migrations drive the Flyway scope probe.
PROVIDER_BOOT_JAR="open-finance-context/open-finance-infrastructure/build/libs/open-finance-provider.jar"
PROVIDER_YAML="open-finance-context/open-finance-infrastructure/src/main/resources/application-open-finance-provider.yml"

# promtool rule unit tests, relative to monitoring/prometheus. Each listed file
# must exist; changes that add alert rules add their tests here.
PROMTOOL_RULE_TESTS=(
  rules/tests/open-finance-alerts.test.yml
)

# Containers started by the gate's probes; only these are removed. -v also
# removes their anonymous volumes (the PostgreSQL and Debezium images declare
# VOLUMEs), so repeated runs do not fill the Docker disk.
GATE_CONTAINERS=()

cleanup() {
  if [[ "${#GATE_CONTAINERS[@]}" -gt 0 ]]; then
    docker rm -f -v "${GATE_CONTAINERS[@]}" >/dev/null 2>&1 || true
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
  "${PROMTOOL_RULE_TESTS[*]}" "${KAFKA_IMAGE}" "${JMX_EXPORTER_IMAGE}" "${FLYWAY_IMAGE}" "${WORK_DIR}" <<'RUBY' || status=1
require "json"
require "set"
require "yaml"

root, render_path, prometheus_image, alertmanager_image, alloy_image, debezium_image, postgres_image,
  postgres_exporter_image, promtool_rule_tests, kafka_image, jmx_exporter_image, flyway_image, work_dir = ARGV

$failures = []

# Runs one named assertion; every reason it collects is reported as
# "<finding>: <assertion>: <reason>".
def assertion(finding, name)
  reasons = []
  begin
    yield reasons
  rescue StandardError => error
    # One raising assertion must not hide the rest of the failure list.
    reasons << "the assertion raised #{error.class}: #{error.message}"
  end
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

# "${VAR:-default}" yields default; a literal image reference yields itself.
def compose_image_default(image)
  image.to_s[/\A\$\{[A-Z0-9_]+:-(.+)\}\z/, 1] || image
end

def chart_jmx_exporter_image
  connect = RENDER.find do |document|
    document["kind"] == "Deployment" && document.dig("metadata", "name").to_s.end_with?("-connect")
  end
  sidecar = connect && connect.dig("spec", "template", "spec", "containers").find { |entry| entry["name"] == "jmx-exporter" }
  sidecar && sidecar["image"]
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
      [compose_service(EVENTING_COMPOSE, "opf-kafka-connect")["image"], debezium_image],
    "docker-compose.open-finance-eventing.yml opf-kafka" => [compose_service(EVENTING_COMPOSE, "opf-kafka")["image"], kafka_image],
    # A mirror may be substituted through JMX_EXPORTER_IMAGE; the default must match.
    "docker-compose.yml kafka-jmx-exporter default" =>
      [compose_image_default(compose_service(COMPOSE, "kafka-jmx-exporter")["image"]), jmx_exporter_image],
    "docker-compose.yml connect-jmx-exporter default" =>
      [compose_image_default(compose_service(COMPOSE, "connect-jmx-exporter")["image"]), jmx_exporter_image],
    "the chart jmx-exporter sidecar" => [chart_jmx_exporter_image, jmx_exporter_image]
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

# D12 (XD-10; deployment doc § 8 step 1; HLD § 27): both local stacks apply the
# Open Finance migrations with a one-shot Flyway service that mounts the
# migration directory, never through PostgreSQL initdb. Kafka Connect and the
# local provider start only after that migration completed.
#
# docker-compose.yml shares banking_system with the monolith, whose initdb
# always leaves the public schema non-empty, so there Open Finance Flyway is
# scoped to the bounded context's own schema (ADR-015 "Each bounded context owns
# migrations"; DDD principles § 2): FLYWAY_SCHEMAS and FLYWAY_DEFAULT_SCHEMA on
# the one-shot service and the same spring.flyway values on the local provider,
# so both use open_finance.flyway_schema_history. The eventing stack has a
# dedicated database and keeps Flyway's defaults. baselineOnMigrate is never
# allowed: on a non-empty schema it baselines at V1 and skips the outbox table.
COMPOSE_FILES = {
  "docker-compose.yml" => COMPOSE,
  "docker-compose.open-finance-eventing.yml" => EVENTING_COMPOSE
}.freeze
OPEN_FINANCE_MIGRATIONS = "open-finance-context/open-finance-infrastructure/src/main/resources/db/migration/openfinance".freeze
OPEN_FINANCE_SOURCES = %r{\A(open-finance-context|services|infrastructure/kafka-connect)/}.freeze
# Tracked Open Finance bind sources. Build outputs (the SMT jar) are a
# precondition of starting the stack, checked after the jar is built; the
# pre-existing ./config/* mounts are outside Open Finance.
SCOPED_BIND_ROOTS = %w[open-finance-context/ infrastructure/kafka-connect/ monitoring/].freeze
OPEN_FINANCE_SCHEMA = "open_finance".freeze
FLYWAY_STACKS = {
  "docker-compose.yml" => { "flyway" => "open-finance-flyway", "postgres" => "postgres",
                            "dependents" => %w[kafka-connect banking-app],
                            "schema" => OPEN_FINANCE_SCHEMA, "provider" => "banking-app" },
  "docker-compose.open-finance-eventing.yml" => { "flyway" => "opf-flyway", "postgres" => "opf-postgres",
                                                  "dependents" => %w[opf-kafka-connect] }
}.freeze
# Flyway settings that would hide or skip migrations in either stack.
FORBIDDEN_FLYWAY_KEYS = %w[FLYWAY_TABLE FLYWAY_BASELINE_ON_MIGRATE].freeze
FORBIDDEN_SPRING_FLYWAY_KEYS = /\ASPRING_FLYWAY_(TABLE|BASELINE_?ON_?MIGRATE|BASELINE_?VERSION)\z/.freeze
# The provider-side keys that must equal the one-shot service's scope.
SPRING_FLYWAY_SCOPE = { "SPRING_FLYWAY_SCHEMAS" => "FLYWAY_SCHEMAS",
                        "SPRING_FLYWAY_DEFAULT_SCHEMA" => "FLYWAY_DEFAULT_SCHEMA" }.freeze

# Short ("source:target[:mode]") and long volume syntax as { type, source, target, read_only }.
def compose_volumes(service)
  (service["volumes"] || []).map do |volume|
    if volume.is_a?(Hash)
      { "type" => volume["type"].to_s, "source" => volume["source"].to_s, "target" => volume["target"].to_s,
        "read_only" => volume["read_only"] == true }
    else
      parts = volume.to_s.split(":")
      next { "type" => "volume", "source" => "", "target" => parts[0], "read_only" => false } if parts.size == 1
      bind = parts[0].start_with?(".", "/", "~")
      { "type" => bind ? "bind" : "volume", "source" => parts[0], "target" => parts[1].to_s,
        "read_only" => parts[2].to_s.split(",").include?("ro") }
    end
  end
end

def relative_source(source)
  source.sub(%r{\A\./}, "")
end

def compose_environment(service)
  environment = service["environment"] || {}
  return environment.transform_values(&:to_s) if environment.is_a?(Hash)
  environment.map { |entry| entry.to_s.split("=", 2) }.to_h
end

# depends_on as { service => condition }; the short list form means service_started.
def depends_conditions(service)
  depends = service["depends_on"] || {}
  return depends.map { |name| [name, "service_started"] }.to_h if depends.is_a?(Array)
  depends.map { |name, options| [name, (options || {})["condition"] || "service_started"] }.to_h
end

TRACKED_PATHS = IO.popen(["git", "-C", root, "ls-files", "-z"], &:read).split("\0").freeze

assertion("D12", "no initdb migrations") do |reasons|
  COMPOSE_FILES.each do |file, compose|
    compose.fetch("services").each do |name, service|
      compose_volumes(service).each do |volume|
        next unless volume["target"].start_with?("/docker-entrypoint-initdb.d")
        next unless relative_source(volume["source"]).match?(OPEN_FINANCE_SOURCES)
        reasons << "#{file} #{name} mounts #{volume['source']} into #{volume['target']}; Open Finance migrations run through Flyway"
      end
    end
  end
end

assertion("D12", "bind sources exist (scoped)") do |reasons|
  reasons << "git ls-files returned no tracked paths" if TRACKED_PATHS.empty?
  COMPOSE_FILES.each do |file, compose|
    compose.fetch("services").each do |name, service|
      compose_volumes(service).select { |volume| volume["type"] == "bind" }.each do |volume|
        source = relative_source(volume["source"])
        next unless SCOPED_BIND_ROOTS.any? { |prefix| source.start_with?(prefix) }
        tracked = TRACKED_PATHS.include?(source) || TRACKED_PATHS.any? { |path| path.start_with?("#{source.chomp('/')}/") }
        next if tracked && File.exist?(File.join(root, source))
        reasons << "#{file} #{name}: bind source #{volume['source']} is not a tracked file or directory " \
                   "(Docker would create an empty directory there)"
      end
    end
  end
end

assertion("D12", "flyway ordering") do |reasons|
  FLYWAY_STACKS.each do |file, stack|
    services = COMPOSE_FILES.fetch(file).fetch("services")
    flyway_name = stack["flyway"]
    flyway = services[flyway_name]
    next reasons << "#{file} has no #{flyway_name} service" unless flyway
    where = "#{file} #{flyway_name}"
    reasons << "#{where}: image is #{flyway['image'].inspect}, the gate pins #{flyway_image}" unless flyway["image"] == flyway_image
    command = Array(flyway["command"]).join(" ")
    reasons << "#{where}: command is #{command.inspect}, expected \"migrate\"" unless command == "migrate"
    reasons << "#{where}: restart is #{flyway['restart'].inspect}, expected \"no\" (one-shot)" unless flyway["restart"].to_s == "no"
    mount = compose_volumes(flyway).find { |volume| volume["target"] == "/flyway/sql" }
    unless mount && relative_source(mount["source"]) == OPEN_FINANCE_MIGRATIONS && mount["read_only"]
      reasons << "#{where}: does not mount ./#{OPEN_FINANCE_MIGRATIONS} read-only at /flyway/sql"
    end
    environment = compose_environment(flyway)
    postgres = compose_environment(services.fetch(stack["postgres"]))
    {
      "FLYWAY_URL" => "jdbc:postgresql://#{stack['postgres']}:5432/#{postgres['POSTGRES_DB']}",
      "FLYWAY_USER" => postgres["POSTGRES_USER"],
      "FLYWAY_PASSWORD" => postgres["POSTGRES_PASSWORD"],
      "FLYWAY_LOCATIONS" => "filesystem:/flyway/sql"
    }.each do |key, expected|
      reasons << "#{where}: #{key} is #{environment[key].inspect}, expected #{expected.inspect}" unless environment[key] == expected
    end
    FORBIDDEN_FLYWAY_KEYS.each do |key|
      reasons << "#{where}: sets #{key}; it would hide or skip Open Finance migrations" if environment.key?(key)
    end
    %w[FLYWAY_SCHEMAS FLYWAY_DEFAULT_SCHEMA].each do |key|
      if stack["schema"].nil?
        reasons << "#{where}: sets #{key}; this stack has a dedicated database and keeps Flyway's defaults" if environment.key?(key)
      elsif environment[key] != stack["schema"]
        reasons << "#{where}: #{key} is #{environment[key].inspect}, expected #{stack['schema'].inspect}: " \
                   "#{file} shares its database with the monolith, whose public schema is not empty"
      end
    end
    if stack["provider"]
      provider = compose_environment(services.fetch(stack["provider"]))
      SPRING_FLYWAY_SCOPE.each do |spring_key, flyway_key|
        next if provider[spring_key] == environment[flyway_key]
        reasons << "#{file} #{stack['provider']}: #{spring_key} is #{provider[spring_key].inspect}, expected " \
                   "#{environment[flyway_key].inspect} (#{flyway_name} #{flyway_key}), so both use one history table"
      end
      provider.keys.grep(FORBIDDEN_SPRING_FLYWAY_KEYS).each do |key|
        reasons << "#{file} #{stack['provider']}: sets #{key}; it would hide or skip Open Finance migrations"
      end
    end
    unless depends_conditions(flyway)[stack["postgres"]] == "service_healthy"
      reasons << "#{where}: does not depend on #{stack['postgres']} with condition service_healthy"
    end
    stack["dependents"].each do |dependent|
      next reasons << "#{file} has no #{dependent} service" unless services[dependent]
      condition = depends_conditions(services[dependent])[flyway_name]
      next if condition == "service_completed_successfully"
      reasons << "#{file} #{dependent}: depends on #{flyway_name} with #{condition.inspect}, expected service_completed_successfully"
    end
  end
  # The scoped schema is the one the Open Finance migrations own.
  first = Dir.glob(File.join(root, OPEN_FINANCE_MIGRATIONS, "V1__*.sql")).first
  created = first && File.read(first)[/CREATE\s+SCHEMA\s+IF\s+NOT\s+EXISTS\s+(\w+)/i, 1]
  unless created == OPEN_FINANCE_SCHEMA
    reasons << "#{OPEN_FINANCE_MIGRATIONS}/V1 creates schema #{created.inspect}, the compose scope is #{OPEN_FINANCE_SCHEMA.inspect}"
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

# Rare-event pages are proven by promtool unit tests that fire them and keep
# them silent (HLD § 21.3). `promtool check rules` passes a rule that can never
# fire: a lazily registered counter born at 1 has no increase() (KE-01). Each
# alert listed here needs a test that expects it to fire and one that expects
# none, from the promtool rule tests this gate runs.
PROMTOOL_TESTS = promtool_rule_tests.split.map do |relative|
  path = File.join(root, "monitoring/prometheus", relative)
  File.file?(path) ? (YAML.safe_load(File.read(path)) || {}).fetch("tests", []) : []
end.flatten(1).freeze
PROMTOOL_CASES = PROMTOOL_TESTS.flat_map { |test| test["alert_rule_test"] || [] }.freeze
PROMTOOL_TESTED_ALERTS = {
  "KE-01" => %w[PaymentCommandsDeadLettered PaymentExecutionDltAuditConsumerMissing PaymentExecutionDltAuditConsumerLagging],
  "KE-04" => %w[KafkaConsumerLagHigh PaymentExecutionRetryTierStalled],
  "RD-04" => %w[OpenFinanceConnectorRecordQuarantined]
}.freeze

PROMTOOL_TESTED_ALERTS.each do |finding, alerts|
  assertion(finding, "promtool cases") do |reasons|
    alerts.each do |alert|
      reasons << "no alert rule #{alert}" unless ALERT_RULES.any? { |rule| rule["alert"] == alert }
      cases = PROMTOOL_CASES.select { |entry| entry["alertname"] == alert }
      reasons << "no promtool test expects #{alert} to fire" unless cases.any? { |entry| !Array(entry["exp_alerts"]).empty? }
      reasons << "no promtool test expects #{alert} to stay silent" unless cases.any? { |entry| Array(entry["exp_alerts"]).empty? }
    end
  end
end

# KE-01: the DLT page is tested with the counter shape that hid it, a series
# of outcome="dlt" that is absent first and then born at 1.
assertion("KE-01", "lazy DLT counter case") do |reasons|
  lazy = PROMTOOL_TESTS.any? do |test|
    born_at_one = (test["input_series"] || []).any? do |input|
      input["series"].to_s.start_with?("open_finance_payment_execution_commands_total{") &&
        input["series"].to_s.include?('outcome="dlt"') && input["values"].to_s.start_with?("_")
    end
    born_at_one && (test["alert_rule_test"] || []).any? do |entry|
      entry["alertname"] == "PaymentCommandsDeadLettered" && !Array(entry["exp_alerts"]).empty?
    end
  end
  reasons << "no promtool test fires PaymentCommandsDeadLettered for a dlt counter that is absent first and born at 1" unless lazy
end

# RC-02 (HLD § 15.3, § 21.1 and § 21.3; XD-18): the provider counts its
# idempotency-cache fallbacks in openfinance_cache_fallback_total with
# cache="idempotency" and no service tag. A promtool case pages on them under
# the provider ServiceMonitor (service label) and under the local static
# scrape (no service label), and each page names job open-finance-provider.
assertion("RC-02", "provider idempotency-cache promtool cases") do |reasons|
  pages = PROMTOOL_TESTS.flat_map do |test|
    inputs = (test["input_series"] || []).map { |input| input["series"].to_s }
    provider = inputs.any? do |series|
      series.start_with?("openfinance_cache_fallback_total{") && series.include?('cache="idempotency"') &&
        series.include?('job="open-finance-provider"')
    end
    next [] unless provider
    static_scrape = inputs.none? { |series| series.match?(/[{,\s]service="/) }
    (test["alert_rule_test"] || []).select { |entry| entry["alertname"] == "OpenFinanceReadCacheFallbackSurge" }
      .flat_map { |entry| Array(entry["exp_alerts"]) }
      .select { |alert| alert.dig("exp_labels", "cache") == "idempotency" && alert.dig("exp_labels", "severity") == "critical" }
      .map { |alert| [static_scrape, alert] }
  end
  { false => "under the provider ServiceMonitor (service label)", true => "under the local static scrape (no service label)" }
    .each do |static_scrape, scrape|
      next if pages.any? { |static, _| static == static_scrape }
      reasons << "no promtool test pages OpenFinanceReadCacheFallbackSurge for the provider cache=\"idempotency\" #{scrape}"
    end
  pages.each do |_, alert|
    reasons << "a provider idempotency-cache page does not keep job=open-finance-provider" unless alert.dig("exp_labels", "job") == "open-finance-provider"
    summary = alert.dig("exp_annotations", "summary").to_s
    reasons << "a provider idempotency-cache page summary does not name the provider: #{summary.inspect}" unless summary.include?("open-finance-provider")
  end
end

# D8: one canonical Connect JMX rule set serves the chart sidecar and the local
# exporter, it matches the MBeans Debezium and Kafka Connect register, and every
# debezium_* and kafka_connect_* metric used by the rules and dashboards is
# produced by it (HLD § 21.1, § 21.3 and § 21.5).
LOCAL_JMX_CONFIG_PATH = "monitoring/jmx/debezium.yml".freeze
JMX_METRIC_REFERENCE = /\b((?:debezium|kafka_connect)_[a-z0-9_]+)(?:\{([^}]*)\})?/.freeze

def chart_jmx_config
  config_map = RENDER.find do |document|
    document["kind"] == "ConfigMap" && document.dig("metadata", "name").to_s.end_with?("-connect-jmx")
  end
  config_map && YAML.safe_load(config_map.dig("data", "config.yml").to_s)
end

def local_jmx_config(root)
  path = File.join(root, LOCAL_JMX_CONFIG_PATH)
  File.file?(path) ? YAML.safe_load(File.read(path)) : nil
end

# Emulates jmx_prometheus 1.x: a rule pattern matches anywhere in
# "<domain><<key>=<value>, ...><>attribute: value" (the exporter wraps it as
# ^.*(?:pattern).*$), the first matching rule wins, names are lowercased and
# sanitized, a COUNTER keeps a _total suffix and any other type loses it.
def jmx_export(config, sample)
  (config["rules"] || []).each do |rule|
    match = Regexp.new("\\A.*(?:#{rule['pattern']}).*\\z").match(sample)
    next unless match
    substitute = ->(template) { template.to_s.gsub(/\$(\d+)/) { match[Regexp.last_match(1).to_i].to_s } }
    name = substitute.call(rule["name"])
    name = name.downcase if config["lowercaseOutputName"]
    name = name.gsub(/[^a-zA-Z0-9_:]/, "_").squeeze("_")
    name = rule["type"] == "COUNTER" ? name.sub(/(?:_total)?\z/, "_total") : name.sub(/_total\z/, "")
    labels = (rule["labels"] || {}).to_h { |key, value| [key.to_s, substitute.call(value)] }
    return { "name" => name, "labels" => labels, "value" => rule["value"] }
  end
  nil
end

# MBean attributes as the exporter formats them, captured with JmxTool from
# quay.io/debezium/connect:3.6.0.Final (Kafka Connect 4.3.0) running the
# provider connector with custom.metric.tags. The streaming MBean appears with
# and without the custom tags and with a task key, the three plausible shapes.
DEBEZIUM_STREAMING_BEANS = [
  "debezium.postgres<type=connector-metrics, context=streaming, server=opf>",
  "debezium.postgres<type=connector-metrics, context=streaming, server=opf, pipeline=open-finance-outbox, environment=production>",
  "debezium.postgres<type=connector-metrics, context=streaming, server=opf, task=0>"
].freeze
CONNECTOR = "open-finance-outbox-postgres".freeze
CONNECT_BEANS = {
  "worker" => "kafka.connect<type=connect-worker-metrics>",
  "worker_connector" => "kafka.connect<type=connect-worker-metrics, connector=#{CONNECTOR}>",
  "connector" => "kafka.connect<type=connector-metrics, connector=#{CONNECTOR}>",
  "task" => "kafka.connect<type=connector-task-metrics, connector=#{CONNECTOR}, task=0>",
  "source_task" => "kafka.connect<type=source-task-metrics, connector=#{CONNECTOR}, task=0>",
  "task_errors" => "kafka.connect<type=task-error-metrics, connector=#{CONNECTOR}, task=0>"
}.freeze
DEBEZIUM_ATTRIBUTES = %w[
  MilliSecondsBehindSource MilliSecondsBehindSourceAverageValue MilliSecondsBehindSourceMaxValue
  MilliSecondsBehindSourceMinValue MilliSecondsBehindSourceP50 MilliSecondsBehindSourceP95 MilliSecondsBehindSourceP99
  MilliSecondsSinceLastEvent NumberOfErroneousEvents NumberOfEventsFiltered QueueRemainingCapacity QueueTotalCapacity
  CurrentQueueSizeInBytes TotalNumberOfEventsSeen
].freeze
CONNECT_ATTRIBUTES = {
  "worker" => %w[connector-count task-count connector-startup-failure-total task-startup-failure-total],
  "worker_connector" => %w[
    connector-running-task-count connector-paused-task-count connector-failed-task-count
    connector-unassigned-task-count connector-restarting-task-count connector-destroyed-task-count connector-total-task-count
  ],
  "connector" => %w[status],
  "task" => %w[status running-ratio pause-ratio batch-size-avg batch-size-max offset-commit-avg-time-ms],
  "source_task" => %w[
    poll-batch-avg-time-ms poll-batch-max-time-ms source-record-poll-rate source-record-poll-total
    source-record-write-rate source-record-active-count source-record-active-count-avg source-record-active-count-max
  ],
  "task_errors" => %w[total-record-errors total-record-failures total-errors-logged]
}.freeze

# RD-04 (XD-07): the contract SMT's KIP-877 quarantine counters, one per
# allow-listed contract plus "unapproved", captured with JmxTool from the same
# image running the Open Finance SMT plugin:
#   kafka.connect:type=plugins,connector=<name>,task=0,transformation=contract,
#     contract="openfinance.payment-submitted:1"   (quoted: the value has a ':')
#   ...,contract=unapproved
PLUGIN_BEANS = {
  "openfinance.payment-submitted:1" =>
    "kafka.connect<type=plugins, connector=#{CONNECTOR}, task=0, transformation=contract, contract=\"openfinance.payment-submitted:1\">",
  "unapproved" => "kafka.connect<type=plugins, connector=#{CONNECTOR}, task=0, transformation=contract, contract=unapproved>"
}.freeze
QUARANTINE_METRIC = "kafka_connect_open_finance_quarantined_records_total".freeze

def sample_value(attribute)
  attribute == "status" ? "running" : "42"
end

JMX_SAMPLES = (
  DEBEZIUM_STREAMING_BEANS.product(DEBEZIUM_ATTRIBUTES) +
  DEBEZIUM_ATTRIBUTES.map { |attribute| ["debezium.postgres<type=connector-metrics, context=snapshot, server=opf>", attribute] } +
  CONNECT_ATTRIBUTES.flat_map { |bean, attributes| attributes.map { |attribute| [CONNECT_BEANS.fetch(bean), attribute] } } +
  PLUGIN_BEANS.values.map { |bean| [bean, "quarantined-records-total"] }
).map { |bean, attribute| "#{bean}<>#{attribute}: #{sample_value(attribute)}" }.freeze

CHART_JMX = chart_jmx_config
LOCAL_JMX = local_jmx_config(root)

assertion("D8", "local parity") do |reasons|
  next reasons << "the chart renders no -connect-jmx ConfigMap config.yml mapping" unless CHART_JMX.is_a?(Hash)
  next reasons << "#{LOCAL_JMX_CONFIG_PATH} is missing or not a mapping" unless LOCAL_JMX.is_a?(Hash)
  if read(root, LOCAL_JMX_CONFIG_PATH).include?("debezium.postgresql")
    reasons << "#{LOCAL_JMX_CONFIG_PATH} uses the domain debezium.postgresql; Debezium registers debezium.postgres"
  end
  %w[rules lowercaseOutputName lowercaseOutputLabelNames].each do |key|
    reasons << "#{LOCAL_JMX_CONFIG_PATH} #{key} differs from the chart rule set" unless LOCAL_JMX[key] == CHART_JMX[key]
  end
  connect = compose_service(COMPOSE, "kafka-connect").fetch("environment", {})
  local_target = "#{connect['JMXHOST']}:#{connect['JMXPORT']}"
  unless LOCAL_JMX["hostPort"] == local_target
    reasons << "#{LOCAL_JMX_CONFIG_PATH} hostPort is #{LOCAL_JMX['hostPort'].inspect}, docker-compose.yml kafka-connect serves JMX on #{local_target}"
  end
  exporter = compose_service(COMPOSE, "connect-jmx-exporter")
  unless (exporter["volumes"] || []).any? { |volume| volume.to_s.start_with?("./#{LOCAL_JMX_CONFIG_PATH}:") }
    reasons << "docker-compose.yml connect-jmx-exporter does not mount ./#{LOCAL_JMX_CONFIG_PATH}"
  end
end

assertion("D8", "MBean match") do |reasons|
  next reasons << "the chart renders no JMX rule set" unless CHART_JMX.is_a?(Hash)
  (CHART_JMX["rules"] || []).each do |rule|
    Regexp.new(rule["pattern"].to_s)
  rescue RegexpError => error
    reasons << "rule #{rule['name'].inspect} pattern does not compile: #{error.message}"
  end
  {
    "MilliSecondsBehindSource" => "debezium_milliseconds_behind_source",
    "NumberOfErroneousEvents" => "debezium_erroneous_events_total",
    "QueueRemainingCapacity" => "debezium_queue_remaining_capacity"
  }.each do |attribute, expected|
    DEBEZIUM_STREAMING_BEANS.each do |bean|
      exported = jmx_export(CHART_JMX, "#{bean}<>#{attribute}: 42")
      unless exported && exported["name"] == expected && exported["labels"] == { "server" => "opf" }
        reasons << "#{bean}<>#{attribute} exports #{exported.inspect}, expected #{expected}{server=\"opf\"}"
      end
    end
  end
  # The exporter matches unanchored, so a sibling attribute or the snapshot
  # context must not collide with a streaming series.
  series = Hash.new { |hash, key| hash[key] = [] }
  JMX_SAMPLES.each do |sample|
    exported = jmx_export(CHART_JMX, sample)
    series[[sample.split("<>").first, exported["name"], exported["labels"]]] << sample if exported
  end
  series.each do |(bean, name, labels), samples|
    next if samples.size == 1
    attributes = samples.map { |sample| sample.split("<>", 2).last }
    reasons << "#{bean}: #{name}#{labels.inspect} is exported by #{samples.size} attributes: #{attributes.join(' | ')}"
  end
  JMX_SAMPLES.grep(/context=snapshot/).each do |sample|
    exported = jmx_export(CHART_JMX, sample)
    reasons << "the snapshot MBean exports #{exported['name']} from #{sample}" if exported
  end
end

assertion("D8", "status rule") do |reasons|
  next reasons << "the chart renders no JMX rule set" unless CHART_JMX.is_a?(Hash)
  {
    "#{CONNECT_BEANS['task']}<>status: failed" =>
      ["kafka_connect_task_status", { "connector" => CONNECTOR, "task" => "0", "status" => "failed" }, 1],
    "#{CONNECT_BEANS['task']}<>status: running" =>
      ["kafka_connect_task_status", { "connector" => CONNECTOR, "task" => "0", "status" => "running" }, 1],
    "#{CONNECT_BEANS['connector']}<>status: failed" =>
      ["kafka_connect_connector_status", { "connector" => CONNECTOR, "status" => "failed" }, 1],
    "#{CONNECT_BEANS['worker_connector']}<>connector-failed-task-count: 1" =>
      ["kafka_connect_worker_connector_failed_task_count", { "connector" => CONNECTOR }, nil],
    "#{CONNECT_BEANS['task']}<>running-ratio: 1.0" =>
      ["kafka_connect_task_running_ratio", { "connector" => CONNECTOR, "task" => "0" }, nil],
    "#{CONNECT_BEANS['source_task']}<>poll-batch-avg-time-ms: 501.0" =>
      ["kafka_connect_source_task_poll_batch_avg_time_ms", { "connector" => CONNECTOR, "task" => "0" }, nil]
  }.each do |sample, (name, labels, value)|
    exported = jmx_export(CHART_JMX, sample)
    expected = { "name" => name, "labels" => labels, "value" => value }
    reasons << "#{sample} exports #{exported.inspect}, expected #{expected.inspect}" unless exported == expected
  end
end

# RD-04: every quarantine counter is exported as one COUNTER series labelled
# with the connector, task, transformation and the unquoted contract.
assertion("RD-04", "quarantine counter rule") do |reasons|
  next reasons << "the chart renders no JMX rule set" unless CHART_JMX.is_a?(Hash)
  PLUGIN_BEANS.each do |contract, bean|
    sample = "#{bean}<>quarantined-records-total: 1.0"
    exported = jmx_export(CHART_JMX, sample)
    expected = {
      "name" => QUARANTINE_METRIC,
      "labels" => { "connector" => CONNECTOR, "task" => "0", "transformation" => "contract", "contract" => contract },
      "value" => nil
    }
    reasons << "#{sample} exports #{exported.inspect}, expected #{expected.inspect}" unless exported == expected
  end
  rule = (CHART_JMX["rules"] || []).find { |entry| entry["name"].to_s.sub(/_total\z/, "") == QUARANTINE_METRIC.sub(/_total\z/, "") }
  reasons << "the #{QUARANTINE_METRIC} rule is not a COUNTER" unless rule && rule["type"] == "COUNTER"
end

DURATION_UNITS = { "ms" => 0.001, "s" => 1, "m" => 60, "h" => 3600, "d" => 86_400, "w" => 604_800, "y" => 31_536_000 }.freeze
PROMTOOL_NUMBER = /[-+]?\d+(?:\.\d+)?(?:[eE][-+]?\d+)?/.freeze

# A Prometheus duration such as "42m" or "1h30m", in seconds; nil otherwise.
def duration_seconds(text)
  parts = text.to_s.scan(/(\d+)(ms|s|m|h|d|w|y)/)
  return nil if parts.empty? || parts.map(&:join).join != text.to_s
  parts.sum { |amount, unit| amount.to_i * DURATION_UNITS.fetch(unit) }
end

# Expands promtool's input_series notation ("a", "axn", "a+bxn", "a-bxn", "_",
# "_xn", "stale") into one entry per sample: a Float, :missing or :stale.
# Returns nil for any other notation.
def promtool_samples(values)
  values.to_s.split.each_with_object([]) do |token, samples|
    case token
    when "stale" then samples << :stale
    when "_" then samples << :missing
    when /\A_x(\d+)\z/ then samples.concat(Array.new(Regexp.last_match(1).to_i, :missing))
    when /\A#{PROMTOOL_NUMBER}\z/o then samples << token.to_f
    when /\A(#{PROMTOOL_NUMBER})(?:([-+])(\d+(?:\.\d+)?))?x(\d+)\z/o
      start = Regexp.last_match(1).to_f
      step = Regexp.last_match(3).to_f * (Regexp.last_match(2) == "-" ? -1 : 1)
      (0..Regexp.last_match(4).to_i).each { |n| samples << start + (n * step) }
    else
      return nil
    end
  end
end

# The first sample of each registration of a counter series that is already
# non-zero, as [seconds, shape]: :absent_first when the series had no sample
# before, :after_stale_gap when it returns after a stale marker more than
# `window` seconds after its previous sample.
def born_non_zero(samples, interval, window)
  births = []
  previous = nil
  stale = false
  samples.each_with_index do |sample, index|
    next if sample == :missing
    if sample == :stale
      stale = true
      next
    end
    if sample.positive? && previous.nil?
      births << [index * interval, :absent_first]
    elsif sample.positive? && stale && (index - previous) * interval > window
      births << [index * interval, :after_stale_gap]
    end
    previous = index
    stale = false
  end
  births
end

# RD-04: applying an approved quarantine entry restarts the failed task, which
# registers the counter at 0 and drops the re-delivered row before the first
# scrape. The failed task unregistered its metrics, so Prometheus first sees
# the series at 1: absent first (the task restarted on another worker's
# instance) or back after a stale gap longer than the 15-minute window (same
# worker, triage and approval longer than the window). increase() is 0 for
# both, the KE-01 born-at-1 defect. Each shape needs a promtool case that
# fires OpenFinanceConnectorRecordQuarantined for that series' connector and
# contract within 15 minutes of its first sample.
QUARANTINE_ALERT = "OpenFinanceConnectorRecordQuarantined".freeze
QUARANTINE_WINDOW_SECONDS = 15 * 60

assertion("RD-04", "born-at-1 quarantine cases") do |reasons|
  proven = Set.new
  PROMTOOL_TESTS.each do |test|
    interval = duration_seconds(test["interval"] || "1m")
    next unless interval
    firing = (test["alert_rule_test"] || []).select do |entry|
      entry["alertname"] == QUARANTINE_ALERT && !Array(entry["exp_alerts"]).empty?
    end
    (test["input_series"] || []).each do |input|
      series = input["series"].to_s
      next unless series.start_with?("#{QUARANTINE_METRIC}{")
      labels = series.scan(/(\w+)="([^"]*)"/).to_h
      samples = promtool_samples(input["values"])
      next unless samples
      born_non_zero(samples, interval, QUARANTINE_WINDOW_SECONDS).each do |born, shape|
        fired = firing.any? do |entry|
          at = duration_seconds(entry["eval_time"])
          at && at >= born && at < born + QUARANTINE_WINDOW_SECONDS &&
            Array(entry["exp_alerts"]).any? do |alert|
              expected = alert["exp_labels"] || {}
              expected["connector"] == labels["connector"] && expected["contract"] == labels["contract"]
            end
        end
        proven << shape if fired
      end
    end
  end
  {
    absent_first: "a counter absent first and born non-zero (task restarted on another worker)",
    after_stale_gap: "a counter back non-zero after a stale gap longer than 15 minutes (task restarted on the same worker)"
  }.each do |shape, description|
    reasons << "no promtool test fires #{QUARANTINE_ALERT} within 15 minutes for #{description}" unless proven.include?(shape)
  end
end

assertion("D8", "metric provenance") do |reasons|
  next reasons << "the chart renders no JMX rule set" unless CHART_JMX.is_a?(Hash)
  produced = JMX_SAMPLES.each_with_object(Hash.new { |hash, key| hash[key] = Set.new }) do |sample, all|
    exported = jmx_export(CHART_JMX, sample)
    all[exported["name"]].merge(exported["labels"].keys) if exported
  end
  sources = RULE_FILES + Dir.glob(File.join(root, "monitoring/grafana/dashboards/*.json")).sort
  references = sources.flat_map do |source|
    File.read(source).scan(JMX_METRIC_REFERENCE).map { |name, matchers| [source.sub("#{root}/", ""), name, matchers] }
  end
  reasons << "no rule or dashboard references a debezium_* or kafka_connect_* metric" if references.empty?
  references.each do |source, name, matchers|
    next reasons << "#{source} uses #{name}, which the canonical JMX rules do not produce" unless produced.key?(name)
    matchers.to_s.scan(/([a-zA-Z_][a-zA-Z0-9_]*)\s*(?:=~|!~|!=|=)/).flatten.each do |label|
      next if produced[name].include?(label) || %w[job instance].include?(label)
      reasons << "#{source} selects #{name} by label #{label}, which the canonical JMX rules do not produce"
    end
  end
end

# D11: every local Alertmanager receiver delivers, and the local receiver posts
# to the Alloy loki.source.api endpoint, so drill alerts reach Loki as an alert
# and incident timeline (ST-039 Drill B, Expected Results 1 and Evidence 2; HLD
# § 21.5). The webhook stays inside the compose network.
ALERTMANAGER_CONFIG = YAML.safe_load(read(root, "monitoring/alertmanager/alertmanager.yml")) || {}
ALLOY_CONFIG = read(root, "monitoring/alloy/config.alloy")

def route_receivers(route)
  return [] unless route.is_a?(Hash)
  [route["receiver"]].compact + (route["routes"] || []).flat_map { |child| route_receivers(child) }
end

def alloy_blocks(text, component)
  text.scan(/^#{Regexp.escape(component)}\s+"([^"]+)"\s*\{(.*?)^\}/m)
end

assertion("D11", "receivers deliver") do |reasons|
  defined = (ALERTMANAGER_CONFIG["receivers"] || []).map { |receiver| [receiver["name"], receiver] }.to_h
  used = route_receivers(ALERTMANAGER_CONFIG["route"]).uniq
  reasons << "the route tree names no receiver" if used.empty?
  used.each do |name|
    receiver = defined[name]
    next reasons << "route receiver #{name} is not defined" unless receiver
    integrations = receiver.select { |key, value| key.end_with?("_configs") && value.is_a?(Array) && !value.empty? }
    reasons << "receiver #{name} has no *_configs integration, so its notifications are never delivered" if integrations.empty?
  end
end

assertion("D11", "sink wired") do |reasons|
  urls = (ALERTMANAGER_CONFIG["receivers"] || []).flat_map { |receiver| receiver["webhook_configs"] || [] }.map { |hook| hook["url"] }
  next reasons << "no receiver has a webhook_configs url" if urls.empty?
  api_ports = alloy_blocks(ALLOY_CONFIG, "loki.source.api").map do |label, body|
    forwards = body.match?(/forward_to\s*=\s*\[\s*loki\.(write|process)\.[a-z_]+\.receiver/)
    reasons << "loki.source.api \"#{label}\" does not forward to a Loki pipeline" unless forwards
    body[/listen_port\s*=\s*(\d+)/, 1]
  end.compact
  alertmanager = compose_service(COMPOSE, "alertmanager")
  urls.each do |url|
    match = %r{\Ahttp://([a-z0-9-]+):(\d+)(/\S*)\z}.match(url.to_s)
    next reasons << "webhook #{url.inspect} is not a local http://<service>:<port>/<path> URL" unless match
    host, port, path = match.captures
    service = COMPOSE.fetch("services")[host]
    next reasons << "webhook #{url} targets #{host}, which is not a docker-compose.yml service" unless service
    shared = Array(service["networks"]) & Array(alertmanager["networks"])
    reasons << "alertmanager and #{host} share no compose network" if shared.empty?
    reasons << "webhook #{url} port #{port} matches no loki.source.api listen_port in config.alloy" unless api_ports.include?(port)
    reasons << "webhook #{url} does not post to the raw push path /loki/api/v1/raw" unless path == "/loki/api/v1/raw"
    depends = alertmanager["depends_on"]
    depends = depends.keys if depends.is_a?(Hash)
    reasons << "docker-compose.yml alertmanager does not depend on #{host}" unless Array(depends).include?(host)
  end
end

# Cross-workstream rollout prerequisites and production posture are documented
# in docs/operations as numbered steps with their command or SQL (HLD § 12.2,
# § 14.2, § 18.2, § 22.1 and § 22.3; deployment guide § 5, § 8, § 11, § 12
# and § 13; observability runbook, Production Controls).
DEPLOYMENT_GUIDE = "docs/operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md".freeze
OBSERVABILITY_RUNBOOK = "docs/operations/OPEN_FINANCE_OBSERVABILITY_RUNBOOK.md".freeze
LEGACY_OUTBOX_QUERY = "SELECT id FROM open_finance.event_outbox WHERE jsonb_typeof(payload->'occurredAt') <> 'string' " \
                      "OR jsonb_typeof(payload->'requestedExecutionDate') NOT IN ('string','null')".freeze

# The body under a Markdown heading, up to the next heading of the same or a higher level.
def markdown_section(text, heading)
  level = heading[/\A#+/].size
  lines = text.lines
  start = lines.index { |line| line.chomp == heading }
  return nil unless start
  stop = lines[(start + 1)..-1].index { |line| line.match?(/\A\#{1,#{level}} /) }
  lines[(start + 1)...(stop ? start + 1 + stop : lines.size)].join
end

DOCUMENTED_PREREQUISITES = [
  ["XD-04", "consent rollout prerequisites", DEPLOYMENT_GUIDE, "### 13.1 Consent Connector Prerequisites", true, [
    /--topic openfinance\.provider\.consent\.v1\b/, /--topic open-finance-connect-heartbeat\.opf-consent\b/,
    /--topic open-finance-connect-heartbeat\.opf(?![-\w])/, /retention\.ms=604800000/, /retention\.ms=86400000/,
    /min\.insync\.replicas=2/, /kafka-acls\.sh .*--operation Write --operation Describe/m
  ]],
  ["XD-13", "DLT audit ACL", DEPLOYMENT_GUIDE, "### 8.1 Kafka ACL Prerequisites", true, [
    /--topic openfinance\.command\.payment-execution\.v1\.dlt\b/, /--group open-finance-payment-execution-v1-dlt-audit\b/,
    /--operation Read\b/, /kafka-acls\.sh/
  ]],
  ["XD-06", "DLT retention precondition", DEPLOYMENT_GUIDE, "### 11.1 DLT Retention Change to 14 Days", true, [
    /kafka-get-offsets\.sh .*--time -2/m, /kafka-get-offsets\.sh .*--time "\$T"/m, /FROM open_finance\.event_dlt_audit/,
    /retention\.ms=1209600000/, /2592000000/, /triage outcome/,
    # DLT-RETENTION: phase 1 holds 30 days through the release until the audit
    # group has read the DLT; disabling strimziTopics would delete the topics.
    /^\s*paymentExecutionDlt:\n\s*retentionMs: 2592000000$/m, /Phase 1/, /Phase 2/,
    /open-finance-payment-execution-v1-dlt-audit/, /Never set `strimziTopics\.enabled=false`/
  ]],
  # DLT-KEY (HLD § 14.2 and § 21.4): a replay keeps the event id, and
  # event_dlt_audit keeps one row per event and consumer group with the first
  # arrival's coordinates, so a replayed command that dead-letters again has no
  # row at its own coordinates. The retention precondition and the triage look
  # it up by the event id from its id header.
  ["DLT-KEY", "repeat arrival lookup by event_id", DEPLOYMENT_GUIDE, "### 11.1 DLT Retention Change to 14 Days", true, [
    /WHERE consumer_group = 'open-finance-payment-execution-v1'\s+AND event_id = :event_id;/, /`id` header/,
    /repeat_arrival=true/, /repeat arrival, the outcome must postdate the replay/
  ]],
  ["DLT-KEY", "repeat arrival triage", OBSERVABILITY_RUNBOOK, "### DLT Triage", false, [
    /repeat_arrival=true/, /adds no row/, /look it up by `event_id`/
  ]],
  ["XD-23", "legacy outbox rows query", DEPLOYMENT_GUIDE, "### 11.2 Legacy Outbox Rows Before a Connector Redeploy", true, [
    Regexp.new(Regexp.escape(LEGACY_OUTBOX_QUERY).gsub("\\ ", "\\s+")), /quarantine/
  ]],
  ["XD-03", "non-production topic recreation", DEPLOYMENT_GUIDE, "### 11.3 Non-Production Key-Encoding Cutover", true, [
    /kafka-topics\.sh .*--delete/m, /kafka-topics\.sh .*--create/m, /kafka-consumer-groups\.sh .*--reset-offsets --to-earliest/m,
    /StringDeserializer/, /[Nn]on-production/
  ]],
  ["XD-08", "required tenant value", DEPLOYMENT_GUIDE, "## 5. Platform Values", false, [/`tenant\.id`/, /OPF_TENANT_ID/]],
  ["XD-12", "required funds posture", DEPLOYMENT_GUIDE, "## 5. Platform Values", false, [
    /`funds\.reservationMode`/, /reservationMode: unavailable/, /503/
  ]],
  ["XD-09", "stdout logs and in-region telemetry", DEPLOYMENT_GUIDE, "## 5. Platform Values", false, [
    /OPF_LOG_FILE/, /stdout/, /in-region/, /OTLP/, /Loki/, /remote-write/
  ]],
  ["XD-09", "runbook telemetry residency", OBSERVABILITY_RUNBOOK, "## Production Controls", false, [/in-region/, /stdout/]],
  # DDD-05 (DDD principles § 2.2; implementation plan, Data parity): the
  # provider still validates payment consents against the seeded in-memory
  # adapter, so the funds posture and the production gate state the known gap.
  ["DDD-05", "seeded payment consent known gap (funds posture)", DEPLOYMENT_GUIDE, "## 5. Platform Values", false, [
    /Known gap/, /InMemoryPaymentConsentAdapter/, /Consent Authorization ACL/, /not production-ready/
  ]],
  ["DDD-05", "seeded payment consent known gap (production gate)", DEPLOYMENT_GUIDE, "## 12. Production Gate", false, [
    /Known gap/, /InMemoryPaymentConsentAdapter/, /Consent Authorization ACL/
  ]],
  # MIN-D-OPS (HLD § 21.3; XD-12): the API error procedure explains the
  # designed funds-unavailable 503 that the error-budget alert subtracts.
  ["MIN-D-OPS", "designed 503 explained", OBSERVABILITY_RUNBOOK, "### API Errors", false, [
    /designed HTTP 503/, /open_finance_funds_reservation_total\{outcome="unavailable"\}/, /funds\.reservationMode=unavailable/
  ]],
  # REDIS-TIMEOUT (HLD § 15.3 and § 20): the read-cache fallback procedure
  # separates the command budget from the connection budget that also bounds
  # DNS, TCP, TLS and HELLO/AUTH, with the variables operators set.
  ["REDIS-TIMEOUT", "read-cache Redis budgets", OBSERVABILITY_RUNBOOK, "### Redis Cache Fallback Surge", false, [
    /OPENFINANCE_<CTX>_REDIS_COMMAND_TIMEOUT/, /spring\.data\.redis\.timeout/,
    /OPENFINANCE_<CTX>_REDIS_CONNECTION_INIT_TIMEOUT/, /OPENFINANCE_<CTX>_REDIS_CONNECT_TIMEOUT/, /HELLO/,
    /reason="timeout"/, /reason="redis_error"/, /refuses to start/
  ]],
  # RC-02 (HLD § 15.3, § 21.1 and § 21.3; XD-18): the same procedure covers
  # the provider's idempotency cache, whose fallback lands on PostgreSQL and
  # the Hikari pool, not on MongoDB, with the provider's own Redis settings.
  ["RC-02", "provider idempotency-cache fallback", OBSERVABILITY_RUNBOOK, "### Redis Cache Fallback Surge", false, [
    /`cache="idempotency"`/, /PostgreSQL, not MongoDB/, /Hikari pool/, /OPF_REDIS_COMMAND_TIMEOUT/,
    /OPF_REDIS_CONNECT_TIMEOUT/, /openfinance_cache_requests_total\{cache="idempotency"/, /names the job `open-finance-provider`/
  ]],
  ["GATE", "production gate list", DEPLOYMENT_GUIDE, "## 12. Production Gate", false, [
    %r{scripts/verify-open-finance-k8s-ocp\.sh}, %r{scripts/verify-open-finance-observability\.sh}, /promtool/, /amtool/,
    /alloy validate/, /canary/, /\bkind\b/
  ]]
].freeze

# P-07 (HLD § 3.1 and § 14.2; ADR-015 § Compliance; XD-13): the DLT audit
# listener still uses the provider principal. That is a pending exception with
# an owner, compensating controls and an expiry, not accepted until the ARB and
# Technology Risk approve it; an operator never records it as accepted.
assertion("P-07", "DLT audit principal exception pending") do |reasons|
  section = markdown_section(read(root, DEPLOYMENT_GUIDE), "### 8.1 Kafka ACL Prerequisites")
  next reasons << "#{DEPLOYMENT_GUIDE} has no section '### 8.1 Kafka ACL Prerequisites'" unless section
  [/\| Owner \|/, /\| Compensating controls \|/, /\| Residual risk \|/, /\| Expiry \|/,
   /\| Status \| Pending/, /not accepted until the ARB and Technology Risk approve it/].each do |pattern|
    reasons << "§ 8.1 does not record the DLT audit principal exception with #{pattern.source}" unless section.match?(pattern)
  end
  if section.match?(/(record|treat|log)[^.\n]*\bas an accepted exception/i)
    reasons << "§ 8.1 lets operators record the DLT audit principal gap as an accepted exception without ARB and Technology Risk approval"
  end
  gate = markdown_section(read(root, DEPLOYMENT_GUIDE), "## 12. Production Gate").to_s
  unless gate.match?(/Pending exception P-07 .*ARB and Technology Risk approval/)
    reasons << "§ 12 Production Gate does not hold production approval for the pending P-07 exception"
  end
end

DOCUMENTED_PREREQUISITES.each do |finding, name, path, heading, stepwise, patterns|
  assertion(finding, name) do |reasons|
    section = markdown_section(read(root, path), heading)
    next reasons << "#{path} has no section '#{heading}'" unless section
    if stepwise
      reasons << "#{path} '#{heading}' has no numbered steps" unless section.match?(/^\d+\. /)
      reasons << "#{path} '#{heading}' has no command or SQL block" unless section.match?(/^\s*```(?:bash|sql)$/)
    end
    patterns.each do |pattern|
      reasons << "#{path} '#{heading}' does not document #{pattern.source}" unless section.match?(pattern)
    end
  end
end

# XD-06 (deployment doc § 11.1 step 3; HLD § 14.2 and § 17): the DLT retention
# precondition reads the original-record headers the DLT audit listener reads,
# preferred names first, with the byte encodings the listener accepts. The
# names are spring-kafka KafkaHeaders constants; the DLT header constants probe
# checks this table against the jar in the provider bootJar.
KAFKA_HEADER_CONSTANTS = {
  "ORIGINAL_TOPIC" => "kafka_original-topic", "ORIGINAL_PARTITION" => "kafka_original-partition",
  "ORIGINAL_OFFSET" => "kafka_original-offset", "DLT_ORIGINAL_TOPIC" => "kafka_dlt-original-topic",
  "DLT_ORIGINAL_PARTITION" => "kafka_dlt-original-partition", "DLT_ORIGINAL_OFFSET" => "kafka_dlt-original-offset"
}.freeze
DLT_AUDIT_LISTENER = "open-finance-context/open-finance-infrastructure/src/main/java/com/enterprise/openfinance/" \
                     "paymentinitiation/infrastructure/messaging/PaymentExecutionDltAuditListener.java".freeze
File.write(File.join(work_dir, "kafka-header-constants.txt"),
           KAFKA_HEADER_CONSTANTS.map { |constant, header| "#{constant}=#{header}\n" }.join)

assertion("XD-06", "DLT audit header names") do |reasons|
  lookups = read(root, DLT_AUDIT_LISTENER).scan(/firstPresent\(\s*headers,\s*KafkaHeaders\.(\w+),\s*KafkaHeaders\.(\w+)\s*\)/)
    .select { |preferred, _| preferred.match?(/\A(DLT_)?ORIGINAL_/) }
  reasons << "#{DLT_AUDIT_LISTENER} has #{lookups.size} original-header lookups, expected 3" unless lookups.size == 3
  section = markdown_section(read(root, DEPLOYMENT_GUIDE), "### 11.1 DLT Retention Change to 14 Days").to_s
  step = section[/^\d+\. [^\n]*original-record headers.*?(?=^\d+\. |\z)/m].to_s
  next reasons << "#{DEPLOYMENT_GUIDE} § 11.1 has no step that reads the original-record headers" if step.empty?
  lookups.flatten.reject { |constant| KAFKA_HEADER_CONSTANTS.key?(constant) }.each do |constant|
    reasons << "the listener reads KafkaHeaders.#{constant}, which the gate table does not map"
  end
  lookups.each do |preferred, fallback|
    first = KAFKA_HEADER_CONSTANTS[preferred]
    second = KAFKA_HEADER_CONSTANTS[fallback]
    next unless first && second
    first_at = step.index("`#{first}`")
    second_at = step.index("`#{second}`")
    reasons << "§ 11.1 header step does not name #{first}, which the listener reads first (KafkaHeaders.#{preferred})" unless first_at
    reasons << "§ 11.1 header step does not name the fallback #{second} (KafkaHeaders.#{fallback})" unless second_at
    reasons << "§ 11.1 header step names the fallback #{second} before #{first}" if first_at && second_at && second_at < first_at
  end
  ["4-byte big-endian int", "8-byte big-endian long"].each do |encoding|
    reasons << "§ 11.1 header step does not state the #{encoding} encoding the listener accepts" unless step.include?(encoding)
  end
end

# DLT-RETENTION (XD-06): every rollout path that can apply the chart's
# 14-day DLT retention points to the § 11.1 two-phase procedure: the
# Kubernetes and OpenShift installs (§ 6, § 7), the topic step of the
# database and connector sequence (§ 8 step 3) and the production gate (§ 12).
assertion("DLT-RETENTION", "section 11.1 referenced") do |reasons|
  guide = read(root, DEPLOYMENT_GUIDE)
  {
    "## 6. Kubernetes Deployment" => nil,
    "## 7. OpenShift Deployment" => nil,
    "## 8. Database and Connector Sequence" => /^3\. .*?(?=^\d+\. |\z)/m,
    "## 12. Production Gate" => nil
  }.each do |heading, step|
    section = markdown_section(guide, heading)
    next reasons << "#{DEPLOYMENT_GUIDE} has no section '#{heading}'" unless section
    text = step ? section[step].to_s : section
    reasons << "#{DEPLOYMENT_GUIDE} '#{heading}'#{step ? ' step 3' : ''} does not reference § 11.1" unless text.include?("§ 11.1")
  end
end

# XD-13 (deployment doc § 8.1 step 2; HLD § 14.2 and § 18.2): the DLT audit
# READ grants go to the principal the provider pod actually authenticates as.
# The audit consumer uses the one open-finance.kafka.security credential of
# the command consumer and retry producer, and the chart renders exactly one
# SASL JAAS configuration, so the grants name the provider principal. A
# dedicated DLT-audit credential must be rendered before the step may name
# another principal, and the step must then name its variable.
DLT_AUDIT_GRANT = /--allow-principal "User:([^"]+)" --operation Read \\\n\s*--(topic|group) (\S+)/.freeze

assertion("XD-13", "DLT audit principal") do |reasons|
  deployment = RENDER.find do |document|
    document["kind"] == "Deployment" &&
      (document.dig("spec", "template", "spec", "containers") || []).any? { |entry| entry["name"] == "provider" }
  end
  next reasons << "the provider Deployment is not rendered" unless deployment
  provider = deployment.dig("spec", "template", "spec", "containers").find { |entry| entry["name"] == "provider" }
  env = (provider["env"] || []).map { |entry| [entry["name"], entry["value"]] }.to_h
  credentials = env.keys.grep(/SASL_JAAS_CONFIG\z/)
  section = markdown_section(read(root, DEPLOYMENT_GUIDE), "### 8.1 Kafka ACL Prerequisites").to_s
  step = section[/^2\. .*?(?=^\d+\. |\z)/m].to_s
  next reasons << "#{DEPLOYMENT_GUIDE} § 8.1 has no step 2" if step.empty?
  grants = step.scan(DLT_AUDIT_GRANT)
  expected = {
    "topic" => "#{env['OPF_PAYMENT_EXECUTION_TOPIC']}.dlt",
    "group" => env["OPF_PAYMENT_EXECUTION_DLT_AUDIT_GROUP_ID"]
  }
  expected.each do |type, name|
    reasons << "§ 8.1 step 2 grants no READ on #{type} #{name}" unless grants.any? { |_, kind, target| kind == type && target == name }
  end
  principals = grants.map(&:first).uniq
  if credentials == ["OPF_KAFKA_SASL_JAAS_CONFIG"]
    unless principals == ["<provider-principal>"]
      reasons << "§ 8.1 step 2 grants READ to #{principals.inspect}, but the provider pod renders one Kafka credential " \
                 "(OPF_KAFKA_SASL_JAAS_CONFIG), so the grants must name \"<provider-principal>\""
    end
  else
    (credentials - ["OPF_KAFKA_SASL_JAAS_CONFIG"]).each do |credential|
      reasons << "§ 8.1 step 2 does not name the rendered DLT-audit credential #{credential}" unless step.include?(credential)
    end
  end
end

# KE-04 (deployment doc § 8.1 step 3; HLD § 12.2, § 14.1 and § 18.2; XD-06):
# topic and group ACLs deny by default, and the retry framework derives the
# retry-tier consumer groups from the rendered main group id, so the step
# grants READ on groups by PREFIXED pattern on that id, READ on the consumed
# retry tiers and WRITE on the tiers and the DLT, all to the provider
# principal. A literal grant on the main group alone leaves the retry
# containers unauthorized, and their commands expire unconsumed.
RETRY_TIERS = %w[retry.1m retry.15m].freeze

assertion("KE-04", "retry tier grants") do |reasons|
  deployment = RENDER.find do |document|
    document["kind"] == "Deployment" &&
      (document.dig("spec", "template", "spec", "containers") || []).any? { |entry| entry["name"] == "provider" }
  end
  next reasons << "the provider Deployment is not rendered" unless deployment
  provider = deployment.dig("spec", "template", "spec", "containers").find { |entry| entry["name"] == "provider" }
  env = (provider["env"] || []).map { |entry| [entry["name"], entry["value"]] }.to_h
  topic = env["OPF_PAYMENT_EXECUTION_TOPIC"].to_s
  group = env["OPF_PAYMENT_EXECUTION_GROUP_ID"].to_s
  section = markdown_section(read(root, DEPLOYMENT_GUIDE), "### 8.1 Kafka ACL Prerequisites").to_s
  step = section[/^3\. .*?(?=^\d+\. |\z)/m].to_s
  next reasons << "#{DEPLOYMENT_GUIDE} § 8.1 has no step 3" if step.empty?
  commands = step.scan(/^\s*kafka-acls\.sh .*?(?=^\s*kafka-acls\.sh |^\s*```)/m).map { |command| command.gsub(/\\\n\s*/, " ") }
  grant = lambda do |operation, pattern, kind, name|
    commands.any? do |command|
      command.include?('--allow-principal "User:<provider-principal>"') &&
        command.include?("--operation #{operation}") &&
        command.match?(/--#{kind} #{Regexp.escape(name)}(?=\s|\z)/) &&
        (pattern == "prefixed") == command.include?("--resource-pattern-type prefixed")
    end
  end
  reasons << "§ 8.1 step 3 grants no PREFIXED READ on group #{group}" unless grant.call("Read", "prefixed", "group", group)
  RETRY_TIERS.each do |tier|
    reasons << "§ 8.1 step 3 grants no literal READ on topic #{topic}.#{tier}" unless grant.call("Read", "literal", "topic", "#{topic}.#{tier}")
  end
  (RETRY_TIERS + ["dlt"]).each do |tier|
    reasons << "§ 8.1 step 3 grants no literal WRITE on topic #{topic}.#{tier}" unless grant.call("Write", "literal", "topic", "#{topic}.#{tier}")
  end
  if commands.any? { |command| command.include?("#{topic}.retry.2h") }
    reasons << "§ 8.1 step 3 grants access to #{topic}.retry.2h, which is provisioned but not consumed (XD-06)"
  end
end

# TRC-BLK-1 (XD-17; UAE-C32; DDD principles § 10; HLD § 23.2; deployment doc
# § 12): the provider's Testcontainers durability suites (integrationTest) are
# production evidence. The services gate executes them with --rerun and rejects
# a skipped, empty or restored report; a GitHub-hosted CI job (Docker present,
# CI=true) runs that gate, and the provider's GitLab pipeline runs the suites
# with a Docker-in-Docker service.
SERVICES_GATE = "scripts/verify-open-finance-services.sh".freeze
CI_WORKFLOW = ".github/workflows/ci.yml".freeze
PROVIDER_GITLAB_CI = "services/bounded-contexts/open-finance-context/.gitlab-ci.yml".freeze
PROVIDER_DURABILITY_TASK = ":open-finance-context:open-finance-infrastructure:integrationTest".freeze

# Joins backslash-continued shell lines so one command reads as one line.
def shell_commands(text)
  text.gsub(/\\\n\s*/, " ")
end

# The GitHub Actions jobs with a step that runs the script, on a GitHub-hosted
# Linux runner (Docker present) without CI or ALLOW_MISSING_* overrides.
def ci_jobs_running(root, script)
  jobs = YAML.safe_load(read(root, CI_WORKFLOW), aliases: true).fetch("jobs", {})
  jobs.select do |_, job|
    steps = job["steps"] || []
    env = (job["env"] || {}).merge(*steps.map { |step| step["env"] || {} })
    job["runs-on"].to_s.start_with?("ubuntu-") &&
      env.fetch("CI", "true").to_s == "true" && env.keys.none? { |key| key.start_with?("ALLOW_MISSING_") } &&
      steps.any? { |step| shell_commands(step["run"].to_s).match?(/(?:\A|\s)(?:bash\s+)?#{Regexp.escape(script)}(?:\s|\z)/) }
  end
end

assertion("TRC-BLK-1", "provider durability suites gated") do |reasons|
  gate = shell_commands(read(root, SERVICES_GATE))
  unless gate.match?(/"\$GRADLE" [^\n]*#{Regexp.escape(PROVIDER_DURABILITY_TASK)} --rerun/)
    reasons << "#{SERVICES_GATE} does not execute #{PROVIDER_DURABILITY_TASK} with --rerun through the wrapper"
  end
  provider_dir = gate.include?('provider_module="$REPOSITORY_ROOT/open-finance-context/open-finance-infrastructure"') ?
    '(?:open-finance-context/open-finance-infrastructure|\$provider_module)' : 'open-finance-context/open-finance-infrastructure'
  unless gate.match?(%r{^\s*require_test_evidence [^\n]*#{provider_dir}/build/test-results/integrationTest"? "TEST-\*\.xml" docker\b})
    reasons << "#{SERVICES_GATE} does not require docker-kind evidence from every provider integrationTest report"
  end
  reasons << "no #{CI_WORKFLOW} job runs #{SERVICES_GATE} on a GitHub-hosted runner with CI=true" if ci_jobs_running(root, SERVICES_GATE).empty?
  gitlab = YAML.safe_load(read(root, PROVIDER_GITLAB_CI), aliases: true) || {}
  provider_jobs = gitlab.select do |_, job|
    job.is_a?(Hash) && Array(job["script"]).any? { |line| line.to_s.include?(PROVIDER_DURABILITY_TASK) } &&
      Array(job["services"]).any? { |service| service.to_s.match?(/\Adocker:[\w.]+-dind\z/) }
  end
  reasons << "#{PROVIDER_GITLAB_CI} has no job that runs #{PROVIDER_DURABILITY_TASK} with a docker:dind service" if provider_jobs.empty?
  section = markdown_section(read(root, DEPLOYMENT_GUIDE), "## 12. Production Gate").to_s
  bullet = section[%r{^- `scripts/verify-open-finance-services\.sh`[^\n]*}].to_s
  reasons << "#{DEPLOYMENT_GUIDE} § 12 does not list the provider durability suites under the services gate" unless
    bullet.include?("integrationTest") && bullet.include?("skipped")
end

# TRC-BLK-2 (XD-17; UAE-C32; HLD § 23.1 Redis tests; deployment doc § 12 and
# § 13): the Testcontainers suites of the standalone services are production
# evidence. Their GitLab quality_gate has a Docker-in-Docker service, their
# Jenkins pipeline exports CI=true (Jenkins does not set it), so a missing
# Docker fails the suites instead of skipping them, and the services gate
# requires docker-kind evidence from them: consent's PostgreSQL integrationTest
# and the account-information services' container suites.
CONTAINER_EVIDENCE_SERVICES = {
  "openfinance-consent-authorization-service" => ["integrationTest", "TEST-*.xml"],
  "openfinance-banking-metadata-service" => ["test", "TEST-*ContainerIntegrationTest.xml"],
  "openfinance-business-financial-data-service" => ["test", "TEST-*ContainerIntegrationTest.xml"],
  "openfinance-personal-financial-data-service" => ["test", "TEST-*ContainerIntegrationTest.xml"]
}.freeze

assertion("TRC-BLK-2", "service container suites gated") do |reasons|
  gate = shell_commands(read(root, SERVICES_GATE))
  CONTAINER_EVIDENCE_SERVICES.each do |service, (task, glob)|
    gitlab = YAML.safe_load(read(root, "services/#{service}/.gitlab-ci.yml"), aliases: true) || {}
    quality_gate = gitlab["quality_gate"] || {}
    unless Array(quality_gate["services"]).any? { |entry| entry.to_s.match?(/\Adocker:[\w.]+-dind\z/) } &&
           quality_gate.dig("variables", "DOCKER_HOST").to_s.start_with?("tcp://docker:")
      reasons << "services/#{service}/.gitlab-ci.yml quality_gate has no docker:dind service with DOCKER_HOST tcp://docker:*"
    end
    jenkinsfile = read(root, "services/#{service}/Jenkinsfile")
    environment = jenkinsfile[/environment\s*\{(.*?)\}/m, 1].to_s
    reasons << "services/#{service}/Jenkinsfile does not export CI = 'true'" unless environment.match?(/^\s*CI\s*=\s*'true'\s*$/)
    unless gate.match?(/^\s*#{Regexp.escape(service)}\) echo "#{task} #{Regexp.escape(glob)}[ "]/)
      reasons << "#{SERVICES_GATE} container_evidence does not name #{service}'s #{task} #{glob}"
    end
  end
  unless gate.match?(%r{^\s*require_test_evidence [^\n]*/build/test-results/\$evidence_task" "\$evidence_glob" docker\b})
    reasons << "#{SERVICES_GATE} does not require docker-kind evidence from each service's container suites"
  end
end

# MIN-D-OPS (K8S-02; deployment doc § 12): the deployment gate runs in CI, on
# the Helm version it is verified with, not only by hand; a floating Helm
# changes lint and render behaviour under the gate.
assertion("MIN-D-OPS", "deployment gate in CI") do |reasons|
  jobs = ci_jobs_running(root, "scripts/verify-open-finance-k8s-ocp.sh")
  next reasons << "no #{CI_WORKFLOW} job runs scripts/verify-open-finance-k8s-ocp.sh" if jobs.empty?
  jobs.each do |name, job|
    helm = (job["steps"] || []).find { |step| step["uses"].to_s.start_with?("azure/setup-helm@") }
    version = helm && helm.dig("with", "version").to_s
    reasons << "#{CI_WORKFLOW} job #{name} does not pin Helm to an exact vX.Y.Z version" unless version.to_s.match?(/\Av\d+\.\d+\.\d+\z/)
  end
end

# XD-07 (HLD § 21.3: only page-worthy conditions page; deployment doc § 2 and
# § 13.1; XD-04): the consent connector ships with its own rollout, so the
# missing-slot page for its slot is scoped to that connector being registered,
# with the connector and slot names of its committed definition. A bare
# absent() on the consent slot would page permanently wherever the consent
# connector is not yet registered.
assertion("XD-07", "consent slot page scoped to the consent connector") do |reasons|
  consent = JSON.parse(read(root, "services/openfinance-consent-authorization-service/deploy/debezium-connector.json"))
  name = consent.fetch("name")
  slot = consent.fetch("config").fetch("slot.name")
  rules = YAML.safe_load(read(root, "monitoring/prometheus/rules/open-finance-alerts.yml")).fetch("groups").flat_map { |group| group["rules"] }
  rule = rules.find { |entry| entry["alert"] == "PostgreSQLLogicalSlotMissing" }
  next reasons << "no PostgreSQLLogicalSlotMissing rule" unless rule
  expr = rule["expr"].to_s.gsub(/\s+/, " ")
  scoped = Regexp.new(Regexp.escape("absent(pg_replication_slots_retained_wal_bytes{slot_name=\"#{slot}\"}) and on () " \
                                    "(count(last_over_time(kafka_connect_connector_status{connector=\"#{name}\"}["))
  reasons << "the #{slot} branch is not scoped to the registered connector #{name}: #{expr}" unless expr.match?(scoped)
  unscoped = expr.scan(/absent\([^)]*slot_name="#{Regexp.escape(slot)}"[^)]*\)/).size
  reasons << "the expression checks #{slot} #{unscoped} times; only the scoped branch may" unless unscoped == 1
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
    "${POSTGRES_IMAGE}" "${POSTGRES_EXPORTER_IMAGE}" "${KAFKA_IMAGE}" "${JMX_EXPORTER_IMAGE}"; do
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

  echo "==> Alertmanager inhibition probe"
  # XD-07 (HLD § 21.3): the reference Alertmanager, without a network, receives
  # alerts through amtool. A critical slot alert must not suppress another
  # slot's WAL warning, it must still suppress its own slot's warning, and a
  # critical alert without slot_name still suppresses a warning of its service.
  inhibit_container="open-finance-gate-alertmanager-$$-${RANDOM}"
  GATE_CONTAINERS+=("${inhibit_container}")
  inhibit_status=0
  amtool_gate() {
    docker exec "${inhibit_container}" amtool --alertmanager.url=http://127.0.0.1:9093 "$@"
  }
  if ! docker run -d --pull never --network none --name "${inhibit_container}" \
    --read-only --tmpfs /alertmanager --cap-drop ALL --security-opt no-new-privileges \
    --mount "type=bind,source=${ROOT_DIR}/monitoring/alertmanager/alertmanager.yml,target=/etc/alertmanager/alertmanager.yml,readonly" \
    "${ALERTMANAGER_IMAGE}" --config.file=/etc/alertmanager/alertmanager.yml \
    --storage.path=/alertmanager --cluster.listen-address= >/dev/null; then
    inhibit_status=1
  else
    for _ in $(seq 1 30); do
      amtool_gate config show >/dev/null 2>&1 && break
      sleep 1
    done
    (
      set -e
      amtool_gate alert add PostgreSQLLogicalSlotMissing severity=critical service=postgres slot_name=open_finance_consent_outbox_v1
      amtool_gate alert add PostgreSQLLogicalSlotWalRetentionWarning severity=warning service=postgres slot_name=open_finance_outbox_v1
      amtool_gate alert add PostgreSQLLogicalSlotWalRetentionHigh severity=critical service=postgres slot_name=open_finance_payment_probe_v1
      amtool_gate alert add PostgreSQLLogicalSlotWalRetentionWarning severity=warning service=postgres slot_name=open_finance_payment_probe_v1
      amtool_gate alert add OpenFinanceConnectorTaskNotRunning severity=critical service=debezium connector=gate-probe
      amtool_gate alert add GateProbeDebeziumWarning severity=warning service=debezium
    ) >/dev/null || inhibit_status=1
    if [[ "${inhibit_status}" -eq 0 ]]; then
      sleep 2
      amtool_gate alert query --active --inhibited -o extended >"${WORK_DIR}/inhibition.txt" 2>&1 || inhibit_status=1
      ruby - "${WORK_DIR}/inhibition.txt" <<'RUBY' || inhibit_status=1
rows = File.readlines(ARGV.first).drop(1).map do |line|
  labels = line.scan(/([a-z_]+)="([^"]*)"/).to_h
  [labels, line.split.last]
end
state = lambda do |alertname, slot|
  row = rows.find { |labels, _| labels["alertname"] == alertname && labels["slot_name"] == slot }
  row && row.last
end
failures = []
{
  ["PostgreSQLLogicalSlotWalRetentionWarning", "open_finance_outbox_v1"] => "active",
  ["PostgreSQLLogicalSlotWalRetentionWarning", "open_finance_payment_probe_v1"] => "suppressed",
  ["GateProbeDebeziumWarning", nil] => "suppressed",
  ["PostgreSQLLogicalSlotMissing", "open_finance_consent_outbox_v1"] => "active"
}.each do |(alertname, slot), expected|
  actual = state.call(alertname, slot)
  failures << "#{alertname} #{slot || '(no slot)'} is #{actual.inspect}, expected #{expected}" unless actual == expected
end
if failures.empty?
  puts "Alertmanager inhibition probe assertions passed."
else
  failures.each { |failure| warn "XD-07: inhibition probe: #{failure}" }
  exit 1
end
RUBY
    fi
  fi
  if [[ "${inhibit_status}" -ne 0 ]]; then
    echo "XD-07: inhibition probe: the reference Alertmanager inhibits across slots or not at all" >&2
    status=1
  fi

  echo "==> alloy validate"
  if ! docker run --rm --pull never --network none \
    -v "${ROOT_DIR}/monitoring/alloy:/alloy-config:ro" \
    "${ALLOY_IMAGE}" validate /alloy-config/config.alloy; then
    echo "GATE: alloy validate failed" >&2
    status=1
  fi

  echo "==> docker compose config"
  # D12: both local stacks stay valid Compose files after the Flyway services
  # were added. The command reads the files only; it pulls and starts nothing.
  for compose_file in docker-compose.yml docker-compose.open-finance-eventing.yml; do
    if ! docker compose --project-directory "${ROOT_DIR}" -f "${ROOT_DIR}/${compose_file}" config --quiet; then
      echo "D12: compose config: ${compose_file} is not a valid Compose file" >&2
      status=1
    fi
  done

  echo "==> Open Finance Flyway scope probe"
  # D12 (deployment doc § 8 steps 1 and 2; ADR-015; DDD principles § 2):
  # docker-compose.yml shares banking_system with the monolith, whose initdb
  # leaves public.underwriters behind (V10 creates it, then stops). The compose
  # PostgreSQL image gets that table, then the provider's own Flyway engine
  # (from the bootJar, run in the Debezium image's JDK) migrates the same
  # database four times, without a network:
  #   control   Flyway's defaults must stop on the non-empty public schema,
  #             which proves the fixture reproduces the monolith database;
  #   oneshot   the open-finance-flyway FLYWAY_* variables and the directory it
  #             mounts at /flyway/sql must apply every V*.sql migration;
  #   rerun     the same service must then report the schema up to date;
  #   provider  banking-app's SPRING_FLYWAY_* variables over the provider's
  #             spring.flyway settings, bound by Spring Boot, with the packaged
  #             migrations, must find the same history and apply nothing.
  # public keeps only the monolith table, and no baseline row is written.
  flyway_dir="${WORK_DIR}/flyway-probe"
  flyway_status=0
  flyway_postgres="open-finance-gate-flyway-postgres-$$-${RANDOM}"
  GATE_CONTAINERS+=("${flyway_postgres}")
  mkdir -p "${flyway_dir}"
  if [[ ! -f "${ROOT_DIR}/${PROVIDER_BOOT_JAR}" ]]; then
    echo "D12: flyway scope probe: ${PROVIDER_BOOT_JAR} is missing; build it first (deployment doc § 3)" >&2
    flyway_status=1
  else
    ruby - "${ROOT_DIR}" "${flyway_dir}" "${PROVIDER_YAML}" <<'RUBY' || flyway_status=1
require "shellwords"
require "yaml"

root, out_dir, provider_yaml = ARGV
services = YAML.safe_load(File.read(File.join(root, "docker-compose.yml")), aliases: true).fetch("services")
# An unset "${VAR:-default}" reference resolves to its default.
expand = ->(value) { value.to_s.gsub(/\$\{[A-Z0-9_]+:-([^}]*)\}/, '\1') }
environment = lambda do |name|
  env = services.fetch(name).fetch("environment", {}) || {}
  env = env.map { |entry| entry.to_s.split("=", 2) }.to_h if env.is_a?(Array)
  env.to_h { |key, value| [key.to_s, expand.call(value)] }
end
postgres = environment.call("postgres")
flyway = environment.call("open-finance-flyway")
provider = environment.call("banking-app")
user = postgres.fetch("POSTGRES_USER")
database = postgres.fetch("POSTGRES_DB")
url = "jdbc:postgresql://127.0.0.1:5432/#{database}"

mount = (services.fetch("open-finance-flyway")["volumes"] || []).map(&:to_s).find { |volume| volume.split(":")[1] == "/flyway/sql" }
abort "D12: flyway scope probe: open-finance-flyway mounts nothing at /flyway/sql" unless mount
migrations = mount.split(":").first.sub(%r{\A\./}, "")
versions = Dir.glob(File.join(root, migrations, "V*__*.sql")).map { |path| File.basename(path)[/\AV([0-9._]+)__/, 1] }
abort "D12: flyway scope probe: no V*__*.sql migration in #{migrations}" if versions.empty?

# The one-shot service as the Flyway CLI reads it; trust authentication
# replaces the password on the network-less database.
oneshot = flyway.select { |key, _| key.start_with?("FLYWAY_") }.reject { |key, _| key == "FLYWAY_PASSWORD" }
  .merge("FLYWAY_URL" => url, "FLYWAY_USER" => user)
control = oneshot.reject { |key, _| %w[FLYWAY_SCHEMAS FLYWAY_DEFAULT_SCHEMA].include?(key) }
# The provider: spring.flyway from its profile YAML, overridden by the compose
# environment, as Spring Boot orders the two sources.
spring_flyway = YAML.load_stream(File.read(File.join(root, provider_yaml))).compact
  .map { |document| document.dig("spring", "flyway") }.compact.reduce({}, :merge)
boot = spring_flyway.to_h { |key, value| ["SPRING_FLYWAY_#{key.to_s.upcase.tr('-', '_')}", Array(value).join(",")] }
  .merge(provider.select { |key, _| key.start_with?("SPRING_FLYWAY_") })
  .merge("PROBE_JDBC_URL" => url, "PROBE_JDBC_USER" => user)

write_env = lambda do |name, env|
  File.write(File.join(out_dir, "#{name}.env"), env.sort.map { |key, value| "#{key}=#{Shellwords.escape(value)}\n" }.join)
end
write_env.call("control", control)
write_env.call("oneshot", oneshot)
write_env.call("rerun", oneshot)
write_env.call("provider", boot)
File.write(File.join(out_dir, "database"), "#{user}\n#{database}\n#{migrations}\n")
File.write(File.join(out_dir, "versions"), versions.sort_by { |version| version.split(/[._]/).map(&:to_i) }.join("\n") + "\n")
RUBY
  fi

  cat >"${flyway_dir}/FlywayScopeProbe.java" <<'JAVA'
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.output.MigrateResult;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.flyway.autoconfigure.FlywayProperties;
import org.springframework.core.env.StandardEnvironment;

// "cli": Flyway configured only from FLYWAY_* variables, as the flyway/flyway
// image is. "boot": spring.flyway bound from the process environment by Spring
// Boot, with the settings that decide the schema and history table mapped as
// FlywayAutoConfiguration maps them.
public class FlywayScopeProbe {
    public static void main(String[] args) {
        String run = args[0];
        try {
            FluentConfiguration configuration = "provider".equals(run) ? boot() : Flyway.configure().envVars();
            MigrateResult result = configuration.load().migrate();
            System.out.println("PROBE " + run + " ok schema=" + result.schemaName + " executed="
                    + result.migrationsExecuted + " version=" + result.targetSchemaVersion);
        } catch (RuntimeException failure) {
            System.out.println("PROBE " + run + " failed " + String.valueOf(failure.getMessage()).replaceAll("\\s+", " "));
        }
    }

    private static FluentConfiguration boot() {
        StandardEnvironment environment = new StandardEnvironment();
        ConfigurationPropertySources.attach(environment);
        FlywayProperties properties = Binder.get(environment).bind("spring.flyway", FlywayProperties.class)
                .orElseGet(FlywayProperties::new);
        FluentConfiguration configuration = Flyway.configure()
                .dataSource(System.getenv("PROBE_JDBC_URL"), System.getenv("PROBE_JDBC_USER"), null)
                .locations(properties.getLocations().toArray(String[]::new))
                .schemas(properties.getSchemas().toArray(String[]::new))
                .createSchemas(properties.isCreateSchemas())
                .table(properties.getTable())
                .baselineOnMigrate(properties.isBaselineOnMigrate());
        if (properties.getDefaultSchema() != null) {
            configuration.defaultSchema(properties.getDefaultSchema());
        }
        return configuration;
    }
}
JAVA

  # shellcheck disable=SC2016 # expanded inside the container
  flyway_probe_script='
    cd /tmp
    mkdir -p lib boot
    unzip -q -j -o /probe-jar/provider.jar "BOOT-INF/lib/flyway-*" "BOOT-INF/lib/postgresql-*" \
      "BOOT-INF/lib/jackson-core-2*" "BOOT-INF/lib/jackson-databind-2*" "BOOT-INF/lib/jackson-annotations-2*" \
      "BOOT-INF/lib/spring-boot-4*" "BOOT-INF/lib/spring-boot-flyway-*" "BOOT-INF/lib/spring-core-*" \
      "BOOT-INF/lib/spring-beans-*" "BOOT-INF/lib/spring-context-7*" "BOOT-INF/lib/commons-logging-*" \
      "BOOT-INF/lib/jspecify-*" -d lib
    unzip -q -o /probe-jar/provider.jar "BOOT-INF/classes/db/migration/*" -d boot
    for run in control oneshot rerun provider; do
      (set -a; . "/probe/${run}.env"; set +a
        java -cp "/tmp/lib/*:/tmp/boot/BOOT-INF/classes" /probe/FlywayScopeProbe.java "${run}")
    done
  '
  if [[ "${flyway_status}" -eq 0 ]]; then
    { read -r flyway_user; read -r flyway_database; read -r flyway_migrations; } <"${flyway_dir}/database"
    psql_flyway() {
      docker exec "${flyway_postgres}" psql -U "${flyway_user}" -d "${flyway_database}" -h 127.0.0.1 -qAt -v ON_ERROR_STOP=1 "$@"
    }
    (
      docker run -d --pull never --network none --name "${flyway_postgres}" \
        -e POSTGRES_HOST_AUTH_METHOD=trust -e POSTGRES_USER="${flyway_user}" -e POSTGRES_DB="${flyway_database}" \
        "${POSTGRES_IMAGE}" >/dev/null || exit 1
      for _ in $(seq 1 60); do
        psql_flyway -c 'SELECT 1' >/dev/null 2>&1 && break
        sleep 1
      done
      psql_flyway -c 'CREATE TABLE public.underwriters (id bigint PRIMARY KEY)' >/dev/null || exit 1
      docker run --rm --pull never --network "container:${flyway_postgres}" \
        --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges \
        --mount "type=bind,source=${ROOT_DIR}/${PROVIDER_BOOT_JAR},target=/probe-jar/provider.jar,readonly" \
        --mount "type=bind,source=${ROOT_DIR}/${flyway_migrations},target=/flyway/sql,readonly" \
        --mount "type=bind,source=${flyway_dir},target=/probe,readonly" \
        --entrypoint /bin/sh "${DEBEZIUM_CONNECT_IMAGE}" -ec "${flyway_probe_script}" >"${flyway_dir}/runs.txt" 2>&1 || exit 1
      psql_flyway -c "SELECT table_schema || '.' || table_name FROM information_schema.tables
        WHERE table_schema IN ('public', 'open_finance') ORDER BY 1" >"${flyway_dir}/tables.txt" || exit 1
      psql_flyway -c "SELECT installed_rank || '|' || coalesce(version, '') || '|' || description || '|' || success
        FROM open_finance.flyway_schema_history ORDER BY installed_rank" >"${flyway_dir}/history.txt" 2>&1 || true
    ) || flyway_status=1
  fi
  if [[ "${flyway_status}" -eq 0 ]]; then
    ruby - "${flyway_dir}" <<'RUBY' || flyway_status=1
dir = ARGV.first
read = ->(name) { File.exist?(File.join(dir, name)) ? File.readlines(File.join(dir, name)).map(&:strip) : [] }
runs = read.call("runs.txt").grep(/\APROBE /).to_h { |line| line.split(" ", 3)[1..2] }
versions = read.call("versions")
tables = read.call("tables.txt")
history = read.call("history.txt").grep(/\A\d+\|/).map { |line| line.split("|", -1) }
failures = []
applied = "ok schema=open_finance executed=#{versions.size} version=#{versions.last}"
up_to_date = "ok schema=open_finance executed=0 version="
{
  "control" => ->(out) { out.to_s.include?('Found non-empty schema(s) "public" but no schema history table') },
  "oneshot" => ->(out) { out == applied },
  "rerun" => ->(out) { out.to_s.start_with?(up_to_date) },
  "provider" => ->(out) { out.to_s.start_with?(up_to_date) }
}.each do |run, expected|
  failures << "#{run}: #{runs[run] || 'did not run'}" unless expected.call(runs[run])
end
public_tables = tables.select { |table| table.start_with?("public.") }
failures << "public holds #{public_tables.inspect}, expected only the monolith table" unless public_tables == ["public.underwriters"]
%w[open_finance.flyway_schema_history open_finance.event_outbox].each do |table|
  failures << "#{table} does not exist" unless tables.include?(table)
end
recorded = history.map { |row| row[1] }.reject(&:empty?)
failures << "open_finance.flyway_schema_history records #{recorded.inspect}, expected #{versions.inspect}" unless recorded == versions
history.each do |row|
  failures << "history row #{row.join('|')} is a baseline or failed" if row[2].to_s.include?("Baseline") || row[3] != "true"
end

if failures.empty?
  runs.each { |run, out| puts "  #{run}: #{out}" }
  puts "Flyway scope probe assertions passed."
else
  failures.each { |failure| warn "D12: flyway scope probe: #{failure}" }
  exit 1
end
RUBY
  fi
  if [[ "${flyway_status}" -ne 0 ]]; then
    echo "D12: flyway scope probe: the Open Finance migrations do not apply to the shared compose database as required" >&2
    [[ -s "${flyway_dir}/runs.txt" ]] && grep -v '^PROBE ' "${flyway_dir}/runs.txt" | tail -n 15 >&2
    status=1
  fi

  echo "==> DLT audit header constants probe"
  # XD-06: the header names that deployment doc § 11.1 step 3 and the static
  # "DLT audit header names" assertion use are the KafkaHeaders constants of the
  # spring-kafka jar the provider ships, read by reflection from the bootJar.
  headers_dir="${WORK_DIR}/dlt-header-constants"
  mkdir -p "${headers_dir}"
  cat >"${headers_dir}/KafkaHeaderNames.java" <<'JAVA'
public class KafkaHeaderNames {
    public static void main(String[] args) throws Exception {
        Class<?> headers = Class.forName("org.springframework.kafka.support.KafkaHeaders");
        for (String constant : args) {
            System.out.println(constant + "=" + headers.getField(constant).get(null));
        }
    }
}
JAVA
  headers_status=0
  if [[ ! -f "${ROOT_DIR}/${PROVIDER_BOOT_JAR}" || ! -s "${WORK_DIR}/kafka-header-constants.txt" ]]; then
    echo "XD-06: DLT header constants probe: the provider bootJar or the static header table is missing" >&2
    headers_status=1
  else
    cp "${WORK_DIR}/kafka-header-constants.txt" "${headers_dir}/expected.txt"
    # shellcheck disable=SC2016 # expanded inside the container
    if ! docker run --rm --pull never --network none \
      --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges \
      --mount "type=bind,source=${ROOT_DIR}/${PROVIDER_BOOT_JAR},target=/probe-jar/provider.jar,readonly" \
      --mount "type=bind,source=${headers_dir},target=/probe,readonly" \
      --entrypoint /bin/sh "${DEBEZIUM_CONNECT_IMAGE}" -ec '
        cd /tmp
        unzip -q -j -o /probe-jar/provider.jar "BOOT-INF/lib/spring-kafka-*" -d lib
        java -cp "/tmp/lib/*" /probe/KafkaHeaderNames.java $(cut -d= -f1 /probe/expected.txt)
      ' >"${headers_dir}/actual.txt" 2>"${headers_dir}/probe.err"; then
      cat "${headers_dir}/probe.err" >&2
      headers_status=1
    elif ! diff -u "${headers_dir}/expected.txt" "${headers_dir}/actual.txt" >&2; then
      headers_status=1
    else
      echo "DLT audit header constants match the provider's spring-kafka jar."
    fi
  fi
  if [[ "${headers_status}" -ne 0 ]]; then
    echo "XD-06: DLT header constants probe: the gate's KafkaHeaders table does not match the provider's spring-kafka jar" >&2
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
  begin
    yield reasons
  rescue StandardError => error
    # One raising assertion must not hide the rest of the failure list.
    reasons << "the assertion raised #{error.class}: #{error.message}"
  end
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

  echo "==> Connect JMX exporter scrape"
  # D8: the pod model without a network. PostgreSQL, one KRaft broker, the
  # Connect worker and the jmx-exporter sidecar share one network namespace, as
  # the Connect containers share the pod's. The worker runs with the rendered
  # JMXHOST and JMXPORT, the sidecar with the rendered image, args and
  # config.yml. The connector uses the rendered name, topic.prefix,
  # custom.metric.tags and contract SMT (the Open Finance SMT jar is mounted as
  # the rendered plugin path, as the local stack does), so the running task
  # registers the SMT's KIP-877 quarantine counters (RD-04). The probe row has
  # no contract fields, so the contract SMT rejects it and fails the task as
  # an SMT policy violation does (HLD § 19.2); a built-in SMT after it rejects
  # every outbox record as a second stage. The namespace hostname is localhost
  # because the JMX agent resolves it when it builds its service URL. The worker also gets the rendered KAFKA_OPTS, and
  # its listening sockets are read from /proc/net/tcp{,6}: the unauthenticated
  # JMX port must listen on the loopback only (XD-19: JMX 9998 is never
  # exposed; the network namespace here has no other interface, so a wildcard
  # bind shows as 0.0.0.0 or ::).
  jmx_dir="${WORK_DIR}/connect-jmx"
  jmx_status=0
  mkdir -p "${jmx_dir}"
  ruby - "${K8S_RENDER}" "${jmx_dir}" <<'RUBY' || jmx_status=1
require "json"
require "yaml"

render_path, out_dir = ARGV
documents = YAML.load_stream(File.read(render_path)).compact
find = ->(kind, suffix) { documents.find { |doc| doc["kind"] == kind && doc.dig("metadata", "name").to_s.end_with?(suffix) } }
connect = find.call("Deployment", "-connect")
jmx = find.call("ConfigMap", "-connect-jmx")
connector_map = find.call("ConfigMap", "-connector")
job = find.call("Job", "-register-connector")
abort "D8: Connect JMX scrape: the Connect Deployment, JMX ConfigMap, connector ConfigMap or Job is not rendered" unless
  connect && jmx && connector_map && job
containers = connect.dig("spec", "template", "spec", "containers")
worker = containers.find { |entry| entry["name"] == "kafka-connect" }
exporter = containers.find { |entry| entry["name"] == "jmx-exporter" }
env = (worker["env"] || []).map { |entry| [entry["name"], entry["value"]] }.to_h
connector = JSON.parse(connector_map.dig("data", "connector.json"))
script = job.dig("spec", "template", "spec", "containers").flat_map { |entry| [entry["command"], entry["args"]] }.flatten.compact.join("\n")
name = script[%r{/connectors/([A-Za-z0-9._-]+)/config}, 1]
abort "D8: Connect JMX scrape: no connector name in the registration Job" unless name
prefix = connector.fetch("topic.prefix")
File.write(File.join(out_dir, "config.yml"), jmx.dig("data", "config.yml"))
File.write(File.join(out_dir, "exporter-image"), exporter.fetch("image"))
File.write(File.join(out_dir, "exporter-args"), exporter.fetch("args").join("\n") + "\n")
File.write(File.join(out_dir, "worker-jmx"), "#{env.fetch('JMXHOST')}\n#{env.fetch('JMXPORT')}\n")
File.write(File.join(out_dir, "worker-kafka-opts"), env.fetch("KAFKA_OPTS", "").to_s)
File.write(File.join(out_dir, "worker-plugins-dir"), env.fetch("KAFKA_CONNECT_PLUGINS_DIR").to_s)
contract_settings = connector.select { |key, _| key.start_with?("transforms.contract.") }
abort "D8: Connect JMX scrape: the rendered connector has no contract SMT settings" if contract_settings.empty?
File.write(File.join(out_dir, "allowed-contracts"), contract_settings.fetch("transforms.contract.allowed.contracts"))
File.write(File.join(out_dir, "connector-name"), name)
File.write(File.join(out_dir, "topic-prefix"), prefix)
File.write(File.join(out_dir, "connector.json"), JSON.generate({
  "connector.class" => connector.fetch("connector.class"),
  "tasks.max" => "1",
  "database.hostname" => "127.0.0.1",
  "database.port" => "5432",
  "database.user" => "postgres",
  "database.password" => "unused",
  "database.dbname" => "postgres",
  "topic.prefix" => prefix,
  "plugin.name" => "pgoutput",
  "slot.name" => connector.fetch("slot.name"),
  "publication.name" => connector.fetch("publication.name"),
  "publication.autocreate.mode" => "filtered",
  "table.include.list" => "open_finance.event_outbox",
  "custom.metric.tags" => connector.fetch("custom.metric.tags"),
  "errors.tolerance" => "none",
  "predicates" => "isOutbox",
  "predicates.isOutbox.type" => "org.apache.kafka.connect.transforms.predicates.TopicNameMatches",
  "predicates.isOutbox.pattern" => "#{Regexp.escape(prefix)}\\.open_finance\\.event_outbox",
  "transforms" => "contract,reject",
  "transforms.reject.type" => "org.apache.kafka.connect.transforms.ValueToKey",
  "transforms.reject.fields" => "open_finance_gate_missing_field",
  "transforms.reject.predicate" => "isOutbox"
}.merge(contract_settings).merge("transforms.contract.predicate" => "isOutbox")))
RUBY

  jmx_postgres="open-finance-gate-jmx-postgres-$$-${RANDOM}"
  jmx_kafka="open-finance-gate-jmx-kafka-$$-${RANDOM}"
  jmx_connect="open-finance-gate-jmx-connect-$$-${RANDOM}"
  jmx_exporter="open-finance-gate-jmx-exporter-$$-${RANDOM}"
  GATE_CONTAINERS+=("${jmx_exporter}" "${jmx_connect}" "${jmx_kafka}" "${jmx_postgres}")
  connect_rest() {
    docker exec "${jmx_connect}" curl --silent --max-time 10 "$@"
  }
  task_state_is() {
    local state
    state="$(connect_rest "http://127.0.0.1:8083/connectors/${jmx_connector}/status" 2>/dev/null |
      ruby -rjson -e 'puts((JSON.parse(STDIN.read)["tasks"] || []).map { |task| task["state"] }.join(","))' 2>/dev/null)" || true
    [[ "${state}" == "$1" ]]
  }
  wait_for() {
    local attempts="$1"
    shift
    for _ in $(seq 1 "${attempts}"); do
      "$@" && return 0
      sleep 2
    done
    return 1
  }
  scrape_until() {
    local output="$1" pattern="$2"
    connect_rest "http://127.0.0.1:${jmx_exporter_port}/metrics" >"${output}" 2>/dev/null && grep -Eq "${pattern}" "${output}"
  }
  # Every probe step that fails names its reason, so "the reasons are listed
  # above" holds. Called inside the probe subshell, it ends that subshell.
  jmx_fail() {
    echo "D8: Connect JMX scrape: $*" >&2
    exit 1
  }
  # GET /connectors answers before the worker has joined its group; until
  # then a connector PUT is refused (409 during a rebalance, 500 with
  # NotCoordinatorException). PUT .../config is idempotent, so it is retried
  # until the worker accepts it (200 or 201); the last answer is kept.
  register_connector() {
    local response
    response="$(docker exec -i "${jmx_connect}" curl --silent --show-error --max-time 10 \
      --write-out '\nHTTP %{http_code}' -X PUT -H 'Content-Type: application/json' --data-binary @- \
      "http://127.0.0.1:8083/connectors/${jmx_connector}/config" <"${jmx_dir}/connector.json" 2>&1)" || true
    printf '%s\n' "${response}" >"${jmx_dir}/register-response.txt"
    [[ "$(tail -n 1 <<<"${response}")" =~ ^HTTP\ 20[01]$ ]]
  }
  if [[ "${jmx_status}" -eq 0 ]]; then
    jmx_connector="$(cat "${jmx_dir}/connector-name")"
    jmx_prefix="$(cat "${jmx_dir}/topic-prefix")"
    jmx_exporter_image="$(cat "${jmx_dir}/exporter-image")"
    jmx_exporter_args=()
    while IFS= read -r arg; do jmx_exporter_args+=("${arg}"); done <"${jmx_dir}/exporter-args"
    jmx_exporter_port="${jmx_exporter_args[0]}"
    { read -r jmx_host; read -r jmx_port; } <"${jmx_dir}/worker-jmx"
    jmx_kafka_opts="$(cat "${jmx_dir}/worker-kafka-opts")"
    jmx_plugins_dir="$(cat "${jmx_dir}/worker-plugins-dir")"
    smt_jars=("${ROOT_DIR}"/integration-context/kafka-connect-open-finance-smt/build/libs/kafka-connect-open-finance-smt-*.jar)
    if [[ ! -f "${smt_jars[0]}" ]]; then
      echo "D8: Connect JMX scrape: the Open Finance SMT jar is missing; build it first (deployment doc § 3)" >&2
      jmx_status=1
    fi
  fi
  if [[ "${jmx_status}" -eq 0 ]]; then
    (
      docker run -d --pull never --network none --hostname localhost --name "${jmx_postgres}" \
        -e POSTGRES_HOST_AUTH_METHOD=trust "${POSTGRES_IMAGE}" postgres -c wal_level=logical >/dev/null ||
        jmx_fail "the PostgreSQL container did not start (${POSTGRES_IMAGE})"
      wait_for 30 docker exec "${jmx_postgres}" psql -U postgres -h 127.0.0.1 -qAt -c 'SELECT 1' >/dev/null 2>&1 ||
        jmx_fail "PostgreSQL did not accept connections within 60 s"
      docker exec "${jmx_postgres}" psql -U postgres -h 127.0.0.1 -qAt -v ON_ERROR_STOP=1 \
        -c 'CREATE SCHEMA open_finance' \
        -c 'CREATE TABLE open_finance.event_outbox (id uuid PRIMARY KEY, payload text NOT NULL)' >/dev/null ||
        jmx_fail "the open_finance.event_outbox table could not be created"
      docker run -d --pull never --network "container:${jmx_postgres}" --name "${jmx_kafka}" \
        -e KAFKA_HEAP_OPTS='-Xmx512m -Xms256m' "${KAFKA_IMAGE}" >/dev/null ||
        jmx_fail "the Kafka container did not start (${KAFKA_IMAGE})"
      wait_for 45 docker exec "${jmx_kafka}" /opt/kafka/bin/kafka-broker-api-versions.sh \
        --bootstrap-server 127.0.0.1:9092 >/dev/null 2>&1 || jmx_fail "the Kafka broker did not answer within 90 s"
      docker run -d --pull never --network "container:${jmx_postgres}" --name "${jmx_connect}" \
        -e BOOTSTRAP_SERVERS=127.0.0.1:9092 -e GROUP_ID=open-finance-gate -e HOST_NAME=127.0.0.1 \
        -e ADVERTISED_HOST_NAME=127.0.0.1 -e CONFIG_STORAGE_TOPIC=open-finance-gate-configs \
        -e OFFSET_STORAGE_TOPIC=open-finance-gate-offsets -e STATUS_STORAGE_TOPIC=open-finance-gate-status \
        -e CONFIG_STORAGE_REPLICATION_FACTOR=1 -e OFFSET_STORAGE_REPLICATION_FACTOR=1 \
        -e STATUS_STORAGE_REPLICATION_FACTOR=1 -e HEAP_OPTS='-Xmx768m -Xms256m' \
        -e JMXHOST="${jmx_host}" -e JMXPORT="${jmx_port}" -e KAFKA_OPTS="${jmx_kafka_opts}" \
        -e KAFKA_CONNECT_PLUGINS_DIR="${jmx_plugins_dir}" \
        --mount "type=bind,source=${ROOT_DIR}/integration-context/kafka-connect-open-finance-smt/build/libs,target=/kafka/connect/openfinance,readonly" \
        "${DEBEZIUM_CONNECT_IMAGE}" >/dev/null || jmx_fail "the Connect worker container did not start (${DEBEZIUM_CONNECT_IMAGE})"
      docker run -d --pull never --network "container:${jmx_postgres}" --name "${jmx_exporter}" \
        --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges \
        --mount "type=bind,source=${jmx_dir}/config.yml,target=/etc/jmx/config.yml,readonly" \
        "${jmx_exporter_image}" "${jmx_exporter_args[@]}" >/dev/null ||
        jmx_fail "the JMX exporter container did not start (${jmx_exporter_image})"
      # Plugin scanning of every Debezium connector under the rendered plugin
      # path takes minutes on a loaded host: allow up to 5 minutes.
      wait_for 150 connect_rest --fail http://127.0.0.1:8083/connectors >/dev/null ||
        jmx_fail "Connect REST did not answer GET /connectors within 300 s"
      wait_for 30 register_connector ||
        jmx_fail "the worker did not accept the ${jmx_connector} registration within 60 s; last answer: $(tr '\n' ' ' <"${jmx_dir}/register-response.txt" | cut -c1-400)"
      wait_for 30 task_state_is RUNNING ||
        jmx_fail "the ${jmx_connector} task did not reach RUNNING within 60 s; status: $(connect_rest "http://127.0.0.1:8083/connectors/${jmx_connector}/status" 2>&1 | cut -c1-400)"
      wait_for 15 scrape_until "${jmx_dir}/running.txt" '^debezium_milliseconds_behind_source\{' ||
        jmx_fail "the running scrape has no debezium_milliseconds_behind_source series within 30 s"
      wait_for 15 scrape_until "${jmx_dir}/running.txt" '^kafka_connect_open_finance_quarantined_records_total\{' ||
        jmx_fail "the running scrape has no kafka_connect_open_finance_quarantined_records_total series within 30 s"
      docker exec "${jmx_connect}" cat /proc/net/tcp /proc/net/tcp6 >"${jmx_dir}/listeners.txt" ||
        jmx_fail "the Connect worker's /proc/net/tcp and /proc/net/tcp6 could not be read"
      docker exec "${jmx_postgres}" psql -U postgres -h 127.0.0.1 -qAt -v ON_ERROR_STOP=1 \
        -c "INSERT INTO open_finance.event_outbox VALUES (gen_random_uuid(), 'rejected by the gate SMT')" >/dev/null ||
        jmx_fail "the rejected outbox row could not be inserted"
      wait_for 30 task_state_is FAILED ||
        jmx_fail "the ${jmx_connector} task did not reach FAILED within 60 s after the rejected row; status: $(connect_rest "http://127.0.0.1:8083/connectors/${jmx_connector}/status" 2>&1 | cut -c1-400)"
      wait_for 15 scrape_until "${jmx_dir}/failed.txt" '^kafka_connect_task_status\{.*status="failed"' ||
        jmx_fail "the failed scrape has no kafka_connect_task_status{status=\"failed\"} series within 30 s"
    ) || jmx_status=1
  fi
  if [[ "${jmx_status}" -eq 0 ]]; then
    ruby - "${ROOT_DIR}" "${jmx_dir}/running.txt" "${jmx_dir}/failed.txt" "${jmx_connector}" "${jmx_prefix}" \
      "${jmx_dir}/listeners.txt" "${jmx_port}" "${jmx_dir}/allowed-contracts" <<'RUBY' || jmx_status=1
root, running_path, failed_path, connector, prefix, listeners_path, jmx_port, contracts_path = ARGV

def series(path)
  File.readlines(path).map(&:strip).reject { |line| line.empty? || line.start_with?("#") }.map do |line|
    match = /\A([a-zA-Z_:][a-zA-Z0-9_:]*)(?:\{(.*)\})? (\S+)\z/.match(line)
    next unless match
    labels = match[2].to_s.scan(/([a-zA-Z_][a-zA-Z0-9_]*)="((?:[^"\\]|\\.)*)"/).to_h
    [match[1], labels, match[3]]
  end.compact
end

RUNNING = series(running_path).freeze
FAILED = series(failed_path).freeze
failures = []
expect = lambda do |state, samples, name, labels, value = nil|
  found = samples.any? { |sample| sample[0] == name && labels.all? { |key, v| sample[1][key] == v } && (value.nil? || sample[2] == value) }
  failures << "#{state}: no #{name}#{labels.inspect}#{value ? " #{value}" : ''} series" unless found
end
%w[debezium_milliseconds_behind_source debezium_erroneous_events_total debezium_queue_remaining_capacity].each do |name|
  expect.call("running", RUNNING, name, { "server" => prefix })
end
expect.call("running", RUNNING, "kafka_connect_connector_status", { "connector" => connector, "status" => "running" }, "1.0")
expect.call("running", RUNNING, "kafka_connect_task_status", { "connector" => connector, "task" => "0", "status" => "running" }, "1.0")
expect.call("failed", FAILED, "kafka_connect_task_status", { "connector" => connector, "task" => "0", "status" => "failed" }, "1.0")
expect.call("failed", FAILED, "kafka_connect_worker_connector_failed_task_count", { "connector" => connector }, "1.0")
# RD-04 (XD-07): the running contract SMT exports one quarantine counter per
# allow-listed contract plus "unapproved", at 0, under the canonical rule.
(File.read(contracts_path).split(",").map(&:strip).reject(&:empty?) + ["unapproved"]).each do |contract|
  expect.call("running", RUNNING, "kafka_connect_open_finance_quarantined_records_total",
              { "connector" => connector, "task" => "0", "transformation" => "contract", "contract" => contract }, "0.0")
end
# Two attributes exported as one series carry the exporter's _objectname label.
(RUNNING + FAILED).select { |sample| sample[1].key?("_objectname") }.map(&:first).uniq.each do |name|
  failures << "#{name} is exported by more than one MBean attribute"
end
scraped = (RUNNING + FAILED).map(&:first).uniq
sources = Dir.glob(File.join(root, "monitoring/prometheus/rules/*.yml")).sort +
          Dir.glob(File.join(root, "monitoring/grafana/dashboards/*.json")).sort
sources.each do |source|
  File.read(source).scan(/\b(?:debezium|kafka_connect)_[a-z0-9_]+/).uniq.each do |name|
    failures << "#{source.sub("#{root}/", '')} uses #{name}, which the live scrape does not expose" unless scraped.include?(name)
  end
end
# XD-19: every socket listening on the JMX port is bound to a loopback address.
# /proc/net/tcp{,6} hold the local address as little-endian 32-bit hex words;
# state 0A is LISTEN.
def socket_bytes(hex)
  hex.scan(/.{8}/).flat_map { |word| word.scan(/../).map { |byte| byte.to_i(16) }.reverse }
end

def loopback?(bytes)
  return bytes.first == 127 if bytes.size == 4
  bytes == Array.new(15, 0) + [1] || (bytes[0, 10] == Array.new(10, 0) && bytes[10, 2] == [255, 255] && bytes[12] == 127)
end

jmx_listeners = File.readlines(listeners_path).map(&:split).select { |fields| fields[3] == "0A" }.map do |fields|
  address, port = fields[1].split(":")
  [socket_bytes(address), port.to_i(16)]
end.select { |_, port| port == Integer(jmx_port) }
failures << "no socket listens on the JMX port #{jmx_port}" if jmx_listeners.empty?
jmx_listeners.reject { |bytes, _| loopback?(bytes) }.each do |bytes, port|
  shown = bytes.size == 4 ? bytes.join(".") : bytes.each_slice(2).map { |pair| format("%02x%02x", *pair) }.join(":")
  failures << "XD-19: the unauthenticated JMX port #{port} listens on #{shown}, not only on the pod loopback"
end

if FAILED.any? { |sample| sample[0] == "debezium_milliseconds_behind_source" }
  puts "note: the failed task still exports debezium_milliseconds_behind_source"
else
  puts "note: the failed task no longer exports debezium_milliseconds_behind_source; the state alerts cover it"
end

if failures.empty?
  puts "Connect JMX exporter scrape assertions passed."
else
  failures.each { |failure| warn "D8: Connect JMX scrape: #{failure}" }
  exit 1
end
RUBY
  fi
  if [[ "${jmx_status}" -ne 0 ]]; then
    echo "D8: Connect JMX scrape: the live Connect JMX probe failed; the reasons are listed above" >&2
    for container in "${jmx_connect}" "${jmx_exporter}"; do
      docker logs "${container}" 2>&1 | tail -n 15 >&2 || true
    done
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
