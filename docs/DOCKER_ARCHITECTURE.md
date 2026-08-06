# Local Container Runtime

This document describes local development dependencies. It is not a production
deployment guide and the default values in Compose are local-only conveniences,
not deployable credentials or certificate material.

## Authoritative Compose Files

| File | Purpose | Main dependencies |
|---|---|---|
| [`../docker-compose.yml`](../docker-compose.yml) | Broader banking development runtime | PostgreSQL 15 logical replication, Redis 7, Confluent Kafka/Zookeeper, Debezium Connect, Keycloak, monitoring and supporting services |
| [`../docker-compose.open-finance-eventing.yml`](../docker-compose.open-finance-eventing.yml) | Focused Open Finance eventing runtime | PostgreSQL 17 logical replication, Redis 7, Apache Kafka 4.3 KRaft, Debezium Connect 3.6 |

The Open Finance deployment model for Kubernetes and OpenShift is documented in
[Open Finance Kubernetes/OpenShift Deployment](operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md).

## Before Starting

1. Build the Kafka Connect SMT plugin required by the Connect worker:

   ```bash
   ./gradlew :integration-context:kafka-connect-open-finance-smt:jar --no-daemon --no-configuration-cache
   ```

2. Provide local values through a non-committed environment file. Do not reuse
   default passwords, development PII-hashing salt, disabled TLS, or plaintext
   Kafka settings outside the local machine.

3. Check the resolved configuration before starting it:

   ```bash
   docker compose -f docker-compose.open-finance-eventing.yml config
   ```

## Start and Stop

```bash
docker compose -f docker-compose.open-finance-eventing.yml up -d
docker compose -f docker-compose.open-finance-eventing.yml ps
docker compose -f docker-compose.open-finance-eventing.yml logs -f opf-kafka-connect
docker compose -f docker-compose.open-finance-eventing.yml down
```

Use `docker compose -f docker-compose.yml ...` only when a feature needs the
broader dependency set. Compose service names, ports, and local images are
defined by the file rather than this guide.

## Eventing Model

- PostgreSQL is the transaction authority. A state mutation and `event_outbox`
  insert commit in one local transaction.
- Debezium captures only committed WAL records. The application does not publish
  to Kafka on the transaction path.
- Kafka Connect loads the Open Finance SMT plugin, which validates the contract,
  promotes trace context, applies access policy, and masks or hashes PII before
  the provider topic.
- Redis is a cache-aside optimization. Losing Redis must not invalidate a
  transaction or authorization decision.
- Local Kafka has a single broker and is intentionally not a representation of
  the production replication, TLS, SASL, or failure-domain posture.

## Production Boundary

Production uses Kubernetes or OpenShift with externally injected secrets,
TLS-authenticated PostgreSQL/Kafka/Redis, managed or operator-owned stateful
services, separate context authority, backup/recovery controls, and evidence
gates. Follow the deployment guide above; do not promote Compose configuration
or its local environment defaults.
