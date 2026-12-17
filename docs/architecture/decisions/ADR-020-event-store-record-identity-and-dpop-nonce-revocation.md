# ADR-020: Event Store Real Aggregate Record Identity & User-Scoped DPoP Nonce Revocation

## Status
Accepted (2026-12-16, ELMS-20)

## Context
1. `JpaEventStore.EventEntity.extractAggregateId(DomainEvent)` previously returned `event.getEventId()` as a placeholder, causing `domain_events.aggregate_id` to store ephemeral event IDs instead of real domain record identifiers.
2. `DPoPNonceStoreAdapter.invalidateNoncesForUser(String)` previously logged "not implemented" because nonces lacked a user-to-nonce index.

## Decision
1. **Event Store Record Identity & Bounded Legacy Migration (`shared-kernel` + `shared-infrastructure`):**
   - `DomainEvent` adds default `getAggregateId()` (null by default).
   - `JpaEventStore.EventEntity` prioritizes owning-aggregate ID prefixes inferred from `eventType` (e.g., `LoanDisbursedEvent` -> `getLoanId()` / `loanId`) and domain entity IDs ahead of actor `customerId` in both `resolveAggregateId()` and `resolveLegacyRecordId()`, failing closed with `IllegalArgumentException` if absent or blank.
   - `JpaEventStore.migrateLegacyAggregateIds(int maxBatchSize)` backfills legacy placeholder rows (`aggregate_id = event_id`) in bounded batches (capped at 500 rows per call) via JSON payload field extraction or deserialization fallback.
   - `shared-infrastructure/build.gradle` applies `banking-spring-conventions` alone, pins `org.bouncycastle:bcprov-jdk18on:1.87` / `bcpkix-jdk18on:1.87` / `bcutil-jdk18on:1.87` (`>= 1.85`, resolving `GHSA-9pwp-9qqc-pr26` Critical and `GHSA-qp49-qgx5-5m26` High against `spring-cloud-starter`'s `1.81.1` transitive), and enables compilation and tests for `EventStore` and `JpaEventStore` under bounded 3g-runner fork/heap caps (`maxParallelForks = 1`, `maxHeapSize = '512m'`), avoiding uncached NVD API `dependencyCheckAnalyze` (`nvd.delay = 16000`) 60-minute CI timeouts while repo-wide CVE scanning remains enforced by `OSS Vulnerability Scan (Trivy)` and `Dependency Review`.
2. **User-Scoped DPoP Nonce Revocation (`amanahfi-platform`):**
   - `DPoPNonceStore` adds `generateNonceForUser(String)` and `associateNonceWithUser(String, String)`.
   - `DPoPNonceStoreAdapter` maintains bounded per-user indexes (`userNonces` `ConcurrentHashMap` in-memory + `dpop:user:nonces:<userId>` Redis set with TTL), rolling back `redis.delete(dpop:nonce:<nonce>)` and failing closed if writing `dpop:user:nonces:<userId>` fails, so `invalidateNoncesForUser(userId)` revokes all active nonces for that user in `O(k)` without `KEYS *` scans or touching other users' nonces, and wires `isTokenIdUsed(tokenId)` to check Redis before falling back to in-memory storage.
   - `DPoPValidationService.generateDPoPNonce()` binds issued nonces to the authenticated non-anonymous `SecurityContextHolder` subject (failing closed with `DPoPValidationException` when unauthenticated), and exposes `generateDPoPNonce(String userId)` and `revokeDPoPNoncesForUser(String userId)`.

## Consequences
- Event stream queries by `aggregateId` index real domain entities cleanly without full table scans.
- User logout/session revocation invalidates only that user's DPoP nonces deterministically.
