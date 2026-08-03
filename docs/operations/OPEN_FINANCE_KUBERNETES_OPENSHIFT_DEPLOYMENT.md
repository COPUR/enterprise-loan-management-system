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

## 6. Kubernetes Deployment

```bash
helm lint open-finance-context/open-finance-infrastructure/helm/open-finance-provider --strict

helm upgrade --install open-finance-provider \
  open-finance-context/open-finance-infrastructure/helm/open-finance-provider \
  --namespace open-finance \
  --create-namespace \
  --values environments/production/open-finance-provider-values.yaml \
  --atomic \
  --timeout 15m
```

Enable `ingress.enabled=true` only when the cluster ingress class and TLS secret are provisioned. Keep the Connect REST service internal.

## 7. OpenShift Deployment

```bash
oc new-project open-finance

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

During Kafka or Connect outage, keep the provider API available, monitor retained WAL bytes, restore the event pipeline, and reconcile outbox event IDs against Kafka and inbox evidence before incident closure.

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

Consent Authorization uses PostgreSQL/Flyway for consent, authorization-code, token-session, and secret metadata, with a transactional outbox for consent facts. Before rollout, provision the referenced Secret with datasource credentials, internal JWT material, and service credentials. Register `services/openfinance-consent-authorization-service/deploy/debezium-connector.json` through the controlled Kafka Connect deployment after its database principal has logical-replication access and the SMT plugin containing `consent-lifecycle-v1.json` is installed. PKCE uses an unkeyed SHA-256 digest and therefore does not require an HSM; signing and authentication key material remains externally managed.

ATM Directory, Confirmation of Payee, and Open Products remain non-deployable launcher shells.
