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
- Production monitoring that deploys `monitoring/postgres-exporter/queries.yml` with its PostgreSQL exporter and the WAL retention rules from `monitoring/prometheus/rules/open-finance-alerts.yml` for both slots, `open_finance_outbox_v1` and `open_finance_consent_outbox_v1`. The chart ships no PrometheusRule. The exporter role needs `pg_monitor` visibility of `pg_replication_slots`.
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

Enable `ingress.enabled=true` only when the cluster ingress class and TLS secret are provisioned. Keep the Connect REST service internal.

Connect REST controls (DDD principles § 7 items 2 and 7; HLD § 11.3 and § 18.2):

- The Connect NetworkPolicy admits TCP 8083 only from pods that exactly match the connector-registration selector (`app.kubernetes.io/component: connector-registration`) or the Connect worker selector (worker-to-leader request forwarding). No namespace-wide peer is allowed, and no rule admits the JMX port 9998.
- The workers set `connector.client.config.override.policy=None`. Transport security and the producer settings (`acks=all`, idempotence, LZ4, 64 KiB batches, 5 ms linger) are worker defaults for the worker, producer, consumer and admin clients, and a connector that sets `producer.override.*`, `consumer.override.*` or `admin.override.*` is rejected.
- The `env` ConfigProvider uses `allowlist.pattern` (`kafkaConnect.configProviderAllowlistPattern`, verified in kafka-clients 4.3.0 shipped with Debezium 3.6.0.Final). Connectors can resolve only the `OPF_DB_*`, `OPF_CONSENT_DB_*` and `OPF_PII_HASH_SALT` variables, never the worker's `CONNECT_*` Kafka credentials. The database password and the PII hash salt stay resolvable by connectors, so the NetworkPolicy is their primary control.
- `SENSITIVE_PROPERTIES` lists every secret-backed `CONNECT_*` variable so that the Debezium entrypoint never prints them to container logs.
- Operators reach Connect REST only through `kubectl port-forward` or `kubectl exec`, which are RBAC-controlled and audited. See the observability runbook, Debezium Lag step 1.

Connect REST has no TLS or authentication yet. This is an ADR-015 Compliance exception:

| Item | Record |
|---|---|
| Deviation | Connect REST (8083) serves plain HTTP without authentication, contrary to HLD § 18.1 (TLS with hostname validation for Connect traffic). |
| Owner | Platform deployment workstream (Helm chart and Connect runtime). |
| Compensating controls | Exact-label pod-selector NetworkPolicy on 8083, override policy `None`, the config-provider allowlist, and RBAC-audited operator access. |
| Residual risk | A caller that reaches 8083 could register a connector that resolves the database password or the PII hash salt. |
| Expiry | Two sprints after ARB acceptance. Closing it needs a platform certificate-source decision for Connect REST TLS and client authentication. |
| Status | Escalated; ARB approval pending. The exception is not accepted until the ARB approves it. |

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

The workloads are compatible with `restricted-v2`: no fixed UID/GID, no privilege escalation, all capabilities dropped, runtime-default seccomp, read-only root filesystems, and writable `emptyDir` mounts only where needed. No privileged SCC is required.

The OpenShift overlay enables a TLS Route and ServiceMonitors. Confirm the monitoring label and Route certificate model match the target cluster.

## 8. Database and Connector Sequence

1. Apply backward-compatible Flyway migrations. Flyway locking serializes concurrent startup migration attempts.
2. Confirm the `open_finance.event_outbox` table and publication user grants.
3. Confirm Kafka domain, retry, DLT, and Connect internal topics. Enable `strimziTopics.enabled` only when the Strimzi Topic Operator owns them.
4. Roll out Kafka Connect and verify both workers join the distributed group.
5. The Helm hook waits for Connect and idempotently updates the Debezium connector configuration.
6. Roll out provider pods and wait for database-backed readiness.
7. Run the Helm health test and an atomic outbox smoke transaction.

Never drop the Debezium replication slot during a normal rollout. A slot recreation requires reconciliation and approved replay handling.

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

## 12. Production Gate

Run `scripts/verify-open-finance-k8s-ocp.sh`, the Gradle tests and coverage gates, connector/SMT contract tests, image scanning, admission-policy checks, migration compatibility, and a pre-production failure drill. Deployment approval requires evidence links for every gate.

## 13. Standalone Bounded-Context Services

Banking Metadata, Business Financial Data, Personal Financial Data, and Consent Authorization are separate Boot 4/Java 21 release units. Build and verify all standalone candidates with:

```bash
scripts/verify-open-finance-services.sh
BUILD_IMAGES=true scripts/verify-open-finance-services.sh
```

Each deployable service uses the shared `services/helm/open-finance-service` chart and its own values file. Install each as a separate Helm release so upgrades, rollback, HPA, identity, Service DNS, and network policy remain independent:

```bash
helm upgrade --install banking-metadata \
  services/helm/open-finance-service \
  --namespace open-finance \
  --values services/openfinance-banking-metadata-service/deploy/values.yaml \
  --atomic
```

For OpenShift, add `services/helm/open-finance-service/values-openshift.yaml`. External Secrets must create the referenced service-specific Secret with environment-variable keys before rollout. Production values must replace example repositories/tags with signed immutable digests.

Consent Authorization uses PostgreSQL/Flyway for consent, authorization-code, token-session, and secret metadata, with a transactional outbox for consent facts. Before rollout, provision the referenced Secret with datasource credentials, internal JWT material, and service credentials.

Consent Authorization runtime contract (XD-14):

- The Secret `openfinance-consent-authorization-secrets` holds `OPENFINANCE_INTERNAL_JWT_HMAC_SECRET` (at least 32 bytes), `OPENFINANCE_INTERNAL_USERNAME` and `OPENFINANCE_INTERNAL_PASSWORD`, next to the datasource credentials. These keys never appear in Helm values.
- The environment-owned values set `OPENFINANCE_CA_TENANT_ID` (pattern `^[A-Za-z0-9._:-]{1,120}$`), `OPENFINANCE_CA_OAUTH2_ISSUER_URI`, `OPENFINANCE_CA_OAUTH2_AUDIENCE`, `OPENFINANCE_CA_OAUTH2_JWS_ALGORITHMS` (`PS256,ES256`), `OPENFINANCE_CA_REQUIRED_SCOPE`, `OPENFINANCE_CA_FIRST_PARTY_CLIENT_IDS` and `OPENFINANCE_CA_AUTHORIZE_REQUIRED_ACR`. `deploy/values.yaml` carries example.com placeholders for them. The service fails startup when a required key is missing.
- `OPENFINANCE_CA_FORWARD_HEADERS_STRATEGY=native` and `OPENFINANCE_CA_EMBEDDED_AS_ENABLED=false` are fixed in `deploy/values.yaml`.
- Actuator is served on the management port 8081 (`management.port` and `OPENFINANCE_CA_MANAGEMENT_PORT`). The ServiceMonitor and the `prometheus.io/port` annotation scrape `/actuator/prometheus` there, and the NetworkPolicy admits 8081 only from the monitoring namespaces, including `openshift-user-workload-monitoring`. The kubelet probes `/livez` and `/readyz` on port `http`. Route and Ingress never publish the management port.

Register `services/openfinance-consent-authorization-service/deploy/debezium-connector.json` through the controlled Kafka Connect deployment after its database principal has logical-replication access and the SMT plugin containing `consent-lifecycle-v1.json` is installed.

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

Before registering, confirm that the Connect workers expose the `OPF_CONSENT_DB_*` variables from the external Secret. The provider chart does not render them yet, so do not register the consent connector on workers that lack them. The definition must not contain `producer.override.*`, `consumer.override.*` or `admin.override.*` keys, because the workers reject client overrides.

PKCE uses an unkeyed SHA-256 digest and therefore does not require an HSM; signing and authentication key material remains externally managed.

ATM Directory, Confirmation of Payee, and Open Products remain non-deployable launcher shells.
