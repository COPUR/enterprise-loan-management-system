# Open Finance Provider Knowledge Transfer

## Operational Orientation

The repository is a Java 26, Spring Boot 4.1 modular banking platform. It
contains DDD bounded-context modules today and defines an independently
deployable Open Finance provider target. Do not infer production readiness from
the design: release evidence, security approvals, migration compatibility, and
operational failure drills remain required.

## Architecture in One Page

1. **Bounded contexts** own business language, aggregate invariants, and local
   PostgreSQL authority. The core source contexts are Customer, Loan, Payment,
   Risk, Compliance, and Open Finance; AmanahFi provides Islamic finance modules.
2. **Hexagonal boundaries** keep pure domains free of Spring/JPA annotations.
   Web, Kafka, persistence, cache, telemetry, and external-provider code are
   adapters behind ports.
3. **Reliable integration** writes an aggregate change and `event_outbox` row in
   one transaction. Debezium captures the committed WAL row and Kafka Connect
   publishes the external contract after ACL/PII transforms.
4. **At-least-once consumption** is made safe by a database-backed inbox with a
   unique `(event_id, consumer_group)` claim. Duplicate conflicts are successful
   no-ops; failures progress through retry topics and the DLT.
5. **Security** uses OAuth 2.1, FAPI 2.0, DPoP, mTLS, purpose/scope consent,
   external secret injection, and PII minimization before the Kafka wire.
6. **Cache-aside** Redis may accelerate reads. A cache loss is a database
   fallback, not a transaction or authorization failure.

See the [C4 and PlantUML index](architecture/DIAGRAM_REFERENCE_INDEX.md) for
the rendered views and source files.

## Repository Navigation

| Area | Responsibility |
|---|---|
| `customer-context`, `loan-context`, `payment-context`, `risk-context`, `compliance-context`, `open-finance-context` | Modular core bounded contexts with domain/application/infrastructure layers |
| `integration-context/kafka-connect-open-finance-smt` | Kafka Connect contract, trace-context, access-policy, and PII masking transform |
| `amanahfi-platform` | Islamic finance bounded-context modules and gateway/event-streaming support |
| `masrufi-framework` | Islamic finance framework and policy capabilities |
| `services/openfinance-*` | Extractable provider service candidates and deployment manifests |
| `open-finance-context/open-finance-infrastructure/helm` | Provider Helm chart and OpenShift values |
| `k8s` | Mesh, Envoy, and observability policy references |
| `governance` | Documentation authority, project topology, backlog, and quality rules |

## Local Development

1. Use the governed toolchain from
   [the component baseline](migration/COMPONENT_BASELINE_2026.md).
2. Build the SMT plugin before starting a Connect runtime:

   ```bash
   ./gradlew :integration-context:kafka-connect-open-finance-smt:jar --no-daemon --no-configuration-cache
   ```

3. Start the focused local eventing stack:

   ```bash
   docker compose -f docker-compose.open-finance-eventing.yml up -d
   ```

4. Use [Local Container Runtime](DOCKER_ARCHITECTURE.md) for local-only security
   constraints and [Kubernetes/OpenShift Deployment](operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md)
   for non-local requirements.

## Delivery and Incident Rules

- Never publish directly to Kafka after committing an aggregate. Persist the
  outbox in the same transaction and let Debezium deliver it.
- Do not delete WAL replication slots, outbox/inbox rows, retry records, or DLT
  records to clear an alert. Recover the pipeline, then reconcile event IDs.
- Treat an unknown AML/provider outcome as blocked or manual review; do not
  fail open.
- Do not store secrets, PII, token material, or PII hashing salts in source,
  Helm values, test fixtures, logs, or diagrams.
- Preserve backward compatibility during schema/event changes. Migrate consumers
  and contracts before removing old fields or topics.

## Verification

```bash
node scripts/validation/render-plantuml-diagrams.mjs --check
node tools/validation-node/src/bin/documentation-audit.mjs
./gradlew clean test --no-daemon --no-configuration-cache
```

Run the full deployment evidence gates documented in the Kubernetes/OpenShift
guide before a controlled environment release.
