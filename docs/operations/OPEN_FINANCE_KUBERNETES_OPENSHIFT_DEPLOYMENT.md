# Open Finance Kubernetes and OpenShift Deployment

## 1. Deployment Model

The Helm chart deploys the Payment Initiation provider, a distributed Kafka Connect worker set containing the Open Finance SMT plugin, connector registration, probes, autoscaling, disruption budgets, network policies, and optional monitoring/edge resources.

PostgreSQL, Kafka, Redis, the identity provider, secret manager, and observability backends are prerequisites. In production they must be managed services or operator-owned resources with independent backup, upgrade, and disaster-recovery controls.

Chart: `open-finance-context/open-finance-infrastructure/helm/open-finance-provider`

## 2. Prerequisites

- Kubernetes 1.28+ or a supported OpenShift 4 release.
- Helm 3.
- A registry reachable by the cluster.
- PostgreSQL with TLS, `wal_level=logical`, replication slots, WAL senders, PITR, and the Open Finance Flyway migrations.
- PostgreSQL `max_slot_wal_keep_size` set to a bounded, approved value. Size it to at least the approved maximum connector-outage objective times the peak WAL rate, and below the WAL volume that would halt the primary (HLD § 3.1 and ADR-002). Exceeding it invalidates the slot (`wal_status=lost`), which requires the approved resnapshot and reconciliation procedure. The WAL retention alerts (512 MiB warning, 1 GiB critical) must stay well below it.
- Production monitoring that deploys `monitoring/postgres-exporter/queries.yml` with its PostgreSQL exporter and the WAL retention rules from `monitoring/prometheus/rules/open-finance-alerts.yml` for both slots, `open_finance_outbox_v1` and `open_finance_consent_outbox_v1`. The chart ships no PrometheusRule. The exporter role needs `pg_monitor` visibility of `pg_replication_slots`. `PostgreSQLLogicalSlotMissing` pages for the consent slot only while the consent connector `openfinance-consent-outbox-postgres` is registered (a Connect status series in the last hour), so the rules can be deployed before the § 13.1 consent rollout without a permanent page. A critical alert may inhibit only warnings of the same service and slot: the reference `monitoring/alertmanager/alertmanager.yml` uses `equal: [service, slot_name]`, and production routing must keep that scope.
- Production monitoring that scrapes Kafka consumer-group lag and topic offsets with kafka-exporter (`kafka_consumergroup_*` and `kafka_topic_partition_current_offset`, as `monitoring/prometheus/prometheus.yml` does locally) for the payment-execution groups and topics. The DLT arrival page and the DLT audit consumer alerts read them (observability runbook, DLT Triage and DLT Audit Consumer).
- Kafka with TLS/SASL, three or more brokers across failure domains, replication factor 3, and `min.insync.replicas=2`.
- Redis with TLS/authentication when enabled. Loss of Redis must not affect transaction correctness.
- OAuth/OIDC issuer, OTLP collector, and Prometheus Operator when ServiceMonitor is enabled.
- External Secrets, Sealed Secrets, Vault integration, or an equivalent audited secret-delivery mechanism.

## 3. Build Artifacts

```bash
./gradlew \
  :open-finance-context:open-finance-infrastructure:bootJar \
  :integration-context:kafka-connect-open-finance-smt:jar \
  --no-daemon --no-configuration-cache

docker build \
  -t registry.example.com/open-finance/open-finance-provider:1.0.0 \
  open-finance-context/open-finance-infrastructure

docker build \
  -t registry.example.com/open-finance/kafka-connect-open-finance:3.6.0-1.0.0 \
  integration-context/kafka-connect-open-finance-smt
```

CI must scan both images, generate an SBOM, sign the immutable digest, and deploy by digest in controlled environments.

Digest policy (HLD § 18.4). Controlled-environment values set `global.imagePolicy.requireDigest: true` together with `image.digest` and `kafkaConnect.image.digest` (`sha256:<64 hex>`, the signed digests). The chart then renders every container image as an `@sha256:` reference and fails closed on a missing or malformed digest: `helm template` and `helm upgrade --install` stop before anything is applied. The default `false` keeps tag-based local renders, and the values schema rejects a malformed digest in every environment.

- The connector registration hook and the Helm test run in the Connect image. If `kafkaConnect.connector.registrationImage` or `tests.image` is set instead, it must end in `@sha256:<64 hex>`. No separate curl image is used.
- The jmx-exporter sidecar (`kafkaConnect.jmxExporter.image`, jmx_prometheus_standalone 1.6.0) is a third-party image. Mirror it to the approved registry, scan and sign it like the first-party images, and set the mirrored `@sha256:` reference.
The provider runtime uses the Java 25 LTS JRE and executes the existing Java 21+ virtual-thread consumer model.

## 4. Required Secrets

The chart references, but does not create, these resources:

`open-finance-provider-secrets`:

- `database-username`
- `database-password`
- `redis-password` when Redis authentication is enabled
- `pii-hash-salt`
- `kafka-sasl-jaas-config`
- `kafka-truststore-password`

`open-finance-postgresql-ca`:

- `ca.crt`

`open-finance-kafka-client-tls`:

- `truststore.p12`

Do not place secret values in Helm values, Git, command history, logs, or CI output.

## 5. Platform Values

Create an environment-owned values file containing immutable image references, DNS endpoints, issuer URI, OTLP endpoint, secret names, approved external egress CIDRs, resource limits, and route/ingress host. Keep data-service lifecycle settings in their owning operator configuration.

Immutable image references (§ 3 digest policy), with placeholders for the signed digests:

```yaml
global:
  imagePolicy:
    requireDigest: true
image:
  repository: registry.example.com/open-finance/open-finance-provider
  digest: sha256:<64 hex>         # signed provider image digest
kafkaConnect:
  image:
    repository: registry.example.com/open-finance/kafka-connect-open-finance
    digest: sha256:<64 hex>       # signed Connect image digest
  jmxExporter:
    image: registry.example.com/mirror/jmx-exporter@sha256:<64 hex>
```

Production PostgreSQL must use `sslmode=verify-full`. Kafka defaults to `SASL_SSL`, `SCRAM-SHA-512`, hostname verification, and a mounted PKCS12 truststore.

Identity and external egress (DDD principles § 7 item 1 and § 8 item 8):

- `networkPolicy.identityEgress` is required. The provider fetches OIDC discovery and the JWKS for `identity.issuerUri` at runtime, so list the identity provider namespace(s) in `namespaces` or the approved identity provider CIDRs in `cidrs`, on `ports` (default TCP 443). A release with neither fails closed: `helm template` and `helm upgrade --install` stop before anything is applied (`helm lint` only logs the message). `networkPolicy.additionalEgressCidrs` does not satisfy this requirement. An identity provider in the release namespace must also be listed by namespace.
- `networkPolicy.additionalEgressCidrs` admits approved managed dependencies outside the namespace: TCP 443, 4318, 5432, 6379 and 9093 for the provider, and TCP 5432 and 9093 for Connect.
- Every CIDR must be an approved, specific range. Never use `0.0.0.0/0` or `::/0`: the values schema and the templates reject any `/0` prefix.

Example environment values, with documentation addresses (RFC 5737) standing in for the approved ranges:

```yaml
identity:
  issuerUri: https://identity.example.com/realms/open-finance
networkPolicy:
  identityEgress:
    namespaces: []          # for example [keycloak] for an in-cluster identity provider
    cidrs:
      - 192.0.2.10/32       # approved identity provider: OIDC discovery and JWKS
    ports:
      - 443
  additionalEgressCidrs:
    - 198.51.100.0/28       # approved managed PostgreSQL, Redis and Kafka endpoints
```

Required environment values (XD-08, XD-12). The chart has no default for either, and the values schema and the templates both reject a missing or invalid value, so the render fails closed:

- `tenant.id` is the deployment-configured tenant, rendered as `OPF_TENANT_ID` (pattern `^[A-Za-z0-9._:-]{1,120}$`). The provider stamps it on every outbox event and rejects a request whose `X-Tenant-ID` differs.
- `funds.reservationMode` is `unavailable` or `simulator`, rendered as `OPF_FUNDS_RESERVATION_MODE`. The simulator is sandbox-only (XD-12): the chart renders it only when `global.environment`, trimmed and lowercased, is `local`, `dev`, `test`, `ci` or `sandbox`, optionally followed by `-<suffix>` tokens, and no token is `prod`, `prd`, `production`, `live`, `dr` or `preprod`. Every other name is production-like and fails closed, including DR and regional names such as `prod-dr` or `production-uae`, `staging`, `uat` and any unknown name. Production-like environments use `unavailable` until a core-banking ACL adapter is specified: immediate payments then return HTTP 503 and nothing is persisted, while future-dated and rejected payments are unaffected.

Known gap (DDD-05; DDD principles § 2.2; implementation plan, Data parity): "unaffected" describes the funds posture only. Payment consent validation still uses seeded fixtures: the provider's only `PaymentConsentPort` is the unconditional `InMemoryPaymentConsentAdapter`, in every persistence mode. A consent issued by Consent Authorization is rejected as not found, and a request that names a seeded fixture consent is validated against fabricated data and, for a future-dated payment, persisted and published. Payment initiation is therefore not production-ready until the Consent Authorization ACL story lands: a payment consent port that reads Consent Authorization through a fail-closed ACL and replaces the seeded adapter outside memory mode. That change alters the product posture and needs the decision of the product owner, the ARB and Technology Risk (P-15, § 12.1).

```yaml
tenant:
  id: LFI-EXAMPLE           # the licensed financial institution's tenant identifier
funds:
  reservationMode: unavailable
```

Logs and telemetry residency (XD-09; UAE-C24, UAE-C36):

- Container logs go to stdout only. The chart renders `OPF_LOG_FILE=""`, so the provider writes no log file into `/tmp` or any `emptyDir`, and the platform-native collector ships container stdout. Do not add file appenders or log sidecars.
- OTLP traces (`observability.otlpEndpoint`), Loki log pushes and Prometheus remote-write must terminate at approved in-region backends. List their approved, specific CIDRs in `networkPolicy.additionalEgressCidrs` when they run outside the cluster; never `0.0.0.0/0`.

## 6. Kubernetes Deployment

```bash
helm lint open-finance-context/open-finance-infrastructure/helm/open-finance-provider --strict \
  --values environments/production/open-finance-provider-values.yaml

helm upgrade --install open-finance-provider \
  open-finance-context/open-finance-infrastructure/helm/open-finance-provider \
  --namespace open-finance \
  --create-namespace \
  --values environments/production/open-finance-provider-values.yaml \
  --atomic \
  --timeout 15m
```

With `strimziTopics.enabled=true`, this release sets the DLT retention to 14 days. Where the DLT ran at 30 days, follow the two-phase procedure of § 11.1 before the first such upgrade, starting with its phase 1 override in the environment values file.

Enable `ingress.enabled=true` only when the cluster ingress class and TLS secret are provisioned. Keep the Connect REST service internal.

Connect REST controls (DDD principles § 7 items 2 and 7; HLD § 11.3 and § 18.2):

- The Connect NetworkPolicy admits TCP 8083 only from pods that exactly match the connector-registration selector (`app.kubernetes.io/component: connector-registration`) or the Connect worker selector (worker-to-leader request forwarding). No namespace-wide peer is allowed, and no rule admits the JMX port 9998.
- The Connect worker's remote JMX (9998) is unauthenticated, so it listens on the pod loopback only: `KAFKA_OPTS` sets `-Dcom.sun.management.jmxremote.host=127.0.0.1`, because the Debezium entrypoint uses `JMXHOST` only as the RMI host name. The jmx-exporter sidecar reads it at `127.0.0.1:9998` inside the pod (XD-19). The observability gate proves the loopback-only bind on a live worker.
- The workers set `connector.client.config.override.policy=None`. Transport security and the producer settings (`acks=all`, idempotence, LZ4, 64 KiB batches, 5 ms linger) are worker defaults for the worker, producer, consumer and admin clients, and a connector that sets `producer.override.*`, `consumer.override.*` or `admin.override.*` is rejected.
- The `env` ConfigProvider uses `allowlist.pattern` (`kafkaConnect.configProviderAllowlistPattern`, verified in kafka-clients 4.3.0 shipped with Debezium 3.6.0.Final). Connectors can resolve only the `OPF_DB_*`, `OPF_CONSENT_DB_*` and `OPF_PII_HASH_SALT` variables, never the worker's `CONNECT_*` Kafka credentials. The database password and the PII hash salt stay resolvable by connectors, so the NetworkPolicy is their primary control.
- `SENSITIVE_PROPERTIES` lists every secret-backed `CONNECT_*` variable so that the Debezium entrypoint never prints them to container logs.
- Debezium logs every resolved task setting when a connector task starts. Every connector definition therefore sets `custom.sanitize.pattern` to Debezium's default terms plus `.*\.hash\.salt$`, so the PII hash salt is masked like the database password; keep it when registering an edited definition. A worker that started a task from a definition without it wrote the resolved salt to its logs: treat those log streams and archives as a personal-data security incident. Rotating the salt changes every pseudonym, so it needs a contract decision.
- Operators reach Connect REST only through `kubectl port-forward` or `kubectl exec`, which are RBAC-controlled and audited. See the observability runbook, Debezium Lag step 1.
- The NetworkPolicies are mandatory outside sandbox-class environments (K8S-03). `networkPolicy.enabled=false` fails the render when `global.environment` is production-like (every name except `local`, `dev`, `test`, `ci` or `sandbox`, optionally with a `-<suffix>`; § 5), unless `networkPolicy.disabledException` records an ADR-015 exception that both the ARB (ADR-015 § Compliance) and Technology Risk (HLD § 3.1) have approved, with `id`, `owner`, `compensatingControl` and `expires` (`YYYY-MM-DD`, the expiry date fixed in that approval record). An expired exception fails the render again. The chart checks only that the four fields are present and that `expires` has not passed, so it cannot check the approval, and its failure message names only the ARB. Copy the record into the values only from an exception that the ARB and Technology Risk have both approved, with that exception's id. An operator, a release manager or a change record cannot approve one, and none exists. Never disable the policies to debug DNS or egress; fix the rule instead.

Connect REST has no TLS or authentication yet. This is a pending ADR-015 Compliance exception (XD-24(b), P-02). It is not an accepted exception, and no operator or change record can accept it:

| Item | Record |
|---|---|
| Deviation | Connect REST (8083) serves plain HTTP without authentication, contrary to HLD § 18.1 (TLS with hostname validation for Connect traffic). |
| Owner | Platform deployment workstream (Helm chart and Connect runtime). |
| Approvers | The ARB (ADR-015 § Compliance) and Technology Risk (HLD § 3.1: Technology Risk approves residual risk and production exceptions). |
| Compensating controls | Exact-label pod-selector NetworkPolicy on 8083, override policy `None`, the config-provider allowlist, and RBAC-audited operator access. |
| Residual risk | A caller that reaches 8083 could register a connector that resolves the database password or the PII hash salt. |
| Expiry | Not set. The ARB and Technology Risk fix the expiry date in the approval record at approval, at most two sprints after it. Closing it needs a platform certificate-source decision for Connect REST TLS and client authentication. |
| Status | Pending — request not yet submitted. No request has been sent to the ARB or Technology Risk. The exception is not accepted until the ARB and Technology Risk approve it. Until then, the change record lists it as a pending exception, and production approval waits (§ 12.1, P-02). |

## 7. OpenShift Deployment

```bash
oc new-project open-finance

helm lint open-finance-context/open-finance-infrastructure/helm/open-finance-provider --strict \
  --values open-finance-context/open-finance-infrastructure/helm/open-finance-provider/values-openshift.yaml \
  --values environments/production/open-finance-provider-values.yaml

helm upgrade --install open-finance-provider \
  open-finance-context/open-finance-infrastructure/helm/open-finance-provider \
  --namespace open-finance \
  --values open-finance-context/open-finance-infrastructure/helm/open-finance-provider/values-openshift.yaml \
  --values environments/production/open-finance-provider-values.yaml \
  --atomic \
  --timeout 15m
```

The DLT retention rule of § 6 applies here as well: where the DLT ran at 30 days, follow § 11.1 before the first upgrade with `strimziTopics.enabled=true`.

The workloads are compatible with `restricted-v2`: no fixed UID/GID, no privilege escalation, all capabilities dropped, runtime-default seccomp, read-only root filesystems, and writable `emptyDir` mounts only where needed. No privileged SCC is required.

The OpenShift overlay enables a TLS Route and ServiceMonitors. Confirm the monitoring label and Route certificate model match the target cluster. The provider ServiceMonitor relabels `job` to `open-finance-provider`, the job the provider alert rules and dashboards select (the local Prometheus scrape uses the same name); without it the Operator would name the job after the Service and the provider-down, API error-budget and Hikari alerts would never evaluate.

## 8. Database and Connector Sequence

1. Apply backward-compatible Flyway migrations. Flyway locking serializes concurrent startup migration attempts.
2. Confirm the `open_finance.event_outbox` table and publication user grants.
3. Confirm Kafka domain, retry, DLT, and Connect internal topics. Enable `strimziTopics.enabled` only when the Strimzi Topic Operator owns them, and never disable it again afterwards (the Topic Operator deletes the topics of removed KafkaTopic resources). Where the DLT ran at 30 days, lower it only through § 11.1.
4. Roll out Kafka Connect and verify both workers join the distributed group.
5. The Helm hook waits for Connect and idempotently updates the Debezium connector configuration.
6. Roll out provider pods and wait for database-backed readiness.
7. Run the Helm health test and an atomic outbox smoke transaction.

Never drop the Debezium replication slot during a normal rollout. A slot recreation requires reconciliation and approved replay handling.

The local stacks follow step 1 the same way. A one-shot `flyway/flyway:11.14.1` service (`opf-flyway`, `open-finance-flyway`) runs the provider's Flyway version against the mounted `db/migration/openfinance` directory, so new migrations are picked up automatically. PostgreSQL initdb no longer loads Open Finance migrations.

- `docker-compose.open-finance-eventing.yml` is the HLD § 27 reference stack. It has a dedicated `openfinance` database, so `opf-flyway` keeps Flyway's defaults and Kafka Connect starts only after it completes successfully.
- `docker-compose.yml` shares `banking_system` with the monolith, whose initdb always leaves the `public` schema non-empty. Its `open-finance-flyway` service is therefore scoped to the Open Finance schema (ADR-015: each bounded context owns its migrations and schema): `FLYWAY_SCHEMAS` and `FLYWAY_DEFAULT_SCHEMA` are `open_finance`, Flyway creates that schema, and the history table is `open_finance.flyway_schema_history`. The local provider (`banking-app`) sets the same scope through `SPRING_FLYWAY_SCHEMAS` and `SPRING_FLYWAY_DEFAULT_SCHEMA`, so its Flyway reports the schema as up to date. Kafka Connect and the local provider start only after the service completes successfully.
- Never set `baselineOnMigrate` or a custom history table in either stack: on a non-empty schema a baseline records version 1 without running it, so the outbox table is never created.

The provider's own default, and the dedicated Open Finance database of every other environment, keep the history in the default schema. Whether the provider scopes Flyway to `open_finance` everywhere, with a one-time history relocation for existing databases, is an open decision of the provider workstream. Build the SMT jar and the provider bootJar before `docker compose up` (§ 3; HLD § 27): the Connect plugin mount is a build output.

Local volumes created by the former initdb mounts hold the Open Finance tables but no Flyway history, so the migration service stops: `relation "event_outbox" already exists` in the eventing stack, and `Found non-empty schema(s) "open_finance" but no schema history table` in `docker-compose.yml`. Reset them once, and remove the empty directory that Docker created where the missing V3 migration file used to be mounted:

```bash
docker compose -f docker-compose.open-finance-eventing.yml down -v
docker compose -f docker-compose.yml down -v
stray=open-finance-context/open-finance-infrastructure/src/main/resources/db/migration/openfinance/V3__create_event_dlt_audit.sql
if [ -d "$stray" ]; then rmdir "$stray"; fi
```

`down -v` deletes the local stack's volumes only; never run it against a shared environment. `rmdir` removes only an empty directory.

### 8.1 Kafka ACL Prerequisites

Topic and group ACLs deny by default, and Connect and each consumer use their own principal (HLD § 18.2). Before step 4, the platform grants at least these, in addition to the ACLs of the provider, consumer and Connect internal topics. `admin.properties` is the client configuration of the approved ACL administrator.

1. The Connect principal writes the payment connector's Debezium heartbeat topic `open-finance-connect-heartbeat.opf` (XD-04). No business consumer is granted READ on a heartbeat topic.

   ```bash
   kafka-acls.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --add \
     --allow-principal "User:<connect-principal>" --operation Write --operation Describe \
     --topic open-finance-connect-heartbeat.opf
   ```

2. The payment-execution DLT audit listener (XD-13) reads the DLT with its own consumer group, `kafka.paymentExecution.dltAuditGroupId` (default `open-finance-payment-execution-v1-dlt-audit`). In this release it authenticates with the provider's Kafka credential: the `kafka-sasl-jaas-config` key of `open-finance-provider-secrets`, rendered once as `OPF_KAFKA_SASL_JAAS_CONFIG` and shared with the payment-execution command consumer and retry producer. Grant READ on the DLT topic and on the audit group to that provider principal. A grant to any other principal is never used: the listener then fails topic and group authorization, writes no `event_dlt_audit` rows, and the § 11.1 precondition can never hold.

   ```bash
   kafka-acls.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --add \
     --allow-principal "User:<provider-principal>" --operation Read \
     --topic openfinance.command.payment-execution.v1.dlt
   kafka-acls.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --add \
     --allow-principal "User:<provider-principal>" --operation Read \
     --group open-finance-payment-execution-v1-dlt-audit
   ```

   Known gap (HLD § 14.2, XD-13): DLT access is separated from normal consumption by consumer group and ACL, not yet by principal. This is a pending ADR-015 Compliance exception (P-07). It is not an accepted exception, and no operator or change record can accept it:

   | Item | Record |
   |---|---|
   | Deviation | The DLT audit listener reads the DLT with the provider's Kafka principal, which also consumes the payment-execution commands and writes the retry tiers and the DLT (step 3). HLD § 14.2 requires DLT access to be separated from normal consumer permissions. |
   | Owner | Provider workstream (a credential used only by the DLT audit consumer), with the platform deployment workstream (its Secret and ACLs). |
   | Approvers | The ARB (ADR-015 § Compliance) and Technology Risk (HLD § 3.1), with the HLD owner for the HLD § 14.2 deviation. |
   | Compensating controls | The audit listener's own consumer group, `open-finance-payment-execution-v1-dlt-audit`, and its READ grant on the DLT. The listener reads raw bytes and keeps and logs only identifiers, transport coordinates, the exception class and `traceparent`, never the payload. People read DLT records only through the restricted operations principal (`dlt-audit.properties`, DESCRIBE and READ on the DLT only; § 11.1), never with the provider credential, and HLD § 14.2 requires every view to be recorded in the regulatory audit trail. `PaymentExecutionDltAuditConsumerMissing` and `PaymentExecutionDltAuditConsumerLagging` page when the audit consumer stops. |
   | Residual risk | Anyone holding the provider credential can read every dead-lettered payment command. DLT reads cannot be granted, revoked or audited apart from normal command consumption. |
   | Expiry | Not set. The ARB and Technology Risk fix the expiry date in the approval record at approval, at most two sprints after it. Closing it needs a dedicated SASL credential for the DLT audit consumer, with READ on the DLT and on the audit group only. |
   | Status | Pending — request not yet submitted. It needs ARB approval (ADR-015 § Compliance) and Technology Risk approval (HLD § 3.1), and no request has been sent to either. The exception is not accepted until the ARB and Technology Risk approve it. Until then, the change record lists it as a pending exception, and the rollout needs that approval or the dedicated credential before production (§ 12.1). |

3. The payment-execution command consumer reads the command topic and the two consumed retry tiers, `.retry.1m` and `.retry.15m`, and its retry and dead-letter publishing writes both tiers and the DLT (HLD § 12.2 and § 14.1; XD-06). It uses the same provider credential as step 2. The provider consumes each retry tier under an explicit consumer group built from `kafka.paymentExecution.groupId` (default `open-finance-payment-execution-v1`): `<groupId>.retry-60000` reads `.retry.1m` and `<groupId>.retry-900000` reads `.retry.15m`. The framework DLT endpoint is registered as `<groupId>.dlt` but never started. These are the ids release ffe83796 derived. The provider keeps them (`PaymentExecutionKafkaConfiguration.groupId`, KE-04) so committed offsets carry over on upgrade and rollback. The group names appear in no values file. Grant READ on groups by PREFIXED pattern on that group id, so every retry-tier group is covered. A literal grant on the main group alone denies the retry containers: they stop while readiness stays green, and commands in the retry topics expire unconsumed at their 1- and 2-day retention, with no DLT record and no audit row. `.retry.2h` is provisioned but not consumed, so it gets no grant.

   ```bash
   kafka-acls.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --add \
     --allow-principal "User:<provider-principal>" --operation Read \
     --resource-pattern-type prefixed --group open-finance-payment-execution-v1
   kafka-acls.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --add \
     --allow-principal "User:<provider-principal>" --operation Read \
     --topic openfinance.command.payment-execution.v1 \
     --topic openfinance.command.payment-execution.v1.retry.1m \
     --topic openfinance.command.payment-execution.v1.retry.15m
   kafka-acls.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --add \
     --allow-principal "User:<provider-principal>" --operation Write \
     --topic openfinance.command.payment-execution.v1.retry.1m \
     --topic openfinance.command.payment-execution.v1.retry.15m \
     --topic openfinance.command.payment-execution.v1.dlt
   ```

   The PREFIXED group grant also covers the DLT audit group of step 2, which uses the same principal. `KafkaConsumerLagHigh` and `PaymentExecutionRetryTierStalled` watch the retry-tier groups (observability runbook, Consumer Lag).

4. Confirm the grants with `kafka-acls.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --list --topic <topic>` and `--list --group <group> --resource-pattern-type prefixed`, and attach the output to the rollout evidence.
5. Consumer-group continuity (KE-04; HLD § 14.2 and § 24). Upgrading from, or rolling back to, ffe83796 needs no consumer-group action: the command group and both retry-tier groups keep their ids and committed offsets. Do not rename, delete or reset `<groupId>`, `<groupId>.retry-60000` or `<groupId>.retry-900000`, and do not change `kafka.paymentExecution.groupId`, except through the procedure below. The command consumer runs with `auto.offset.reset=earliest`, so a group without committed offsets re-reads everything its topic retains: 7 days on the command topic, 1 day on `.retry.1m` and 2 days on `.retry.15m` (HLD § 12.2). A command whose retries were exhausted was dead-lettered without an inbox claim, because a failed attempt rolls the claim back, and its payment is still executable. Re-reading it executes the payment while it awaits DLT triage. Skipping this procedure therefore re-executes dead-lettered commands without the § 14.2 governed replay (support authorization and four-eyes approval) and outside the observability runbook's DLT Triage steps 4-6.

   a. Stop the payment-execution consumers (scale the provider to 0 replicas or set `kafka.paymentExecution.enabled=false`), and confirm that each old group has no active members.
   b. Export each old group's committed offsets and attach the output to the change record. Write CURRENT-OFFSET per partition to `<old-group>.csv` as `topic,partition,offset` lines.
   c. Set the new group to those offsets. Only when step a showed LAG 0 on every partition of the old group (fully drained) may you instead run `--reset-offsets --topic <topic> --to-latest --execute` for each topic the new group reads.
   d. Verify that every partition of every topic the new group reads shows a CURRENT-OFFSET (no `-`), attach the output, and only then start the new version.

   ```bash
   # a. no active members
   kafka-consumer-groups.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties \
     --describe --group <old-group> --members
   # b. export the committed offsets
   kafka-consumer-groups.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties \
     --describe --group <old-group> --offsets
   # c. move them to the new group
   kafka-consumer-groups.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties \
     --group <new-group> --reset-offsets --from-file <old-group>.csv --execute
   # d. verify
   kafka-consumer-groups.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties \
     --describe --group <new-group> --offsets
   ```

   A fresh environment, with no committed offsets and no retained commands, needs no action.

## 9. Verification

```bash
kubectl rollout status deployment/open-finance-provider-open-finance-provider -n open-finance
kubectl rollout status deployment/open-finance-provider-open-finance-provider-connect -n open-finance
helm test open-finance-provider -n open-finance
kubectl get hpa,pdb,networkpolicy,servicemonitor -n open-finance
```

Verify:

- Provider readiness is healthy with Redis and Kafka independently unavailable.
- A committed payment and its outbox row share the same transaction.
- Debezium lag returns to zero after a controlled Kafka outage.
- Kafka wire payload contains only the approved external schema and masked/hashed fields.
- Duplicate delivery creates one inbox claim and one business effect.
- Retry topics and DLT routing preserve event, correlation, and trace headers.
- Traces, metrics, and logs contain no prohibited high-cardinality or PII fields.

## 10. Scaling and Availability

- Provider HPA scales between 3 and 12 pods by CPU and memory.
- Useful Kafka listener concurrency cannot exceed the command topic partition count.
- Connect runs two workers, but the PostgreSQL source connector has one active task by design. The second worker provides failover.
- PodDisruptionBudgets and topology constraints preserve availability during drains and upgrades.
- Database connection pool size multiplied by maximum pods must remain below the PostgreSQL connection budget.

## 11. Rollback and Recovery

Application rollback is safe only while database and event contracts remain backward compatible. Use Helm rollback, then verify readiness, connector status, consumer lag, and reconciliation counts.

Do not roll back a destructive migration. Restore or forward-fix under the database recovery procedure. Do not delete DLT records, inbox claims, outbox records, topics, or replication slots to make dashboards green.

During Kafka or Connect outage, keep the provider API available, monitor retained WAL bytes (`pg_replication_slots_retained_wal_bytes` and `pg_replication_slots_safe_wal_size` for both slots), restore the event pipeline, and reconcile outbox event IDs against Kafka and inbox evidence before incident closure.

### 11.1 DLT Retention Change to 14 Days

HLD § 12.2 sets 14 days for `openfinance.command.payment-execution.v1.dlt`, and the chart applies it by default (`strimziTopics.topics.paymentExecutionDlt.retentionMs: 1209600000`). In an environment where the DLT ran at 30 days (`2592000000`), shortening retention deletes every record older than 14 days at once. The release that first applies 14 days also first ships `event_dlt_audit` and the DLT audit listener (XD-13), so before that upgrade no legacy DLT record has an audit row. Lower the retention in two phases, and only after each older record has its audit evidence (HLD § 14.2 and § 22.3; XD-06). A new environment, or one whose DLT never ran at 30 days, takes the 14-day default directly.

`dlt-audit.properties` is the client configuration of the restricted operations principal that the approved change record names for this procedure, with DESCRIBE and READ on the DLT topic only; never use the provider's service credential (§ 8.1) for it.

Phase 1, hold 30 days while the audit listener backfills:

1. Upgrade the release with the DLT held at 30 days, in the environment values file (or with `--set strimziTopics.topics.paymentExecutionDlt.retentionMs=2592000000`). The topics are keyed by role, so this one override keeps every other KafkaTopic. An environment that manages the topic with platform tooling keeps `retention.ms=2592000000` there instead. Never set `strimziTopics.enabled=false` to hold the retention: deleting a KafkaTopic resource makes the Topic Operator delete the topic, including the DLT and the Connect internal topics.

   ```yaml
   strimziTopics:
     topics:
       paymentExecutionDlt:
         retentionMs: 2592000000
   ```

2. Wait until the DLT audit listener has read the whole DLT: the group `open-finance-payment-execution-v1-dlt-audit` has lag 0 and neither `PaymentExecutionDltAuditConsumerMissing` nor `PaymentExecutionDltAuditConsumerLagging` fires (observability runbook, DLT Audit Consumer).

   ```bash
   kafka-consumer-groups.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties \
     --describe --group open-finance-payment-execution-v1-dlt-audit
   ```

Phase 2, prove the precondition, then lower:

3. Fix the cut-off, in epoch milliseconds: `T=$(( ($(date +%s) - 14 * 24 * 3600) * 1000 ))`.
4. Find the records the change would delete, per partition, without reading record values. Offsets from the earliest offset up to, but excluding, the first offset at or after `T` are older than 14 days:

   ```bash
   kafka-get-offsets.sh --bootstrap-server "$BOOTSTRAP" --command-config dlt-audit.properties \
     --topic openfinance.command.payment-execution.v1.dlt --time -2
   kafka-get-offsets.sh --bootstrap-server "$BOOTSTRAP" --command-config dlt-audit.properties \
     --topic openfinance.command.payment-execution.v1.dlt --time "$T"
   ```

   A partition missing from the second output has no record at or after `T`, so all of its records are older; take its latest offset with `--time -1` instead.

5. For each of those records, read only its original-record headers in the restricted operations tool, never the value, in the order the DLT audit listener reads them. The payment-execution retry-topic recoverer writes `kafka_original-topic` (UTF-8), `kafka_original-partition` (4-byte big-endian int) and `kafka_original-offset` (8-byte big-endian long), and the legacy 30-day records carry the same names. Only a record without them, written by a plain dead-letter recoverer, falls back to `kafka_dlt-original-topic`, `kafka_dlt-original-partition` and `kafka_dlt-original-offset`, with the same encodings. Confirm its audit row:

   ```sql
   SELECT event_id, exception_type, observed_at
   FROM open_finance.event_dlt_audit
   WHERE consumer_group = 'open-finance-payment-execution-v1'
     AND original_topic = :original_topic
     AND original_partition = :original_partition
     AND original_offset = :original_offset;
   ```

   No row at these coordinates does not yet mean missing evidence. A replay keeps the original event id (HLD § 14.2), and `event_dlt_audit` keeps one row per event id and consumer group, with the coordinates and `observed_at` of the first arrival. A replayed command that dead-lettered again therefore has no row at its own coordinates: the DLT audit listener counted it and logged it at ERROR with `repeat_arrival=true`, and added no row. For such a record, also read its `id` header (the outbox event id, a UUID; strip enclosing JSON quotes), still never the value, and look the event up:

   ```sql
   SELECT event_id, original_topic, original_partition, original_offset, exception_type, observed_at
   FROM open_finance.event_dlt_audit
   WHERE consumer_group = 'open-finance-payment-execution-v1'
     AND event_id = :event_id;
   ```

   A row at other coordinates is the first arrival of the same event. The record is a repeat arrival, and that row is its audit row. A record without an `id` header, or whose event has no row, has no audit evidence: handle it under step 8.

6. Confirm that the governed audit system records a triage outcome (replayed, discarded with approval, or closed as a business rejection) for every `event_id` found in step 5 (observability runbook, DLT Triage step 6). For a repeat arrival, the outcome must postdate the replay that re-sent it: the first arrival's `replayed` outcome does not cover it.
7. Only when steps 5 and 6 hold for every record, apply the 14-day retention: remove the phase 1 override and upgrade the release (`strimziTopics`), or use the platform's topic tooling:

   ```bash
   kafka-configs.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --alter \
     --entity-type topics --entity-name openfinance.command.payment-execution.v1.dlt \
     --add-config retention.ms=1209600000
   ```

8. Otherwise keep the phase 1 hold at 30 days, triage the records without an audit row or outcome first, and record the deferral in the change record.

### 11.2 Legacy Outbox Rows Before a Connector Redeploy

Commit `ffe83796` in JPA persistence mode could write payment-submitted payloads whose `occurredAt` or `requestedExecutionDate` is not an ISO string. The corrected contract SMT rejects such a row and stops the task (XD-23; HLD § 11.2 and § 22.1).

1. In every environment where `ffe83796` ran in JPA mode, run this query before `helm upgrade` redeploys the connector:

   ```sql
   SELECT id FROM open_finance.event_outbox
   WHERE jsonb_typeof(payload->'occurredAt') <> 'string'
      OR jsonb_typeof(payload->'requestedExecutionDate') NOT IN ('string','null');
   ```

2. No rows: proceed with the rollout.
3. Rows found: never update or delete them. Handle each row only through the governed quarantine and reconciliation in the observability runbook (Connector FAILED on SMT Rejection), with one approval record per row.

### 11.3 Non-Production Key-Encoding Cutover

The connectors now write the raw UTF-8 `aggregate_id` as the record key (`StringConverter`) instead of a JSON-quoted string, which re-partitions the provider topics (XD-03; HLD § 12.3). Production publication has not started. In each non-production environment, recreate the provider topics once at the cutover. Locally, `docker compose down -v` does the same.

1. Confirm the environment is non-production and open a change record.
2. Stop the consumers of `openfinance.provider.payment.v1` and `openfinance.provider.consent.v1` (scale their Deployments to 0).
3. Pause both connectors through the operator path (observability runbook, Debezium Lag step 1), so no worker recreates a topic while it is deleted:

   ```bash
   curl --fail --silent --max-time 10 -X PUT http://127.0.0.1:18083/connectors/open-finance-outbox-postgres/pause
   curl --fail --silent --max-time 10 -X PUT http://127.0.0.1:18083/connectors/openfinance-consent-outbox-postgres/pause
   ```

4. Delete and recreate both topics with the HLD § 12.2 settings (7 days, `delete`; replication factor 3 and `min.insync.replicas=2`, or 1 and 1 on a single-broker environment):

   ```bash
   for topic in openfinance.provider.payment.v1 openfinance.provider.consent.v1; do
     kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --delete --topic "$topic"
     kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --create --if-not-exists \
       --topic "$topic" --partitions 12 --replication-factor 3 \
       --config cleanup.policy=delete --config retention.ms=604800000 --config min.insync.replicas=2
   done
   ```

5. Roll out the release with the `StringConverter` connector configuration (`helm upgrade`), register the updated consent connector definition (§ 13), and resume both connectors with `PUT /connectors/<name>/resume`.
6. Reset every consumer group of the recreated topics to the earliest offset:

   ```bash
   kafka-consumer-groups.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties \
     --group <consumer-group> --topic openfinance.provider.payment.v1 --reset-offsets --to-earliest --execute
   ```

7. Scale the consumers back. Every consumer of `openfinance.provider.*.v1` reads the key with `StringDeserializer` and parses the amount as a decimal (XD-03).

The recreated topics start empty. The connectors resume from their stored source offsets, so facts published before the cutover are not republished; an environment that needs them runs an approved resnapshot.

## 12. Production Gate

Deployment approval requires evidence links for every gate:

- `scripts/verify-open-finance-k8s-ocp.sh`: strict chart lint, the Kubernetes and OpenShift renders of the provider and every standalone service, the fail-closed guards and the named render assertions. The `Open Finance Production Gates` CI job runs it with Helm pinned to v4.2.4, the version the gate is verified with.
- `scripts/verify-open-finance-observability.sh` with Docker, after the § 3 build. `CI=true` makes the Docker-backed evidence mandatory: compose parity, `promtool check rules` and the promtool rule unit tests, `amtool check-config`, `alloy validate`, the Connect image tooling probe, the Flyway scope probe (the provider bootJar's Flyway applies every migration to a `docker-compose.yml`-shaped database with a non-empty `public` schema), the Debezium entrypoint secret canary, the replication-slot exporter scrape and the Connect JMX exporter scrape.
- `scripts/verify-open-finance-services.sh` with Docker and `CI=true`: the SMT contract, connector-chain and Connect runtime suites, the provider's Testcontainers durability suites (`:open-finance-context:open-finance-infrastructure:integrationTest`: outbox atomicity in JDBC and JPA mode, the idempotency binding and lock, retry routing and the DLT audit trail) and the standalone services' tests, coverage gates and jars. Every evidence suite runs with `--rerun`, and the gate fails when a report was not written by that run, records no test, or has a skipped Docker-backed test. The `Open Finance Production Gates` job of `.github/workflows/ci.yml` runs it on every pull request, and the provider's GitLab pipeline runs the durability suites with a Docker-in-Docker service.
- kind evidence: the release installed on a kind cluster whose CNI enforces NetworkPolicy, showing that the Connect image starts under `runAsNonRoot` with its numeric USER, and that Connect REST and JMX are unreachable from unlabelled pods.
- The Gradle tests and coverage gates, connector/SMT contract tests, image scanning, admission-policy checks, migration compatibility, and a pre-production failure drill.
- For an environment whose DLT ran at 30 days: the § 11.1 evidence (phase 1 hold, DLT audit group lag 0, the audit rows and triage outcomes of every record older than 14 days) before the 14-day retention is applied.
- Cluster evidence that no command of this release produces (traceability § 8.4 #4): on kind with a Strimzi SASL_SSL broker, the connector task RUNNING, the registration Job's HTTP 200 or 201, a connector PUT with a `producer.override.*` key rejected with HTTP 400, and `helm test`; on OpenShift, `getent` under the restricted-v2 policy, the Connect worker under an arbitrary UID, and the user-workload Prometheus targets visible.
- Every item of HLD § 23.2 (required pre-production evidence) and DDD principles § 10, including those that no command of this release runs (traceability § 8.4 #11): a schema compatibility gate for all supported consumers, Kafka outage and Connect and broker restart tests, forced duplicate delivery, a load test at 2x forecast peak, the WAL exhaustion, Redis, broker, connector and DR drills, the security review, threat model, dependency scan, image scan and SBOM review, and the migration review. The image scan and the SBOM review cover the Connect image and the SMT plugin jar, which this release changed (A-10, A-02).
- Every precondition of § 12.1, each with its approval link or the alternative that the item names.

### 12.1 Pending Approvals and Go-Live Blockers

None of the items below is approved or decided, and none has been submitted: no request has been drafted or sent to the ARB, Technology Risk, Information Security, Data Protection, Compliance, the product owner or any other approver. Each is an unchecked precondition of production approval, taken from sections 7 and 9.7 of `docs/architecture/open-finance/REMEDIATION_TRACEABILITY_FFE83796.md`. The environment's approval record ticks an item only when it links the named approvers' written decision, or shows the alternative that the item names; never tick an item in this guide. An operator, a release manager or a change record cannot approve, accept or waive any item. Every ADR-015 exception below needs an owner, compensating controls, an expiry date and ARB approval (ADR-015 § Compliance), and Technology Risk approval (HLD § 3.1). Its expiry date is not set yet: the ARB and Technology Risk fix it in the approval record at approval, at most two sprints after it.

- [ ] **P-01** ADR-015 exception XD-24(a): Consent Authorization's DPoP `jti` replay protection is per pod only (a static cache of 1000 entries, no nonce), so a proof can be replayed against another pod within its lifetime unless the gateway blocks it. Owner: the Consent Authorization workstream. Compensating control: gateway DPoP validation. Approvers: the ARB and Technology Risk.
- [ ] **P-02** ADR-015 exception XD-24(b): Connect REST without TLS or authentication. The § 6 record holds its owner, approvers (the ARB and Technology Risk), compensating controls, residual risk, expiry and status.
- [ ] **P-03** ADR-015 exception XD-24(c): behind an edge-terminating OpenShift Route (`route.tls.termination: edge` in both charts, § 7), the application cannot verify client certificates, so the client-certificate mTLS of ADR-007 § Guardrails is not met at the application. Owners: the Consent Authorization and platform deployment workstreams. Compensating control: gateway mTLS (consent management HLD § 1, `consent-management-system-hld.md`). No repository document records this exception yet. Approvers: the ARB and Technology Risk.
- [ ] **P-04** Funds reservation posture: production-like environments run `funds.reservationMode=unavailable` (§ 5), so immediate payments return HTTP 503 until a documented core-banking API exists with an idempotent reserve and release by reference and a hold expiry. The approval record states this posture. Deciders: the product owner and the user, with the core-banking owner.
- [ ] **P-05** Per-environment deployment values from the identity and platform teams: the tenant id (`tenant.id`, `OPENFINANCE_CA_TENANT_ID`); the Keycloak FAPI realm issuer, audience, required consent scope, first-party client ids and SCA `acr` value (§ 13), replacing every placeholder of the consent `deploy/values.yaml` (`example-lfi`, `https://identity.example.com/realms/open-finance`, `https://consent.open-finance.example.com`, `example-consent-portal`, `urn:example.com:acr:sca` and the identity CIDR `192.0.2.10/32`), because the consent service does not reject the `example*` values at startup; the identity egress namespaces or CIDRs (§ 5, § 13); the consent database CA and `OPF_CONSENT_DB_*` before the consent connector is registered (§ 13.1); and `OPENFINANCE_BM_MONGODB_URI`, `OPENFINANCE_BFD_MONGODB_URI` and `OPENFINANCE_PFD_MONGODB_URI` (§ 13.2), which fall back to `mongodb://localhost:27017` when unset.
- [ ] **P-06** PII hash salt exposure (SEC-01): in any environment where a Connect worker started a connector task from a definition without the salt masking (§ 6; masked from `2b8cefdd` on), the salt was logged in cleartext to stdout, Loki and `/kafka/logs`. The approval record states that no such task ran in the environment, or links the decision of Information Security and the Data Protection owner on purging the affected logs and archives and on salt rotation, which changes every pseudonym.
- [ ] **P-07** DLT audit principal (§ 8.1 step 2). Pending exception P-07 needs ARB and Technology Risk approval, with the HLD owner for the HLD § 14.2 deviation: the approval record links their approval, or the rollout uses a dedicated DLT audit credential. Without either, production approval waits.
- [ ] **P-08** Flyway history location: whether the provider scopes Flyway to schema `open_finance` in every environment, with a one-time history relocation for existing databases, is open (§ 8). The approval record states the environment's Flyway configuration. Decider: the provider workstream.
- [ ] **P-09** Insurance APIs: the provider jar serves `/open-insurance/v1/**`, but the chart routes only `/open-finance/`, so the insurance APIs are unreachable from outside. The approval record states that the release exposes no insurance API. Deciders: the product owner and the ARB.
- [ ] **P-10** Contract decisions not taken: a v2 string amount (irreversible, needs a challenge review), a null `revocationReason`, a keyed MAC instead of salted SHA-256, a PaymentExecutionCompleted contract, a command expiry and the third retry tier. A V4 DLT occurrence table is not proposed either. The release ships the v1 contracts unchanged. Deciders: contract governance, Data Protection and Information Security, with the ARB for the two irreversible items, the v2 amount and the V4 DLT occurrence table.
- [ ] **P-11** Go-live blocker: the provider takes `tppId` from the `x-fapi-financial-id` header, so a caller can claim another TPP's id and probe its idempotency keys (409 vs 201). The P0 Wave 0 security story derives `tppId` from the authenticated client, adds an ownership check on GET `/payments/{id}` and adds a provider FAPI SecurityFilterChain; per the security review, the provider otherwise falls back to Spring Boot's default resource-server chain (Bearer accepted, no DPoP), which is unverified on a cluster. Approvers: the product owner, Information Security and Technology Risk.
- [ ] **P-12** Repository housekeeping, not a cluster change: the user deletes the obsolete, untracked `V20260802_01__create_open_finance_eventing.sql` in the main checkout, where it breaks compose initdb ordering. It is git-ignored, so an image built from Git cannot contain it.
- [ ] **P-13** Banking Metadata's 83 legacy `com.loanmanagement.*` test sources are excluded by `verifyTestSourceScope` and do not run. The approval record does not count them as test evidence. Decider: the repository owner (`docs/architecture/REPOSITORY_STRUCTURE_POLICY.md`), who migrates or deletes them.
- [ ] **P-14** Go-live blocker (TRC-BLK-4): the three account-information services validate access tokens with an HS256 shared secret instead of the FAPI 2.0 PS256/ES256 profile, and Banking Metadata and Personal Financial Data accept the committed placeholder as the HMAC key when their secret is unset (§ 13.2). The follow-up is the XD-15 migration story, or at least a guard that rejects placeholder and `RUNTIME_MANAGED*` secrets. Approvers: Information Security, the ARB and Technology Risk.
- [ ] **P-15** Known gap (DDD-05, § 5): payment consents are still validated against the seeded `InMemoryPaymentConsentAdapter`. Approval to expose payment initiation to TPPs in a production environment requires the Consent Authorization ACL story; until it lands, the approval record states the gap and the payment initiation scope it excludes. Approvers: the product owner, the ARB and Technology Risk.
- [ ] **P-16** DPoP proof-algorithm override (§ 13): the approval record shows that `OPENFINANCE_CA_DPOP_PROOF_ALGORITHMS` is unset or within `PS256,ES256`, or links the approval of the ADR-015 exception by the ARB, Information Security and Technology Risk.
- [ ] **P-17** Connect pod storage (G-38): the Connect emptyDir size limits (`connect-logs` 1Gi, `connect-data` 512Mi, `tmp` 512Mi) add up to the container's 2Gi ephemeral-storage limit, so writes outside them, or logs on top of full volumes, can get the pod evicted. It is unsized until a kind check. Approvers: Technology Risk, with the platform deployment owner.
- [ ] **P-18** Environment classification (K8S-04 residual): a digit-suffixed name such as `dev-prod1`, `test-dr1` or `sandbox-prod2` is sandbox-class (§ 5) and renders with `funds.reservationMode=simulator`, and whether staging, UAT and preprod stay production-like, as they are today, needs a product decision. The approval record states the release's `global.environment` and `funds.reservationMode`, and that a production-like environment does not use a sandbox-class name. Deciders: the product owner, with the platform deployment owner.
- [ ] **P-19** Retention matrix (traceability § 6.3): the approval record links Compliance's confirmation of the retention of every store in that matrix for the environment, including the `event_dlt_audit` policy value, for which no purge is set, and the immutable audit store's value of five years or more for AML-relevant records, whose legal basis is external knowledge still to verify (traceability § 5.4, G-41). Approver: Compliance.
- [ ] **K8S-03** NetworkPolicy disable: no `networkPolicy.disabledException` exists. The approval record shows `networkPolicy.enabled=true` for every release, or links the approval of the ADR-015 exception by the ARB and Technology Risk (§ 6).
- [ ] **MIN-B-FUNDS-HOLD** A funds hold expiry and the FUNDS_PENDING saga need an ADR that amends HLD § 8, and the documented core-banking API of P-04. No core-banking reservation adapter ships in this release. Approvers: the ARB and the core-banking owner.

## 13. Standalone Bounded-Context Services

Banking Metadata, Business Financial Data, Personal Financial Data, and Consent Authorization are separate Boot 4/Java 21 release units. Build and verify all standalone candidates with:

```bash
scripts/verify-open-finance-services.sh
BUILD_IMAGES=true scripts/verify-open-finance-services.sh
```

The Docker-backed suites are release evidence (XD-17): Consent Authorization's PostgreSQL `integrationTest` and the real-Redis and real-MongoDB container suites (`*ContainerIntegrationTest`) of Banking Metadata, Business Financial Data and Personal Financial Data. The gate fails when one of them has a skipped test or no report written by that run. With `CI=true` the suites fail, instead of being skipped, when Docker is unreachable: each service's GitLab `quality_gate` runs with a `docker:26.1.3-dind` service, and each Jenkinsfile exports `CI=true`, so its agent must provide Docker.

Each deployable service uses the shared `services/helm/open-finance-service` chart and its own values file. Install each as a separate Helm release so upgrades, rollback, HPA, identity, Service DNS, and network policy remain independent:

```bash
helm upgrade --install banking-metadata \
  services/helm/open-finance-service \
  --namespace open-finance \
  --values services/openfinance-banking-metadata-service/deploy/values.yaml \
  --atomic
```

For OpenShift, add `services/helm/open-finance-service/values-openshift.yaml`: it enables the Route and one ServiceMonitor per release, labelled `monitoring: open-finance` like the provider overlay, because OpenShift user-workload monitoring discovers only ServiceMonitors and PodMonitors, not `prometheus.io` annotations. It scrapes `/actuator/prometheus` on port `management` for Consent Authorization and on port `http` for the other services. External Secrets must create the referenced service-specific Secret with environment-variable keys before rollout. Production values must replace example repositories/tags with signed immutable digests.

Consent Authorization uses PostgreSQL/Flyway for consent, authorization-code, token-session, and secret metadata, with a transactional outbox for consent facts. Before rollout, provision the referenced Secret with datasource credentials, internal JWT material, and service credentials.

Consent Authorization runtime contract (XD-14):

- The Secret `openfinance-consent-authorization-secrets` holds `OPENFINANCE_INTERNAL_JWT_HMAC_SECRET` (at least 32 bytes), `OPENFINANCE_INTERNAL_USERNAME` and `OPENFINANCE_INTERNAL_PASSWORD`, next to the datasource credentials. These keys never appear in Helm values. The consent service refuses to start when `OPENFINANCE_INTERNAL_JWT_HMAC_SECRET`, `OPENFINANCE_INTERNAL_USERNAME` or `OPENFINANCE_INTERNAL_PASSWORD` (or any required `OPENFINANCE_CA_*` value) has leading or trailing whitespace or a control character (SB-01). The error names the key, never the value. Create these Secret entries with `--from-literal`, or strip the trailing newline before `--from-file` (for example `openssl rand -base64 48 | tr -d '\n'`).
- The environment-owned values set `OPENFINANCE_CA_TENANT_ID` (pattern `^[A-Za-z0-9._:-]{1,120}$`), `OPENFINANCE_CA_OAUTH2_ISSUER_URI`, `OPENFINANCE_CA_OAUTH2_AUDIENCE`, `OPENFINANCE_CA_OAUTH2_JWS_ALGORITHMS` (`PS256,ES256`), `OPENFINANCE_CA_REQUIRED_SCOPE`, `OPENFINANCE_CA_FIRST_PARTY_CLIENT_IDS` and `OPENFINANCE_CA_AUTHORIZE_REQUIRED_ACR`. `deploy/values.yaml` carries example.com placeholders for them. The service fails startup when a required key is missing. `OPENFINANCE_CA_DPOP_PROOF_ALGORITHMS` (default `PS256,ES256`, from `application.yml`) sets the DPoP proof algorithms the service accepts and advertises as `algs` (API-SEC-01). Leave it unset, or set it to `PS256`, `ES256` or both: the algorithms this release uses for the FAPI 2.0 profile that the Open Finance guardrails catalog requires (`open-finance-guardrails-standards-catalog.md` § 2.A; XD-15). At startup the service rejects only symmetric, unsigned and unknown algorithms; it accepts any RSA or EC algorithm, RS256 included, so it cannot stop a value that leaves the FAPI 2.0 profile. An override that admits any other algorithm, for example RS256 during a client migration, needs an ADR-015 exception (pending decision P-16, § 12.1) with an owner, compensating controls and an expiry date. The ARB (ADR-015 § Compliance: every exception needs ARB approval) and Information Security (HLD § 3.1: the owner of identity and cryptographic controls) must approve the exception before the override is used in any environment, and Technology Risk (HLD § 3.1: the approver of residual risk and production exceptions) must also approve it before the override is used in a production-like environment (§ 5). No such exception has been requested or approved, and an operator, a release manager or a change record cannot approve one.
- `OPENFINANCE_CA_FORWARD_HEADERS_STRATEGY=native` and `OPENFINANCE_CA_EMBEDDED_AS_ENABLED=false` are fixed in `deploy/values.yaml`.
- NetworkPolicy is mandatory outside sandbox-class environments, as in the provider chart (§ 6): `networkPolicy.enabled=false` fails the render for a production-like `global.environment` (the services chart default is `production`) unless `networkPolicy.disabledException` records an unexpired ADR-015 exception that both the ARB and Technology Risk have approved. The rules of § 6 apply: the chart cannot check the approval, and an operator, a release manager or a change record cannot approve the exception.
- Identity egress is required (DDD principles § 7 item 1 and § 8 item 8). The service validates DPoP-bound JWTs against `OPENFINANCE_CA_OAUTH2_ISSUER_URI` and fetches OIDC discovery and the JWKS at runtime, so the environment-owned values set `networkPolicy.identityEgress`: the identity provider namespace(s) in `namespaces` or its approved CIDRs in `cidrs`, on `ports` (default TCP 443). `deploy/values.yaml` sets `required: true` and the RFC 5737 placeholder `192.0.2.10/32`. The services chart fails closed (`helm template` and `helm upgrade --install` stop) for any release that sets `required` or configures a `*_ISSUER_URI` or `*_JWK_SET_URI` key in `config` or `extraEnv` without an identity peer; `additionalEgressCidrs` does not satisfy it. As in the provider chart (§ 5), the schema and the templates reject any `/0` CIDR and an empty `egressNamespaces` or `egressPorts` list.
- Actuator is served on the management port 8081 (`management.port` and `OPENFINANCE_CA_MANAGEMENT_PORT`). The ServiceMonitor and the `prometheus.io/port` annotation scrape `/actuator/prometheus` there, and the NetworkPolicy admits 8081 only from the monitoring namespaces, including `openshift-user-workload-monitoring`. The kubelet probes `/livez` and `/readyz` on port `http`. Route and Ingress never publish the management port.

PKCE uses an unkeyed SHA-256 digest and therefore does not require an HSM; signing and authentication key material remains externally managed.

ATM Directory, Confirmation of Payee, and Open Products remain non-deployable launcher shells.

### 13.1 Consent Connector Prerequisites

The consent connector publishes consent facts to `openfinance.provider.consent.v1` and heartbeats to `open-finance-connect-heartbeat.opf-consent`. The provider chart provisions neither, because its scope is the payment connector and the payment command topics (XD-04). Complete these steps before the connector is registered:

1. Create the consent-side topics: `openfinance.provider.consent.v1` (7 days, `delete`, HLD § 12.2) and `open-finance-connect-heartbeat.opf-consent` (1 partition, 1 day). Production uses replication factor 3 and `min.insync.replicas=2`:

   ```bash
   kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --create --if-not-exists \
     --topic openfinance.provider.consent.v1 --partitions 12 --replication-factor 3 \
     --config cleanup.policy=delete --config retention.ms=604800000 --config min.insync.replicas=2
   kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --create --if-not-exists \
     --topic open-finance-connect-heartbeat.opf-consent --partitions 1 --replication-factor 3 \
     --config cleanup.policy=delete --config retention.ms=86400000 --config min.insync.replicas=2
   ```

2. Grant the Connect principal WRITE and DESCRIBE on both heartbeat topics and on the consent fact topic (HLD § 18.2). No business consumer is granted READ on a heartbeat topic:

   ```bash
   kafka-acls.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --add \
     --allow-principal "User:<connect-principal>" --operation Write --operation Describe \
     --topic open-finance-connect-heartbeat.opf --topic open-finance-connect-heartbeat.opf-consent \
     --topic openfinance.provider.consent.v1
   ```

3. Give the consent database principal logical-replication access, and install the SMT plugin containing `consent-lifecycle-v1.json` on the Connect workers.
4. Register `services/openfinance-consent-authorization-service/deploy/debezium-connector.json` through the controlled Kafka Connect deployment, as described below.

Namespace pods cannot reach Connect REST, so register the consent connector through the RBAC-audited operator path. In one terminal:

```bash
kubectl -n open-finance port-forward \
  svc/open-finance-provider-open-finance-provider-connect 18083:8083
```

In a second terminal:

```bash
jq '.config' services/openfinance-consent-authorization-service/deploy/debezium-connector.json \
  | curl --fail --show-error --silent --max-time 10 \
      -X PUT -H 'Content-Type: application/json' --data-binary @- \
      http://127.0.0.1:18083/connectors/openfinance-consent-outbox-postgres/config
```

Alternatively, pipe the same payload into a Connect worker:

```bash
jq '.config' services/openfinance-consent-authorization-service/deploy/debezium-connector.json \
  | kubectl -n open-finance exec -i deploy/open-finance-provider-open-finance-provider-connect -c kafka-connect -- \
      curl --fail --show-error --silent --max-time 10 \
        -X PUT -H 'Content-Type: application/json' --data-binary @- \
        http://localhost:8083/connectors/openfinance-consent-outbox-postgres/config
```

Before registering, confirm that the Connect workers expose the `OPF_CONSENT_DB_*` variables from the external Secret, including `OPF_CONSENT_DB_SSL_ROOT_CERT`: the path of the mounted consent database CA certificate, which `sslmode=verify-full` needs (§ 5). The provider chart does not render these variables or mount that CA yet, so do not register the consent connector on workers that lack them. The definition must not contain `producer.override.*`, `consumer.override.*` or `admin.override.*` keys, because the workers reject client overrides.

### 13.2 Account-Information Services Runtime Contract

Banking Metadata (`BM`), Business Financial Data (`BFD`) and Personal Financial Data (`PFD`) serve account information from a MongoDB read model and cache it in Redis (HLD § 6.5 and § 15.3; HLD ADR-007). Below, `<CTX>` is `BM`, `BFD` or `PFD`, and `<context>` is `bankingmetadata`, `businessfinancialdata` or `personalfinancialdata`. Each service's `deploy/values.yaml` sets `OPENFINANCE_<CTX>_PERSISTENCE_MODE: mongodb` and `OPENFINANCE_<CTX>_CACHE_MODE: redis`, and names its Secret in `existingSecret.name`: `openfinance-banking-metadata-secrets`, `openfinance-business-financial-data-secrets` and `openfinance-personal-financial-data-secrets`. The chart loads that Secret with `envFrom`, so the container does not start while the Secret is missing; a missing key inside it is not detected. The MongoDB and Redis URIs carry credentials: put them in the Secret, never in Helm values (§ 4).

MongoDB read model. Spring Boot 4 binds the MongoDB client from `spring.mongodb.uri`; `spring.data.mongodb.uri` is no longer read.

| Service | Variable, bound to `spring.mongodb.uri` | Default when the variable is unset |
|---|---|---|
| Banking Metadata | `OPENFINANCE_BM_MONGODB_URI` | `mongodb://localhost:27017/open_finance_banking_metadata` |
| Business Financial Data | `OPENFINANCE_BFD_MONGODB_URI` | `mongodb://localhost:27017/open_finance_business_financial_data` |
| Personal Financial Data | `OPENFINANCE_PFD_MONGODB_URI` | `mongodb://localhost:27017/open_finance_personal_financial_data` |

- Risk (P-05; TRC-BLK-3 residual): the default does not fail closed. Neither the services chart nor any `deploy/values.yaml` sets these variables. A release whose Secret lacks the key starts and points its read model at `localhost:27017` inside its own pod, where no MongoDB runs, so every read that the cache does not answer fails. The read model is the fallback for every cache miss (HLD § 6.5).
- Required value: the URI of the environment's approved MongoDB deployment for that service's read model, with the service's own credentials and database, as the `OPENFINANCE_<CTX>_MONGODB_URI` key of the service Secret. Before rollout, list the Secret's key names, never its values, and confirm that the key is there:

  ```bash
  kubectl -n open-finance get secret openfinance-banking-metadata-secrets -o json | jq -r '.data | keys[]'
  ```

- The committed configuration sets no MongoDB request timeout, so the HLD § 20 target that the Redis command timeout stays below the database request timeout cannot be checked yet (G-32 in `docs/architecture/open-finance/REMEDIATION_TRACEABILITY_FFE83796.md` § 5.4). If an environment's URI sets one, it must stay above the Redis command budget `OPENFINANCE_<CTX>_REDIS_COMMAND_TIMEOUT`.

Redis read cache. Each service keeps two separate Redis budgets (HLD § 15.3 and § 20; observability runbook, Redis Cache Fallback Surge):

| Setting | Variable | Default | What it bounds |
|---|---|---|---|
| `spring.data.redis.url` | `OPENFINANCE_<CTX>_REDIS_URL` | `redis://localhost:6379` | The Redis endpoint. The services define no separate host, port or password variable; the URL carries them. |
| Connection budget, `spring.data.redis.timeout` | `OPENFINANCE_<CTX>_REDIS_CONNECTION_INIT_TIMEOUT` | `1s` | The whole connection initialization (DNS, TCP connect, TLS and `HELLO`/`AUTH`) and Spring's wait for a reply. Lettuce arms it before the TCP connect. |
| TCP connect timeout, `spring.data.redis.connect-timeout` | `OPENFINANCE_<CTX>_REDIS_CONNECT_TIMEOUT` | `500ms` | The TCP connect only. The connection budget must cover it. |
| Command budget, `openfinance.<context>.cache.command-timeout` | `OPENFINANCE_<CTX>_REDIS_COMMAND_TIMEOUT` | `100ms` | Each Redis command, through Lettuce `TimeoutOptions`. A slower command is a cache miss answered by the read model, counted as `reason="timeout"`. |

- Production Redis uses TLS and authentication (§ 2): set a `rediss://` URL with the Redis credential, as the `OPENFINANCE_<CTX>_REDIS_URL` key of the service Secret.
- An unset `OPENFINANCE_<CTX>_REDIS_URL` connects to `localhost:6379` inside the pod, where no Redis runs. Responses stay correct, because a failed Redis read is a cache miss answered by the read model, but every read then lands on MongoDB and `openfinance_cache_fallback_total` counts `reason="redis_error"`.
- The service refuses to start when the command budget is not a positive duration, or when the connection budget is shorter than the TCP connect timeout or than the command budget. Do not set the connection budget to the command budget: every handshake slower than 100 ms would then fail and send every read to the read model. `OPENFINANCE_<CTX>_REDIS_TIMEOUT` is no longer read; remove it from environment values.

Network egress. The services chart admits egress on `networkPolicy.egressPorts` only to the namespaces in `networkPolicy.egressNamespaces` (chart default `open-finance` and `observability`), and `networkPolicy.additionalEgressCidrs` admits TCP 443 only. The three `deploy/values.yaml` files set `egressPorts: [443, 4318, 6379, 27017]`. MongoDB on 27017 and Redis on 6379 must therefore be reachable in a namespace listed in `egressNamespaces`. No chart value meant for these dependencies admits a CIDR outside the cluster on 27017 or 6379, so the NetworkPolicy blocks a MongoDB or Redis endpoint that is reachable only that way, and this release has no supported setting for one. `networkPolicy.identityEgress` is only for the identity provider's OIDC discovery and JWKS (§ 13): the chart renders each of its `namespaces` and `cidrs` as a peer on every port in its `ports`, and the schema accepts any port from 1 to 65535, so it would admit such an endpoint. Never use it for MongoDB or Redis.

Token validation (go-live blocker P-14, § 12.1; not approved). The three services validate access tokens with an HS256 shared secret, not the FAPI 2.0 PS256/ES256 profile. Banking Metadata and Personal Financial Data read `OPENFINANCE_BM_JWT_SECRET` and `OPENFINANCE_PFD_JWT_SECRET`; when the variable is unset, they use the committed placeholder `RUNTIME_MANAGED__USE_SYSTEM_SECRETS_API` as the HMAC key, so they accept a token signed with that published value. Business Financial Data binds `openfinance.businessfinancialdata.security.jwt-secret` (environment form `OPENFINANCE_BUSINESSFINANCIALDATA_SECURITY_JWTSECRET`), whose default is empty, and refuses to start without it.
