# Open Finance Provider Observability Runbook

## Purpose

This runbook covers the live, near-real-time, and post-live evidence for the Open Finance provider event path:

`HTTP -> PostgreSQL aggregate + outbox -> Debezium -> Kafka -> payment consumer + inbox`

Operational telemetry is not the statutory audit record. Traces and logs can be sampled, delayed, or unavailable. PostgreSQL aggregate state, outbox rows, inbox rows, DLT audit rows, Kafka offsets, and the governed audit archive are the reconciliation evidence.

## Signal Boundaries

| Signal | Store | Purpose | Default local retention |
|---|---|---|---|
| Metrics | Prometheus | Health, SLOs, lag, saturation, alerting | 15 days |
| Traces | Tempo | Request and asynchronous causality | 7 days |
| Logs | Loki | Triage and operational history | 30 days |
| Provider facts | PostgreSQL outbox and Kafka | Durable state-change evidence and replay | Domain policy |
| Consumer success | PostgreSQL inbox | Committed idempotent processing evidence | Compliance policy |
| Dead letters | Kafka DLT and `event_dlt_audit` | Failed-delivery evidence and replay control | Compliance policy |

Raw customer IDs, account IDs, IBANs, national identifiers, and payment payloads are forbidden in metric labels and trace attributes. The OTel Collector removes known forbidden attributes as a second control. The application emits ECS JSON and limits DLT logs to event and Kafka transport coordinates.

## Local Endpoints

| Component | URL |
|---|---|
| Grafana | `http://localhost:3000` |
| Prometheus | `http://localhost:9090` |
| Alertmanager | `http://localhost:9093` |
| Tempo API | `http://localhost:3200` |
| Loki API | `http://localhost:3100` |
| Alloy UI | `http://localhost:12345` |
| OTel HTTP receiver | `http://localhost:4318` |
| Kafka Connect REST | `http://127.0.0.1:8083` (`docker-compose.yml`) or `http://127.0.0.1:18083` (`docker-compose.open-finance-eventing.yml`), loopback only |

The provisioned Grafana dashboard is **Open Finance / Open Finance Unified Observability**. Grafana links a trace ID found in an ECS JSON log to Tempo. Tempo links a selected span back to Loki logs for the same trace.

## Trace Continuity

1. Spring MVC creates or resumes a W3C trace and places `traceId` and `spanId` in logging context.
2. `MdcOutboxEventMetadataProvider` serializes the active span as W3C `traceparent` in the same database transaction as the payment aggregate and outbox row.
3. Debezium EventRouter promotes the outbox `traceparent` column to a native Kafka record header.
4. Spring Kafka listener observations extract that header and create the consumer span on a Java 21 virtual thread.
5. Boot exports spans over OTLP to the Collector. The Collector deletes forbidden identity attributes before sending traces to Tempo.

Debezium capture delay and Kafka queue delay are metrics, not synthetic spans. Do not infer a CDC span where none exists.

## Alert Procedures

### Provider Down

1. Check the application health endpoint and container status.
2. Check PostgreSQL and identity-provider reachability.
3. Confirm Kafka unavailability has not been placed on the synchronous payment transaction path.
4. Search Loki for `service_name="loan-management"` and the deployment time window.

### API Errors

`OpenFinanceApiErrorBudgetBurn` pages when the provider's 5xx ratio stays above 2 percent for 5 minutes. A production-like funds posture (`funds.reservationMode=unavailable`, deployment guide § 5; XD-12) answers every immediate payment with a designed HTTP 503 `SERVICE_UNAVAILABLE` ("Funds reservation is temporarily unavailable"): nothing is persisted, and the TPP may retry with the same idempotency key. Those 503s are not errors. Each one is counted by `open_finance_funds_reservation_total{outcome="unavailable"}`, and the alert subtracts that rate from the 5xx numerator, so it pages only on the remaining 5xx.

1. Open the API error-ratio panel and isolate the failing route and status. Compare the 503 rate on the payment route with `sum(rate(open_finance_funds_reservation_total{outcome="unavailable"}[5m]))`: when they match, the 503s are the designed funds posture, which the product owner changes (a core-banking ACL adapter), not the on-call engineer.
2. Select an ECS log with a `traceId`, then open the linked Tempo trace.
3. Check Hikari pending connections, Redis latency, and downstream HTTP spans.
4. Escalate security failures without logging bearer tokens or request payloads.

### Payment Latency

1. Compare payment queue delay with Kafka consumer lag.
2. Check active virtual threads and Hikari pending connections. Virtual threads do not increase the database connection limit.
3. Check retry-topic lag separately from the primary command topic.
4. Use the trace to distinguish consumer execution time from time spent waiting in Kafka.

### Consumer Lag

`KafkaConsumerLagHigh` pages per consumer group when the payment-execution command group or one of its retry-tier groups lags by more than 1000 records for 5 minutes. The retry-tier groups are pinned to the ids release ffe83796 derived from the main group id: `open-finance-payment-execution-v1.retry-60000` reads `.retry.1m` and `open-finance-payment-execution-v1.retry-900000` reads `.retry.15m` (`PaymentExecutionKafkaConfiguration.groupId`, KE-04). Never rename or reset them outside the consumer-group continuity procedure (deployment guide § 8.1 step 5). The DLT audit group has its own alerts ([DLT Audit Consumer](#dlt-audit-consumer)).

`PaymentExecutionRetryTierStalled` pages when a consumed retry tier (`.retry.1m` or `.retry.15m`) holds a command older than 20 minutes: a partition's lag stayed above 0 for 20 minutes while its group committed nothing, or the tier retained commands for 20 minutes while no retry-tier group ever committed an offset on it. The HLD names no numeric workflow objective (HLD § 21.3, "oldest command/retry age"); 20 minutes is more than the longest designed delay of 15 minutes. A retry container that failed authorization stops while provider readiness stays green, so this alert is often the only signal before the tier's retention deletes the commands.

1. Identify whether lag is on the primary, 1-minute retry, or 15-minute retry topic.
2. Confirm consumer group membership and partition assignment.
3. A retry tier without members or without committed offsets: check the provider logs for authorization failures, and confirm the PREFIXED READ grant on the main group id and the retry-topic grants (deployment guide § 8.1 step 3).
4. Check database saturation before increasing listener concurrency.
5. Scale only up to the topic partition count and the database capacity envelope.

### Kafka Replication

1. Check `UnderReplicatedPartitions`, `UnderMinIsrPartitionCount`, and offline partitions.
2. Restore broker and storage health before changing acknowledgements or ISR controls.
3. Never weaken `acks=all`, idempotence, or minimum ISR to clear the alert.

### Debezium Lag

1. Check connector and task state through Kafka Connect REST using the approved operator path. The Connect NetworkPolicy admits port 8083 only from the connector-registration Job and the Connect workers, so namespace pods cannot reach it. Use either path; both need namespace RBAC for `pods/portforward` or `pods/exec` and are recorded by Kubernetes API audit logging:
   - `kubectl -n open-finance port-forward svc/open-finance-provider-open-finance-provider-connect 18083:8083`, then `curl --silent --max-time 10 http://127.0.0.1:18083/connectors/open-finance-outbox-postgres/status`.
   - `kubectl -n open-finance exec deploy/open-finance-provider-open-finance-provider-connect -c kafka-connect -- curl --silent --max-time 10 http://localhost:8083/connectors/open-finance-outbox-postgres/status`.

   Use read-only `GET` requests during triage. Connector configuration changes go through the Helm registration hook or the governed procedure in the deployment guide.
2. Inspect `MilliSecondsBehindSource`, erroneous events, and queue remaining capacity.
3. Confirm the custom contract and privacy SMT did not fail closed on a contract violation. A failed task follows [Connector Not Running](#connector-not-running).
4. Check PostgreSQL logical slot WAL retention before restarting or resnapshotting.

### Connector Not Running

`OpenFinanceConnectorTaskNotRunning` pages when a connector or task reports a state other than `running` for 1 minute. `OpenFinanceConnectorFailedTasks` pages when any worker reports failed tasks for a connector. Both use the canonical Connect JMX rules (`monitoring/jmx/debezium.yml` and the chart's `connect-jmx-config.yaml`). A failed Debezium task stops reading its replication slot and unregisters its streaming MBean, so `DebeziumSourceLagHigh` goes silent while retained WAL grows.

1. Read the connector and task state through the approved operator path (Debezium Lag step 1): `GET /connectors/<name>/status`. The `trace` of a failed task names the exception.
2. `paused`: confirm that an approved change paused it. Otherwise resume it through the governed procedure.
3. A `DataException` from `OpenFinanceContractPiiTransform` or `OpenFinancePiiMasking` (for example `Contract is not allowed: <contract> [eventId=<id>, lsn=<lsn>]`) is an SMT rejection: follow [Connector FAILED on SMT Rejection](#connector-failed-on-smt-rejection).
4. Any other failure (database reachability or credentials, Kafka authentication or ACLs, worker resources): repair the dependency, then restart the failed task through the approved operator path with `POST /connectors/<name>/tasks/<id>/restart`, and record the action.
5. Watch the slot's WAL retention alerts until the task runs again ([WAL Retention](#wal-retention)).

### Connector FAILED on SMT Rejection

The pipeline stays fail-closed (HLD § 11.2 and § 19.2; UAE-C03; XD-07): the task stopped before anything unsafe was published, and the slot retains WAL from the rejected row on. The only recovery paths are a forward-fix or an approved quarantine entry for that one row.

Forbidden in every environment: `errors.tolerance=all`, rewinding or deleting connector offsets, dropping or recreating the replication slot, and updating or deleting outbox rows.

1. Triage from the status trace only. Take the rule and the `[eventId=<id>, lsn=<lsn>]` context from the task `trace` of `GET /connectors/<name>/status`. Record the event id, LSN, rule and contract. Do not paste payloads or full traces into tickets or chat.
2. Look up the row by id, selecting metadata columns only:

   ```sql
   SELECT id, aggregate_type, event_type, contract_name, contract_version,
          data_classification, occurred_at, created_at
   FROM open_finance.event_outbox
   WHERE id = :event_id;
   ```

3. Open the approval record in the governed audit system: event id, LSN, rule, root cause, chosen path, requester, approvers and timestamps (HLD § 14.2 and § 17).
4. Forward-fix when the row is valid and the contract or policy bundle is wrong: release the corrected SMT policy through controlled promotion (HLD § 18.4). The restarted task re-reads the row from the slot.
5. Quarantine when the row itself cannot be published. It needs four-eyes approval (support authorization plus a second approver) and is allowed only where the Connect REST lockdown is deployed (deployment guide § 6). Add exactly one entry `<eventId>|<lsn>|<approvalRef>` for that row to `kafkaConnect.connector.quarantineEntries` in the reviewed environment values file (at most 50 entries), and apply it with `helm upgrade`, so the registration hook updates the connector:

   ```yaml
   kafkaConnect:
     connector:
       quarantineEntries:
         - "<eventId>|<lsn>|<approvalRef>"
   ```

   Confirm the task is `RUNNING`; restart it as in Connector Not Running step 4 if it is still `FAILED`. The SMT drops only that record at that LSN. Each drop writes one WARN line `Open Finance outbox event quarantined by approved policy: eventId=<id>, lsn=<lsn>, contract=<contract>, approval=<approvalRef>` and increments `kafka_connect_open_finance_quarantined_records_total{connector, task, transformation="contract", contract}` (Connect JMX `kafka.connect:type=plugins,…,transformation=contract,contract=…`; canonical rules in `monitoring/jmx/debezium.yml` and the chart's `connect-jmx-config.yaml`). A drop of an unlisted contract is counted under `contract="unapproved"`. The warning `OpenFinanceConnectorRecordQuarantined` opens for the connector and data-protection owner. It also opens when the restarted task drops the row before its first scrape, so that Prometheus first sees the counter at 1 (on the same worker or another one), and it clears 15 minutes after the drop. A failed scrape or a Prometheus gap of up to an hour does not re-open it for an unchanged counter; a longer gap does, so judge the counter value, not the number of notifications. Confirm the drop from the WARN line for the entry's event id and LSN, not from the count: the counter counts drop deliveries, so a replay before the offset is flushed (a task restart or a Debezium retriable restart) counts the same entry again, and the series exists only while the task runs. Record the WARN line (ids only) in the approval record. The row stays in PostgreSQL.
6. Resnapshot caveat: a resnapshot re-emits rows at new LSNs, so the entry stops matching and the task fails closed again on the same row. Triage and approve a new entry for the new LSN; never widen an entry. Known gap (verified 2026-09-29 on `quay.io/debezium/connect:3.6.0.Final` with `pgoutput` and `postgres:15-alpine`): a task restart, including the one that applies the entry, re-delivered the rejected row with a new `source.lsn` each time, so an entry built from the failure trace did not match. If the task fails again on the same event id with a new LSN, stop: do not chase the LSN with further entries, and escalate to the connector owner, because the quarantine key needs a stable source position (cross-workstream follow-up).
7. Remove the entry in a reviewed change once the connector's committed offset LSN is past it. Read the offset through the operator path; `offset.lsn` must be greater than the entry's LSN:

   ```bash
   curl --silent --max-time 10 \
     http://127.0.0.1:18083/connectors/open-finance-outbox-postgres/offsets
   ```

   Applying the removal restarts the task, which re-registers the counter at 0. That is a reset, not a drop, and opens no warning.

8. Reconcile (HLD § 21.4). Cite the ids-only WARN line of step 5 (event id, LSN, contract, approval reference) as the drop evidence; the `kafka_connect_open_finance_quarantined_records_total` sample only supports it, because it counts drop deliveries. The quarantined fact was never published. The corrective fact must be a new outbox event (new id and idempotency key, `causation_id` = the quarantined id) written through the producer's normal path. Until the producer can emit one, the row stays an open reconciliation item:

   ```sql
   SELECT q.id AS quarantined_event_id, q.contract_name, q.contract_version, q.occurred_at,
          c.id AS corrective_event_id, c.occurred_at AS corrective_occurred_at,
          (SELECT count(*) FROM open_finance.event_inbox i WHERE i.event_id = q.id) AS inbox_claims
   FROM open_finance.event_outbox q
   LEFT JOIN open_finance.event_outbox c ON c.causation_id = q.id::text
   WHERE q.id = :event_id;
   ```

   Expect the quarantined row, no inbox claim, and either a corrective event or an open reconciliation item. Record the outcome in the approval record.

### WAL Retention

The provider slot `open_finance_outbox_v1` and the consent slot `open_finance_consent_outbox_v1` are both monitored. `monitoring/postgres-exporter/queries.yml` emits, per `slot_name`:

| Metric | Meaning |
|---|---|
| `pg_replication_slots_retained_wal_bytes` | Current LSN minus `restart_lsn`; `-1` when `restart_lsn` is NULL (an invalidated slot) |
| `pg_replication_slots_confirmed_flush_lag_bytes` | Current LSN minus `confirmed_flush_lsn` (confirmed LSN progress); `-1` when NULL |
| `pg_replication_slots_safe_wal_size` | WAL bytes that can still be written before `max_slot_wal_keep_size` invalidates the slot; NaN when lost |
| `pg_replication_slots_wal_status_{reserved,extended,unreserved,lost}` | 1 for the current `wal_status` |
| `pg_replication_slots_active` | 1 while a connector task reads the slot |

| Alert | Condition | Severity |
|---|---|---|
| `PostgreSQLLogicalSlotWalRetentionWarning` | Retained WAL above 512 MiB for 10 minutes | warning |
| `PostgreSQLLogicalSlotWalRetentionHigh` | Retained WAL above 1 GiB for 10 minutes | critical |
| `PostgreSQLLogicalSlotInvalidatedOrUnreserved` | `wal_status` is `lost` or `unreserved` for 1 minute | critical |
| `PostgreSQLLogicalSlotMissing` | No series for `open_finance_outbox_v1`, or for `open_finance_consent_outbox_v1` while the consent connector is registered (a status series in the last hour), for 10 minutes | critical |

The consent connector ships with its own rollout (deployment guide § 13.1), so its slot pages only once `openfinance-consent-outbox-postgres` is registered. The local `docker-compose.yml` registers only the provider connector, so the missing consent slot does not page there. A critical slot alert inhibits only the warning of the same slot (Alertmanager `equal: [service, slot_name]`), never another slot's WAL warning.

1. Check whether the slot is active, whether `confirmed_flush_lag_bytes` shrinks, and how much `safe_wal_size` remains.
2. Correlate retained WAL growth with Debezium source lag and connector task state.
3. Restore CDC before pruning any outbox data. Table cleanup does not release WAL retained by a stalled slot.
4. `unreserved` means the next checkpoint may invalidate the slot. Restore the connector at once and prepare the incident plan.
5. A `lost` (invalidated) slot has stopped guaranteeing its WAL. Invoke the approved resnapshot and reconciliation procedure: reconcile outbox event IDs against Kafka and inbox evidence (deployment guide § 11). Never drop, recreate, or rewind a production slot or connector offsets ad hoc.
6. A missing slot series means the slot, the connector registration, or the exporter is gone. Check the exporter scrape before assuming the slot was dropped. Do not recreate a slot without the approved recovery and resnapshot plan.

### Database Pool

1. Check active, idle, pending, timeout, and acquisition-time Hikari metrics.
2. Correlate pending connections with command concurrency and slow PostgreSQL queries.
3. Reduce listener concurrency or repair slow queries before increasing the pool.

### Redis Cache Fallback Surge

`OpenFinanceReadCacheFallbackSurge` reads `openfinance_cache_fallback_total`. It is incremented whenever a Redis cache read, write or evict fails and the request continues against the authoritative store (HLD § 15.3 and ADR-007):

- The account information services (personal financial data, business financial data and banking metadata) count their read caches. Their fallback lands on the MongoDB read model.
- The provider (`open-finance-provider`) counts its payment idempotency cache as `cache="idempotency"` (RC-02). Its fallback lands on the PostgreSQL idempotency store through the provider's Hikari pool, not on MongoDB. The provider also counts every idempotency lookup in `openfinance_cache_requests_total{cache="idempotency", result="hit"|"miss"}`.

The labels are `cache`, `operation`, `reason` (`redis_error`, `timeout`, `deserialization` or `serialization`) and `service`, never a key, consent, payment or account value. Under a ServiceMonitor, `service` is the Kubernetes Service and the application's `management.metrics.tags.service` value moves to `exported_service`. A static or annotation-based scrape keeps the application tag as `service`. The provider sets no `service` tag. Under its ServiceMonitor, `service` is the provider's Kubernetes Service (`<release>-open-finance-provider`) and `job` is `open-finance-provider`. The local static scrape has no `service` label, so the alert names the job `open-finance-provider` instead. The alerts keep `job`, `service` and `cache`.

| Severity | Condition | Meaning |
|---|---|---|
| critical | `redis_error` or `timeout` fallbacks above 0.1 per second for one service (or job) and cache, for 10 minutes | Redis outage or latency surge: reads land on the read model, or on PostgreSQL for `cache="idempotency"` |
| warning | any sustained `deserialization` or `serialization` failure, for 10 minutes | Defect: cached entries do not match the service's DTOs |

Responses stay correct while Redis fails: a failed, slow or unreadable entry is a cache miss answered from the MongoDB read model (account information services) or from PostgreSQL (provider). The business financial data `/transactions` response always carries an ETag computed from the response itself, so `If-None-Match` still returns `304` when it matches and never a stale one. In the provider, PostgreSQL stays the idempotency authority: an entry is cached only after the durable commit, and a failed cache write never fails a committed payment. The risk is load and latency on the authoritative store.

Each account information service keeps two separate Redis budgets (HLD § 15.3 and § 20). `<CTX>` is `PFD` (personal financial data), `BFD` (business financial data) or `BM` (banking metadata):

| Budget | Setting (environment variable, default) | Bounds | Counted as |
|---|---|---|---|
| Command budget | `openfinance.<context>.cache.command-timeout` (`OPENFINANCE_<CTX>_REDIS_COMMAND_TIMEOUT`, `100ms`) | Each Redis command, through Lettuce `TimeoutOptions`. A slower command is a miss served by the read model. | `reason="timeout"` |
| Connection budget | `spring.data.redis.timeout` (`OPENFINANCE_<CTX>_REDIS_CONNECTION_INIT_TIMEOUT`, `1s`) | The whole connection initialization: DNS, TCP connect, TLS and `HELLO`/`AUTH`. It must cover the TCP connect timeout `spring.data.redis.connect-timeout` (`OPENFINANCE_<CTX>_REDIS_CONNECT_TIMEOUT`, `500ms`). | `reason="redis_error"` |

The service refuses to start when the connection budget is shorter than the connect timeout or than the command budget, or when the command budget is not positive. Do not set the connection budget to the command budget: Lettuce arms it before the TCP connect, so every handshake slower than 100 ms (TLS under CPU limits, a slow `AUTH`) would fail and send every read to the read model. The command budget stays below the read model's request timeout (HLD § 20). `OPENFINANCE_<CTX>_REDIS_TIMEOUT` is no longer read; remove it from environment values. A request that misses while Redis stalls pays one command timeout: once the read fails (timeout or error), the cache write for that request is skipped, and in business financial data the transactions ETag write is skipped too. A miss during a Redis brown-out therefore costs one command budget per request, not two or three.

The provider bounds each Redis command with `spring.data.redis.timeout` (`OPF_REDIS_COMMAND_TIMEOUT`, `750ms`), counted as `reason="timeout"`, and the TCP connect with `spring.data.redis.connect-timeout` (`OPF_REDIS_CONNECT_TIMEOUT`, `500ms`). Any other Redis failure is `reason="redis_error"`. The idempotency lookup runs inside the payment transaction, after the PostgreSQL processing lock. A lookup that misses during a Redis stall still writes the result to the cache: the stored record, or a new payment's record after its commit. A payment request can therefore pay two command timeouts (about 1.5 seconds with the defaults) while it holds its database connection, so a Redis stall shows up as Hikari pool pressure.

1. Read the service (for `cache="idempotency"` under the local scrape, the job), cache and reason from the alert, and confirm the rate with `sum by (job, service, cache, reason) (rate(openfinance_cache_fallback_total[5m]))`.
2. `redis_error` or `timeout`: check Redis health (availability, latency, memory, evictions and client connections), TLS (certificate validity and trust store) and authentication (credential rotation and ACLs) for that service's Redis connection. `timeout` means Redis or network latency above the service's command budget (`OPENFINANCE_<CTX>_REDIS_COMMAND_TIMEOUT`). Repeated connection failures with `redis_error` after a restart or failover point to a handshake (DNS, TLS, `AUTH`) slower than the connection budget (`OPENFINANCE_<CTX>_REDIS_CONNECTION_INIT_TIMEOUT`). `redis_error` also covers connections that could not be initialized within the connection budget: check DNS, TLS handshake time and `AUTH` latency before raising the budget, and never raise the command budget to hide a Redis latency surge. For `cache="idempotency"`, the budgets are the provider's `OPF_REDIS_COMMAND_TIMEOUT` and `OPF_REDIS_CONNECT_TIMEOUT`.
3. `deserialization` or `serialization`: check the latest deployment of that service for a change to a cached DTO or to its Jackson configuration (for `cache="idempotency"`, the provider's versioned idempotency cache record). During a rolling update, old and new pods may read each other's entries. Unreadable entries are evicted on read, so drift from a rollout settles as entries are rewritten. A persisting rate is a defect: open a ticket with the service, cache and reason only, never a cached payload or key.
4. Confirm the capacity of the store that takes the fallback traffic, and scale it or shed load before it saturates:
   - Account information services: MongoDB read-model capacity, meaning query latency, connection pool use and CPU of the read-model cluster, and the service's read latency against its NFR.
   - `cache="idempotency"` (provider): PostgreSQL, not MongoDB. Check the provider's Hikari pool (Database Pool: pending, active, timeouts and acquisition time; `HikariPoolPendingConnections`), PostgreSQL latency and lock waits, and the provider's API latency and errors (API Errors). The idempotency hit rate before the incident, `sum(rate(openfinance_cache_requests_total{cache="idempotency", result="hit"}[5m])) / sum(rate(openfinance_cache_requests_total{cache="idempotency"}[5m]))`, shows how much lookup load Redis normally takes off PostgreSQL.
5. Flushing Redis is safe for correctness (ADR-007), but it moves every read onto the read model, and every provider idempotency lookup onto PostgreSQL. Check that capacity before a flush.

### DLT Triage

`PaymentCommandsDeadLettered` pages on every new record in `openfinance.command.payment-execution.v1.dlt` (HLD § 21.3). It has two independent signals: the provider counter `open_finance_payment_execution_commands_total{outcome="dlt"}` and the DLT topic's end offset from kafka-exporter (`kafka_topic_partition_current_offset`). A restarted pod's first dead-lettered command therefore still pages.

1. Query `open_finance.event_dlt_audit` by `event_id` or time range. The listener's ERROR log `Payment execution command moved to DLT` carries the `event_id` and the record's Kafka coordinates. With `repeat_arrival=true`, it is a replayed command that dead-lettered again under its original event id. The table keeps one row per event id and consumer group, with the first arrival's coordinates and `observed_at`, so a repeat arrival adds no row and a time-range query misses it: look it up by `event_id` (deployment guide § 11.1 step 5).
2. Search Loki for the same `event_id`; use the associated `traceId` to open Tempo.
3. Inspect the DLT record headers and raw bytes in the restricted operations tool. Do not paste payloads into tickets or chat.
4. Correct the contract, dependency, or data issue.
5. Replay using the original `event_id` and key. The inbox primary key makes an already committed replay a successful no-op.
6. Record operator identity, reason, approval, replay time, and outcome in the governed audit system.

### DLT Audit Consumer

The DLT audit listener reads the DLT with its own consumer group, `open-finance-payment-execution-v1-dlt-audit` (deployment guide § 8.1 step 2), and writes one `event_dlt_audit` row per record (HLD § 14.2 and § 17). Both alerts read kafka-exporter:

| Alert | Condition | Severity |
|---|---|---|
| `PaymentExecutionDltAuditConsumerMissing` | The audit group has no committed offset on the DLT while the DLT holds records, for 15 minutes | critical |
| `PaymentExecutionDltAuditConsumerLagging` | The audit group has lag on the DLT, for 15 minutes | critical |

A group that never committed has no series at all, so only the first alert can page for it. Until the group catches up, the DLT records it has not read have no audit row, and the DLT retention (14 days) keeps deleting the oldest records.

1. Read the group state through the approved Kafka tooling: `kafka-consumer-groups.sh --bootstrap-server "$BOOTSTRAP" --command-config admin.properties --describe --group open-finance-payment-execution-v1-dlt-audit`.
2. No group, or no members: check the provider logs for authorization failures of the audit listener, and confirm the READ grants on the DLT topic and on the audit group for the provider principal (deployment guide § 8.1 step 2).
3. Members with lag: the listener retries a failed audit insert without limit (backoff capped at 60 seconds). Check PostgreSQL reachability, the `open_finance.event_dlt_audit` table and the Hikari pool metrics.
4. If the backlog will not clear before the oldest DLT record reaches the retention, hold the DLT at 30 days with the release override `strimziTopics.topics.paymentExecutionDlt.retentionMs=2592000000` (deployment guide § 11.1, phase 1; never by disabling `strimziTopics`) and record the change. Never delete or skip DLT records, and never move the audit group's offsets past records without an audit row.
5. When the lag is 0, confirm with the dead-letter evidence query (Reconciliation) that the records of the incident window have audit rows, then triage them (DLT Triage). A repeat arrival has no row of its own: look it up by `event_id` (DLT Triage step 1).

## Reconciliation

Successful command processing evidence:

```sql
SELECT consumer_group, date_trunc('hour', received_at) AS hour, count(*) AS committed_events
FROM open_finance.event_inbox
WHERE received_at >= :from AND received_at < :to
GROUP BY consumer_group, date_trunc('hour', received_at)
ORDER BY hour;
```

Dead-letter evidence:

```sql
SELECT event_id, consumer_group, original_topic, original_partition,
       original_offset, exception_type, traceparent, observed_at
FROM open_finance.event_dlt_audit
WHERE observed_at >= :from AND observed_at < :to
ORDER BY observed_at;
```

Provider event evidence:

```sql
SELECT id, contract_name, contract_version, aggregate_type,
       correlation_id, traceparent, occurred_at
FROM open_finance.event_outbox
WHERE occurred_at >= :from AND occurred_at < :to
ORDER BY occurred_at, id;
```

Do not compare the three row counts as if they represented the same event population. Reconciliation joins require a defined event lineage and consumer contract. Kafka offset evidence and DLT state must be included before declaring a gap or a duplicate. The dead-letter rows are one per event id and consumer group, dated at the first DLT arrival: a replayed command that dead-letters again adds no row, so the DLT can hold more records than there are audit rows (DLT Triage step 1).

## Production Controls

- The local receiver forwards notifications to Loki through Alloy for drill evidence; query `{service_name="alertmanager", source="alert-notification"}` for the alert and incident timeline. Production replaces it with the approved on-call integration whose secret comes from the platform secret store.
- Run Grafana, Prometheus, Tempo, Loki, and Alertmanager behind SSO, RBAC, TLS, encrypted storage, immutable retention, and access auditing.
- The local Alloy container reads the Docker socket and is for developer use only. Production collectors must use restricted service accounts and platform-native discovery.
- Keep telemetry in a separate security zone from statutory audit storage. Access to one must not imply access to the other.
- Apply deletion holds, legal retention, tenant isolation, and regional residency independently to logs, traces, metrics, and audit records.
- Export OTLP traces, Loki logs and Prometheus remote-write only to approved in-region backends. Container logs go to stdout only: the provider writes no log file (`OPF_LOG_FILE=""`), and the platform-native collector ships stdout (deployment guide § 5).
