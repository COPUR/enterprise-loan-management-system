# Remediation Traceability: Review of Commit ffe83796

| Item | Value |
|---|---|
| Status | Draft for doc-owner, Compliance and ARB review. This document records traceability. It does not approve anything. |
| Baseline | `ffe83796` feat(open-finance): productionize event-driven provider services |
| Remediation tip | `199aa378` on local branch `remediation/integration` (not pushed). The branch holds 83 non-merge commits and 5 merge commits in `ffe83796..199aa378`, changing 285 files (+25,650 / -1,331 lines). |
| Prepared | 2026-09-29, business-architect role (AI-assisted), from the commit history, the remediation design and plan records, the implementation logs, the cluster and integration review records, and the final verification record |
| Durable record | The working records (design, plans, logs, reviews) are not committed. The durable record is this document plus the commit messages, which carry `Requirements:` and `Findings:` lines. |

## Conventions

| Short form | Meaning |
|---|---|
| HLD | `docs/architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md`. "HLD ADR-00n" means the ADRs inside HLD § 25, not the repository ADR files. |
| DDD | `docs/architecture/OPEN_FINANCE_DDD_EVENTING_PRINCIPLES.md` |
| DEPLOY | `docs/operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md` |
| RUNBOOK | `docs/operations/OPEN_FINANCE_OBSERVABILITY_RUNBOOK.md` |
| PIS HLD / PI HLD / CMS HLD / AIS HLD | `docs/architecture/open-finance/capabilities/hld/payment-initiation-service-hld.md`, `payments-initiation-hld.md`, `consent-management-system-hld.md`, `account-information-service-hld.md` |
| GUARDRAILS / CHECKLIST | `docs/architecture/open-finance/capabilities/hld/open-finance-guardrails-standards-catalog.md`, `hexagonal-hld-compliance-checklist.md` |
| IMPL PLAN | `docs/enterprisearchitecture/implementation-development/OPEN_FINANCE_IMPLEMENTATION_PLAN.md` |
| DISCOVERY | `docs/architecture/OPEN_FINANCE_MICROSERVICE_DECOMPOSITION_DISCOVERY.md` |
| ADR-015 | `docs/architecture/decisions/ADR-015-open-finance-bounded-context-eventing-deployment.md` |
| ADR-004 / ADR-006 / ADR-007 | `docs/architecture/adr/ADR-004-oauth21-authentication.md`, `ADR-006-zero-trust-security.md`, `ADR-007-open-finance-source-of-truth.md` |
| ADR-012 (OF) / ADR-012 (ICF) / ADR-013 | `docs/adr/ADR-012-open-finance-integration.md`, `docs/architecture/decisions/ADR-012-international-compliance-framework.md`, `docs/architecture/decisions/ADR-013-non-functional-requirements-architecture.md` |
| Test suites (docs) | `docs/architecture/open-finance/capabilities/test-suites/*.md`, cited by test-case id (TC-...) |
| k8s gate / obs gate / services gate | `scripts/verify-open-finance-k8s-ocp.sh`, `scripts/verify-open-finance-observability.sh`, `scripts/verify-open-finance-services.sh`. Gate assertion labels `D1`..`D12` refer to the cluster D sub-findings D1..D12 (Appendix A), not to change ids D-01..D-17. |
| SMT module | `integration-context/kafka-connect-open-finance-smt` (suites `test`, `connectorChainTest`, `connectRuntimeTest`) |
| Provider module | `open-finance-context/open-finance-infrastructure` (suites `test`, `integrationTest`, `architectureTest`) |
| Consent service | `services/openfinance-consent-authorization-service` (suites `test`, `integrationTest`) |
| UAE-Cnn | UAE constraint applied in the design (section 6) |
| XD-nn | Binding cross-cluster decision (section 4) |
| Status | `fixed`, `partially fixed`, `deferred` or `refuted`. A reason is always given. |

## 1. Scope and Method

Scope: the 37 findings of the review of `ffe83796` (Appendix A lists them with their cluster sub-findings). The remediation is bound to the repository design and requirements documents, with a UAE regulatory lens. Where the documents are silent or conflict, the gap is recorded in section 5.4 rather than filled silently.

| Stage | What was done | Output and counts |
|---|---|---|
| 1. Review | Review of `ffe83796` | 37 findings (R-DEPLOY-1..8, R-SEC-1..5, R-COR-1..12, R-DATA-1..5, R-OPS-1..5, R-CACHE-1, R-REPO-1) |
| 2. Doc-bound design with UAE lens | The findings were split into five ownership clusters: A eventing pipeline, B payment core, C consent service, D deploy/ops, E AIS read-cache. Each cluster re-verified its sub-findings against the code and cited requirements per change. A separate UAE lens produced constraints UAE-C01..C39. | Sub-findings (confirmed / partially confirmed / refuted): A 6/3/0, B 12/2/2, C 7/1/0, D 10/2/0, E 4/0/1. UAE constraints: 35 backed by repo docs, 2 by external standards, 2 by external UAE regulatory knowledge. |
| 3. Adversarial challenge | A critique pass per cluster accepted or amended each proposed change, added missing changes, and flagged UAE-constraint and ownership violations | Verdicts (amend / accept): A 8/2, B 10/3, C 11/1, D 12/2, E 5/0. Missing changes added: A 11, B 7, C 10, D 10, E 10. UAE violations flagged: A 6, B 9, C 7, D 9, E 5. Ownership violations: 0. Result: 60 ordered changes and 24 binding cross-cluster decisions (XD-01..XD-24). |
| 4. TDD implementation in isolated worktrees | One git worktree per cluster. Each change was committed with red-then-green evidence recorded in the implementation log. | 60 planned changes implemented (A-01..A-11, B-01..B-12, C-P01..C-P13, D-00..D-17, E-01..E-06) plus review-fix commits. Cluster D recorded no implementation log; its record is the commit messages and the reviews. |
| 5. Per-cluster adversarial review | Independent reviewers re-ran the gates and used mutation and red checks | A pass (0 blocking). B fail, then pass after 3 blocking items were fixed. C pass. D fail with 2 blocking items (fixed in `369bf9e2`, `482a19e9`; confirmed closed during integration verification). E fail, then pass after 2 blocking items were fixed. |
| 6. Integration and verification with Docker | Clusters merged in the order A, B, C, E, D. Three integration reviews (D regression, cross-cluster contracts, security) and a second round found 10 more defects, all fixed (section 2.1). Final verification ran every suite with Docker available and required 0 skipped tests. | 2,116 unique test cases across 614 JUnit XML suites: 0 skipped, 0 failed, 0 errors. All gate scripts exit 0 (section 8). |

Limits of the method:
- This document quotes the final verification record. Its author re-ran only the k8s gate at `199aa378` (exit 0; section 8.2).
- Red checks come from implementer and reviewer logs. They were not re-executed in the final verification.
- Nothing was verified on a real Kubernetes or OpenShift cluster, or against a Strimzi SASL_SSL broker (section 8.4).

## 2. Traceability Matrix

One row per original finding. Commit SHAs are on `remediation/integration`.

| Finding | Requirement(s) | Change id(s) | Commit(s) | Test(s) / gate(s) proving it | Status and reason |
|---|---|---|---|---|---|
| **R-DEPLOY-1** V3 DLT-audit migration never committed; compose bind-mounts the missing file | DEPLOY § 8 step 1; RUNBOOK § DLT Triage, § Reconciliation; HLD § 14.2, § 21.4; UAE-C19; XD-10 | B-01, D-15, D-15-R2-01 | `19b16add`, `6cd12d82`, `966376be`, `3215882d` | `OpenFinanceMigrationCatalogTest#shouldShipContiguousVersionedMigrations`; `JdbcDltAuditTrailIntegrationTest` (Testcontainers PostgreSQL + Flyway); services gate `.gitignore` migration probes; obs gate D12 "flyway scope probe" (one-shot applies V1-V3, rerun 0, provider 0); `docker compose ... config -q` on both compose files | **fixed**. V3 is tracked, and the `.gitignore` version globs keep future V1-V99 tracked. Compose applies migrations with a one-shot Flyway service scoped to schema `open_finance`. |
| **R-DEPLOY-2** Privacy SMT has no predicate; heartbeat and transaction-metadata records fail the task | HLD § 3 principle 4, § 11.4, § 2.2, § 12.2 (silent on control topics); UAE-C01, C02; XD-04 | A-04, A-09, D-13 | `5affb022`, `40cd32bf`, `abebc324` | `ConnectorConfigContractTest#privacyTransformIsGatedByNegatedDebeziumControlPredicate` and `#transactionMetadataIsDisabledAndHeartbeatTopicIsGoverned` (3 definitions); `PaymentOutboxConnectorChainTest#heartbeatRecordsBypassPrivacyAndReachHeartbeatTopic`; `ConsentOutboxConnectorChainTest#heartbeatRecordsBypassPrivacy`; guards `#unroutedRecordsWithoutClassificationFailClosed`; `connectRuntimeTest` registers the definitions on the real Connect image | **fixed**. The privacy SMT skips only the connector's own heartbeat topic (negated `isDebeziumControl` predicate). Transaction metadata is off. Every other record still fails closed. |
| **R-DEPLOY-3** Poison outbox row stalls the slot; WAL growth; slot WAL metric not emitted; Debezium lag alert dead | HLD § 3.1 (bounded WAL), § 11.2, § 14.2, § 19.2, § 21.1, § 21.3, HLD ADR-002; DEPLOY § 2, § 11; RUNBOOK § WAL Retention, § Debezium Lag; UAE-C03, C04; XD-07 | A-07, D-11, D-12, D-13, X-04 | `8ebede76`, `a99cd79b`, `3f4fc7c9`, `abebc324`, `b142d20e` | `OpenFinanceContractPiiTransformTest#shouldDropOnlyApprovedQuarantinedEventAtItsLsn`, `#shouldNotDropSameEventIdAtDifferentLsn`, `#shouldRejectInvalidQuarantineEntries` (12 cases); obs gate: promtool check (16 rules) and promtool test, postgres_exporter replication-slot scrape, Connect JMX exporter scrape, Alertmanager inhibition probe | **fixed**, with residuals. A poison row still stops the task, by design (HLD § 11.2). Recovery is a governed `(eventId, LSN, approvalRef)` quarantine. WAL metrics and alerts cover both slots, and JMX is scraped on the pod loopback. Residuals: `max_slot_wal_keep_size` is a documented platform prerequisite that the chart does not enforce; the quarantine counter (`quarantined-records-total`, KIP-877 PluginMetrics) is not exported by the JMX rules. |
| **R-DEPLOY-4** Connect producers use plaintext against the SASL_SSL listener | HLD § 5, § 18.1, § 18.2, § 20; DDD § 7 items 1, 6; DEPLOY § 5; UAE-C34; XD-05 | D-01, A-06, D-02 | `39bf147d`, `4947176b`, `0ad352fc` | k8s gate D1 (worker, producer, consumer and admin clients secured); `ConnectorConfigContractTest#connectorConfigsCarryNoClientOverrides`; obs gate D9 (local workers enforce the same override policy) | **fixed** at render and config level. Security and HLD § 20 producer settings are worker-level, with override policy `None`. A live SASL_SSL run against Strimzi is unverified. |
| **R-DEPLOY-5** Registration Job blocked by the chart's own Connect NetworkPolicy | DEPLOY § 8 step 5; DDD § 7 item 7; HLD § 3 principle 10, § 18.4, § 19.1; UAE-C35; XD-19 | D-03 | `b5749bae`, `741a5ee6` | k8s gate D2 (the Job has its own label and NetworkPolicy: egress to Connect 8083 and DNS only, no ingress); `helm lint` | **fixed** at render level. The Helm hook on a live cluster is unverified. |
| **R-DEPLOY-6** OpenShift DNS (openshift-dns:5353) blocked; user-workload monitoring cannot scrape | DEPLOY § 2, § 7; ADR-015 § Consequences; DDD § 8 item 8; UAE-C36 | D-04, D-09, X-05 | `fd90743c`, `369bf9e2`, `482a19e9`, `5b1cde58` | k8s gate D3 (DNS to kube-system and openshift-dns on 53/5353; monitoring peers include openshift-user-workload-monitoring; empty or null peer lists rejected by schema and template); D9 "OpenShift ServiceMonitors" | **fixed** at render level. `getent` under the policy and user-workload target visibility on OpenShift are unverified. |
| **R-DEPLOY-7** SMT image `USER kafka` (non-numeric) with runAsNonRoot gives CreateContainerConfigError | DDD § 8 items 2-3; HLD § 28; ADR-015 § Consequences; DEPLOY § 7; UAE-C14; XD-20 | A-10, D-05 | `f9b77974`, `f10056c5` | `ConnectImageContractTest#connectImageDeclaresNumericNonRootUser`, `#pluginDirectoryIsGroupZeroReadable`; k8s gate D4 (no fixed UID, tooling image) and D12 (numeric USER); services gate renders (no runAsUser or fsGroup) | **fixed**. The image uses `USER 1001` with group-0 permissions, and no manifest pins a UID. The Connect worker starting under an arbitrary UID on restricted-v2 is unverified on a cluster. |
| **R-DEPLOY-8** Payment event LocalDate/Instant serialized as non-strings, against payment-submitted-v1 | `contracts/events/open-finance/payment-submitted-v1.schema.json`; HLD § 7.2, § 10.2, § 10.3, § 11.2; UAE-C07; XD-01, XD-23 | B-02, A-03, D-13 | `bd0f7b51`, `8286c706`, `abebc324` | `TransactionalOutboxPaymentEventAdapterTest#shouldBuildContractPayloadWithIsoStringsAndPlainAmount`, `#shouldSerializeAsContractJsonUnderHibernateDefaultMapper`, `#shouldMatchContractCandidateFixtureFieldNamesAndTypes`; `PaymentInitiationDurableModeIntegrationTest` (`jsonb_typeof(occurredAt)=string`); `PaymentOutboxConnectorChainTest#jackson2DefaultTemporalRepresentationFailsClosed`; DEPLOY § 11.2 precondition query for legacy rows | **fixed**. Latent: the fixture-parity test uses `assumeTrue`, so it would skip rather than fail if the fixture moved (section 8.4). |
| **R-SEC-1** Consent service `anyRequest().permitAll()`; `/oauth2/authorize` accepts any client_id and redirect_uri; actuator metrics public | ADR-006 principles 1-2; CMS HLD § 1, § 2 FR4/FR5, § 4; ADR-007 § Guardrails; GUARDRAILS § 2.A; IMPL PLAN Wave 0; HLD § 5, § 21.5; RUNBOOK § Production Controls; UAE-C25, C26, C33; XD-14, XD-15 | C-P02, C-P03, C-P04, C-P05, D-08, D-09, X-05, X-06 | `8790e826`, `968e2d11`, `0cb9edb5`, `6f818e69`, `120fa9b7`, `6ffe174f`, `482a19e9`, `5b1cde58`, `bcabba8d` | `ConsentApiSecurityIntegrationTest` (15 tests: no token, forged token, plain Bearer, DPoP key/htm/htu mismatch, wrong audience or issuer, RS256/HS256/none, missing scope); `EmbeddedAuthorizationServerDisabledTest`; `AuthorizationCodePkceServiceTest#rejectsUnregisteredClient`, `#rejectsRedirectUriNotExactlyRegistered`; `ActuatorExposurePostgresIntegrationTest` (5); k8s gate D8 "public paths only", D9 consent, D10 services identity egress | **fixed** for the finding as stated. The chain denies by default and requires DPoP-bound JWTs. The embedded AS is off by default and has a client registry. Actuator runs on management port 8081. Only `/open-finance/` is routed. Production approval depends on ARB exceptions XD-24 (a) and (c), which are not approved (section 7). Full FAPI 2.0 parity (PAR, private_key_jwt) is delegated to Keycloak. |
| **R-SEC-2** Production can start with the repo-committed JWT key and internal credentials; H2 default | DDD § 7 item 2; HLD § 18.3; DEPLOY § 4, § 13; IMPL PLAN § Universal Task List (Data parity); DISCOVERY § 2; UAE-C31 | C-P01, D-09, C-P13 | `f2513361`, `6ffe174f`, `32f4efca` | `SecurityConfigurationGuardTest` (`#failsWhenSecretsUnset`, `#failsClosedWhenBaseConfigurationRunsWithoutExternalValues`, `#failsOnPlaceholderLiteralAndRuntimeManagedValues`, 61 cases); bootJar content check (no `BOOT-INF/lib/h2-`) | **fixed**. Residual: the guard accepts the committed example values (`example-lfi`, `identity.example.com`, `example-consent-portal`, `urn:example.com:acr:sca`), so a deployment that forgets to override them starts (section 7, P-05). |
| **R-SEC-3** X-Tenant-ID copied unvalidated into the outbox tenant | HLD § 3 principle 5, § 10.1, § 11.4, § 21.2; ADR-006 principle 1; UAE-C15, C16; XD-08 | B-06, D-10, C-P06 | `6935ce89`, `e894ce31`, `9be92913`, `aefe6aaf`, `1fbbd566` | `TenantBindingTest` (20 cases); `OpenFinanceEventContextFilterTest#shouldNeverPromoteClientSuppliedTenantHeader`, `#shouldRejectMismatchedTenantWith403WithoutInvokingChain`; `PaymentInitiationDurableModeIntegrationTest$JdbcMode/$JpaMode` (MDC tenantId=`attacker` gives `event_outbox.tenant_id=tenant-it`); k8s gate D10 "defaults fail closed" (tenant required) | **fixed** for the tenant. The tenant comes from deployment configuration, and a mismatch returns 403 before any mutation. Related and not fixed: `tppId` is still read from the unauthenticated `x-fapi-financial-id` header, and GET `/payments/{id}` has no ownership check (section 7, P-11). |
| **R-SEC-4** Revoked consent does not stop outstanding authorization codes | CMS HLD § 2 FR3, § 1 (Distributed Principle); DDD § 3 rule 7; HLD § 11.4; UAE-C27 | C-P08 | `91b5628f` | `AuthorizationCodePkceServiceTest#exchangeFailsWhenConsentRevokedAfterCodeIssued`; `ConsentDurabilityPostgresIntegrationTest#revokedConsentBlocksOutstandingAuthorizationCode`, `#exchangeBlocksWhileRevokeUncommittedThenFails` | **fixed**, with an equivalent mechanism: exchange re-checks the consent under `FOR SHARE`, instead of the bulk invalidation UAE-C27 describes (one aggregate per transaction, DDD § 3 rule 7). Revocation does not reach Keycloak-issued tokens; that is outside this finding. |
| **R-SEC-5** Kafka Connect REST unauthenticated and open to the namespace; env config provider and client overrides allow secret exfiltration | DDD § 7 items 2, 7; HLD § 5, § 11.3, § 11.5, § 18.2, § 18.3; ADR-015 § Compliance; UAE-C10, C35; XD-05, XD-19, XD-24(b) | D-02, A-06, D-03, X-03, SEC-01 | `0ad352fc`, `4947176b`, `b5749bae`, `dca9cd87`, `2b8cefdd` | k8s gate D9 (REST ingress only from the registration and worker pods; JMX 9998 never admitted); `ConnectorConfigContractTest#configProviderAllowlistAdmitsExactlyTheReferencedVariables`, `#debeziumTaskLogMasksEverySettingThatReferencesASecret`; `TaskConfigurationLogMaskingChainTest`; `ConnectWorkerLogMaskingRuntimeTest` (`connectRuntimeTest`, real Connect image, 3/3) | **partially fixed**. Namespace-wide access, client overrides and the unrestricted env provider are closed, and the salt leak into task logs found during integration (SEC-01) is closed. REST still has no TLS and no authentication: that is accepted risk XD-24(b), not approved. Environments where a task started before `2b8cefdd` logged the salt; the purge and rotation decision is open (section 7, P-06). |
| **R-COR-1** Reusing an expired idempotency key reserves funds, then returns 500 (permanent UNIQUE) | PIS HLD § 2 FR5, § 3, § 5; PI HLD § 2 FR2; HLD § 7.1, § 15.3, § 17; payments-test-suite TC-PIS-004, TC-PIS-005; UAE-C17; XD-11 | B-03, B-05 | `36017181`, `97cb2010`, `e82e0b21`, `dc761976`, `e5331487` | `PaymentSettingsTest#shouldRejectWindowShorterThan24Hours`; `JdbcPaymentIdempotencyAdapterTest#shouldReturnExpiredBindingSoReplayOrConflictIsDeterministic`; `JdbcPaymentTransactionAdapterTest#shouldTranslateDuplicateIdempotencyKeyToConflict`; `PaymentInitiationDurableModeIntegrationTest$JdbcMode/$JpaMode#shouldRefuseResubmissionWhenTheBindingRowIsMissingAndKeepTheCommittedHold`; `PaymentIdempotencyBindingIntegrationTest` | **fixed**. The `(tpp_id, idempotency_key)` binding is permanent: the same payload replays, a different or unknown payload gets 409, and there is never a 500. `expires_at` is a retention floor of at least 24h. No V4 migration. |
| **R-COR-2** Funds reservation is in-memory, non-transactional and per-pod | IMPL PLAN § Universal Task List (Data parity); PIS HLD § 1, § 2 FR3; PI HLD § 2 FR4; GUARDRAILS § 2.D; DDD § 5; ADR-012 (OF) § Decision 6; `docs/architecture/adr/ADR-003-saga-pattern.md`; UAE-C18; XD-12 | B-05, D-10 | `dc761976`, `e5331487`, `aefe6aaf` | `PaymentInitiationServiceTest` (`#shouldReserveWithTppScopedIdempotencyReference`, `#shouldReleaseReservationWhenPersistenceFailsAfterReserve`, `#shouldNotReleaseAnEarlierAttemptsHoldWhenTheResubmissionConflicts`, `#shouldNotReleaseWhenReserveThrows`); `MeteredFundsReservationAdapterTest`; `FundsReservationConfigurationTest`; k8s gate D10 "funds mode" (`simulator` rejected when global.environment is production, prod or prd) | **partially fixed**. The in-memory adapter is no longer active in durable modes, and startup fails without an explicit mode. The production posture is `unavailable`: immediate payments get 503. No authoritative core-banking adapter exists, because no reserve/release API is documented (section 7, P-04). |
| **R-COR-3** Outbox `@Retryable` inside a MANDATORY transaction cannot succeed | DDD § 4; HLD § 8; GUARDRAILS § 2.F (reading inferred); UAE-C23 | B-08 | `e1aa66aa` | `PaymentInitiationArchitectureTest#mandatoryTransactionParticipantsMustNotRetryInsideCallerTransaction` (architectureTest, 7 rules); `TransactionalOutboxPaymentEventAdapterIntegrationTest` | **fixed**. The retry was removed, and an ArchUnit rule forbids it from returning. |
| **R-COR-4** Malformed Kafka messages bypass the DLT audit (same deserializer on the DLT); the test passes for the wrong reason | HLD § 14.1, § 14.2, § 21.1, § 21.3, § 23.2; RUNBOOK § DLT Triage; DEPLOY § 9, § 11.1; UAE-C19; XD-13 | B-07, B-01, X-01, X-02, D-10 | `ca458e97`, `19b16add`, `c39e2096`, `0c912c3d`, `aefe6aaf` | `PaymentExecutionDltAuditListenerTest` (malformed bytes, id header, JSON eventId, redelivery, plain-recoverer fallback); `PaymentExecutionRetryRoutingIntegrationTest` (a real dead-lettered record on an in-JVM KRaft broker); `JdbcDltAuditTrailIntegrationTest`; obs gate XD-06 (DLT header names in DEPLOY § 11.1, and the header constants checked by reflection against the spring-kafka jar in the bootJar); XD-13 "DLT audit principal" | **fixed**. A byte-level listener with its own group writes one audit row per DLT record. Accepted gap: the audit consumer uses the provider credential, so the HLD § 14.2 separation is not met (section 7, P-07). There is no lag alert for the audit group (section 8.5). |
| **R-COR-5** Redis idempotency cache written before commit; no TPP/key verification; ambiguous keys | HLD § 6.5, § 7.1, § 8, § 15.2, § 15.3; DDD § 8 item 5; UAE-C22 | B-04 | `001f8988` | `IdempotencyScopeTest` (4); `RedisBackedPaymentIdempotencyAdapterTest` (`#shouldDeferCacheWriteUntilAfterCommit`, `#shouldNotCacheWhenTransactionRollsBack`, `#shouldTreatCachedRecordForAnotherScopeAsMissAndEvict`, `#shouldDeriveDistinctKeysForAmbiguousColonSplits`, `#shouldUseVersionedHashedKeyWithoutRawIdentifiers`); `IdempotencyLockMixedVersionRaceIntegrationTest` | **fixed**. The TPP scope is only as strong as the `tppId` source (see R-SEC-3). |
| **R-COR-6** `mode=jdbc` cannot start (no PaymentEventPort bean) | HLD § 13, § 24 steps 2-3; DDD § 4; UAE-C21 | B-09 | `f02c862a` | `DurablePersistenceModeWiringTest` (`#jdbcModeWiresOutboxInboxAndDltAudit`, `#memoryModeKeepsNoOpPublisherAndNoInbox`, `#consumerEnabledInMemoryModeFailsFastWithExplicitMessage`); `PaymentInitiationDurableModeIntegrationTest$JdbcMode` | **fixed** |
| **R-COR-7** Non-retryable domain exceptions retried for 16 minutes; `updatedAt` uses the command time | HLD § 12.4, § 14.1, § 17; ADR-013 § 2; CHECKLIST § 3; UAE-C20 | B-10 | `b0e9a94a` | `PaymentTransactionTest#shouldRejectExecutionOfPendingOrRejectedWithDomainException`; `PaymentExecutionServiceTest#shouldStampCompletionWithExecutionClockNotCommandTime`, `#shouldPropagateBusinessRejectionForNonExecutablePayment`; `PaymentExecutionCommandListenerTest#shouldSendNonExecutablePaymentsDirectlyToDlt` | **fixed**. The persisted rejected outcome is the DLT audit row; a dedicated rejection fact would need a new contract (doc gap G-07). |
| **R-COR-8** Idempotency FK relies on outbox flush order; no jpa-mode submitPayment test | HLD § 3.1, § 8, § 23.2; GUARDRAILS § 2.C; DDD § 10; UAE-C23 | B-11, B-03 | `037b20fb`, `36017181` | `JpaPaymentTransactionAdapterTest#shouldFlushSoLaterJdbcStatementsSeeTheRow`; `TransactionalOutboxPaymentEventAdapterIntegrationTest#shouldExposeSavedAggregateToJdbcIdempotencyInsertWithoutOutboxFlush`, `#shouldHandleExistsByIdSkipPath`; `PaymentInitiationDurableModeIntegrationTest$JpaMode` | **fixed** (explicit `saveAndFlush`) |
| **R-COR-9** Consent read paths write the expiry (optimistic-lock 500s); non-deterministic EXPIRED event id | CMS HLD § 1 (Distributed Principle, Components #6), § 2 FR3, § 3 (Auditability); HLD § 7.2; DDD § 3 rules 6-8, § 4; audit-liability-compliance-test-suite TC-AUD-004; UAE-C28; XD-16 | C-P07, C-P09 | `3e325ce7`, `a941bde8`, `c0a0ca4a` | `ConsentTest#statusAtIsPureAndDerivesExpired`, `#expireIfDueTransitionsOnlyOnce`; `ConsentLifecycleEventTest#expiredEventIdIsIndependentOfObservationTime`; `ConsentManagementServiceTest#getConsentDoesNotPersistOrPublishExpiry`; `ConsentExpiryServiceTest`; `ConsentExpirySchedulerTest`; `ConsentDurabilityPostgresIntegrationTest` | **fixed**. Reads are pure. An idempotent `FOR UPDATE SKIP LOCKED` sweep persists EXPIRED. The event id derives from `consentId:EXPIRED:expiresAt`, with `occurredAt = expiresAt`. |
| **R-COR-10** Consent outbox tenant and correlation never set (MDC empty) | HLD § 3 principle 5, § 10.1, § 21.2, HLD ADR-008; DDD § 2.2; CHECKLIST § 4; CMS HLD § 4; UAE-C15, C16, C29; XD-08 | C-P06, C-P11, D-09 | `1fbbd566`, `15956b28`, `de602a07`, `6ffe174f` | `OpenFinanceEventContextFilterTest` (consent, 13 tests); `OutboxEventMetadataProviderTest#usesFilterMdcKeys`; `ConsentApiPostgresIntegrationTest#fullLifecycleWithRealSecurityAndOutbox` (`correlation_id` = interaction id; `tenant_id` = configured tenant) | **fixed**. Residual: consent service logs do not print the MDC keys (no structured logging configuration), so correlated logging holds only for the provider (section 8.5). |
| **R-COR-11** No request size or format validation (500 on long input; code_challenge not S256-validated) | common-security-nfr-test-suite TC-SEC-002; caap-authentication-redirection-test-suite TC-CAAP-010; CHECKLIST § 3; CMS HLD § 4; GUARDRAILS § 2.B; RFC 7636 § 4.1-4.2 (external standard); UAE-C30 | C-P10 | `3b40d5ae` | `CreateConsentCommandTest`; `AuthorizeWithPkceCommandTest` (43-char base64url challenge, absolute https redirect_uri, malformed verifier gives `invalid_grant`); `ConsentTest#revokeRejectsReasonLongerThan500` | **fixed**. Deferred: burning the code after a failed exchange, because the embedded AS is off by default (doc gap G-22). |
| **R-COR-12** Consent tests disable DB and security; the Postgres proof is silently skipped without Docker | IMPL PLAN § Next Implementation Queue Wave 0; HLD § 23.1, § 23.2; DDD § 10; DISCOVERY § 8; ADR-015 § Decision 8; UAE-C32; XD-17 | C-P11, C-P12, C-P03 | `15956b28`, `de602a07`, `f75764d3`, `968e2d11` | Consent `integrationTest` (postgres tag): `ConsentDurabilityPostgresIntegrationTest` 13, `ConsentApiPostgresIntegrationTest` 5, `ActuatorExposurePostgresIntegrationTest` 5, which is 23 run and 0 skipped; `check` depends on `integrationTest`; JaCoCo LINE and BRANCH >= 0.85; `ConsentAuthorizationOpenApiContractTest` (4); `TransactionalBoundaryContractTest` | **fixed**. API tests run through the real security filter chain and real JPA and outbox wiring. |
| **R-DATA-1** Amount precision lost through double in Debezium `expand.json.payload` and the SMT | HLD § 7.1 (NUMERIC(19,4) authoritative), § 9, § 10.2, § 11.3, § 17; DDD § 7 item 5; UAE-C05, C06; XD-01 | A-02, A-03, B-02 | `fa119a5c`, `8286c706`, `bd0f7b51` | `OpenFinanceJsonTest#shouldRoundTripDecimalLiteralsExactly`, `#shouldWriteExactDecimalNodesInPlainNotation`; `OpenFinanceContractPiiTransformTest#shouldPreserveExactAmountTextThroughContractTransform`; `PaymentOutboxConnectorChainTest#realisticPaymentCandidateIsPublishedAsExactWireContract` (`123456789012345.6789` and `100.10`, local JSON and rendered Helm definition) | **fixed**. v1 keeps the amount as an exact JSON number. A string-amount v2 is deferred (section 7, P-10). |
| **R-DATA-2** SMT Struct rebuild breaks Decimal, Date and Timestamp logical types | HLD § 10.2, § 11.3; UAE-C05 | A-02 | `fa119a5c` | `OpenFinancePiiMaskingTest#shouldPreserveConnectLogicalTypesInStructPayloads`, `#shouldValidateStructLogicalTypesUsingJsonConverterRepresentation`, `#shouldFailClosedWhenStructTimestampMeetsDateTimeStringContract` | **fixed** |
| **R-DATA-3** RESTRICTED classification lacks account-reference masking; bundled schema drift | HLD § 3 principle 4, § 10.2, § 11.1, § 11.3, § 11.4, § 26; ADR-006 § 3 Data Protection; UAE-C08, C09; XD-02 | A-05, A-01 | `0c148ccb`, `836538c3` | `ConnectorConfigContractTest#restrictedPolicyIsAtLeastAsProtectiveAsConfidential`; `OpenFinancePiiMaskingTest#shouldMaskRawAccountReferencesForRestrictedPayments`; `EventContractSchemasTest#bundledSchemasAreIdenticalToCanonicalContracts`, `#paymentContractRequiresRedactedAccountReferences`, `#wireExamplesValidateAgainstCanonicalContract` | **fixed**. The classification policy is monotonic. `contracts/events/open-finance/` is the single contract authority, and the jar carries byte-identical copies. |
| **R-DATA-4** Topic script sets min.insync.replicas=1 with RF=3; retention drift; unused retry topic | HLD § 12.2, § 12.4, § 19.1, § 19.3, § 22.3; RUNBOOK § Kafka Replication, § Consumer Lag; UAE-C11, C12; XD-06 | A-09, B-10, D-13, X-01 | `40cd32bf`, `b0e9a94a`, `abebc324`, `c39e2096` | `TopicProvisioningContractTest` (`#scriptDerivesMinInsyncReplicasFromReplicationFactor`, `#scriptRejectsUndocumentedReplicationTopologies` 12 cases, `#scriptConvergesExistingTopicConfiguration`, `#scriptAndChartMatchHldTopicCatalogue`) | **partially fixed**. minISR is derived from RF, RF=2 is rejected, and retention matches HLD § 12.2 (DLT 14 d, gated by the DEPLOY § 11.1 audit precondition). `.retry.2h` is provisioned per HLD § 12.2 but still not consumed: the listener keeps two tiers until the payment-execution command carries an expiry (HLD § 12.4; doc gap G-05). |
| **R-DATA-5** Kafka message keys carry literal JSON quotes | HLD § 10.1, § 12.3; DDD § 6; UAE-C13; XD-03 | A-03, D-13 | `8286c706`, `abebc324` | `ConnectorConfigContractTest#convertersPinTheWireContract` (3 definitions); `PaymentOutboxConnectorChainTest` and `ConsentOutboxConnectorChainTest` (the key is the raw UTF-8 aggregate_id) | **fixed**. The key encoding change is visible to consumers; the cutover is in DEPLOY § 11.3. |
| **R-OPS-1** Provider `/tmp` emptyDir of 1Gi vs a 5GB logback cap leads to eviction | HLD § 21.5; RUNBOOK § Production Controls; DDD § 8 item 2; CHECKLIST § 7; UAE-C24; XD-09 | B-12, D-10 | `a335121d`, `5b61d1db`, `aefe6aaf` | `ProviderLoggingBudgetTest` (`#shouldResolveNoLogFileWithProfileDefaults`, `#shouldKeepTheOptInFileLogWithinTheEmptyDirBudget`); `ProviderLoggingContextTest` (3); gates assert `OPF_LOG_FILE=""` in chart and compose and a 512Mi `/tmp` | **fixed**. Logging is stdout-only by default. Residual: the Connect pod's ephemeral-storage budget equals its 2Gi limit (known exception, owner D). |
| **R-OPS-2** buildSrc Boot 4 BOM breaks amanahfi (`spring-boot-starter-aop`) and shared-infrastructure test dependencies | DEPLOY § 3, § 13; DISCOVERY § 8; `amanahfi-platform/settings.gradle` pluginManagement (Boot 3.3.6; in-repo evidence, otherwise doc-silent) | D-07 | `c214a36d` | Final verification step 1: `./gradlew --no-daemon test integrationTest --continue` configured and compiled every included module, exit 0 | **fixed**. amanahfi modules have no test sources (NO-SOURCE), so this is compile-level evidence only. |
| **R-OPS-3** Provider NetworkPolicy blocks external IdP JWKS egress, giving 401 | DDD § 7 item 1, § 8 item 8; DEPLOY § 5, § 13; ADR-004 § Decision; RUNBOOK § Production Controls; UAE-C36 | D-06, X-06/SEC-02 | `a7a6185d`, `bcabba8d` | k8s gate D10 (provider identity egress; defaults fail closed; `/0` rejected by schema and template; services identity egress rendered). The 23 D10 assertions were red before the services fix; guard mutants turn the gate red. | **fixed** in both charts, fail-closed. The real IdP namespace or CIDRs are a deployment prerequisite; the placeholder is `192.0.2.10/32` (section 7, P-05). |
| **R-OPS-4** Alertmanager local receiver drops all alerts | `docs/operations/ST-039_DRILL_B_EVENT_LAG_RUNBOOK.md` § Expected Results 1, § Evidence Requirements 2; HLD § 21.5; RUNBOOK § Production Controls | D-14, X-04 | `7d608f9d`, `b142d20e` | obs gate D11 (every local receiver delivers); `amtool check-config`; Alertmanager inhibition probe | **fixed** for the local stack (webhook to Loki through Alloy). The production receiver is supplied by the platform, per HLD § 21.5. The finding was only partially confirmed: alerts had stayed visible in the UI and API. |
| **R-OPS-5** Compose initdb migrations plus Flyway run twice | DEPLOY § 2, § 8 steps 1-2, § 12; HLD § 21.5, § 27; DDD § 2.1 (each context owns its schema); ADR-015 § Consequences and Rejected alternatives | D-15, D-15-R2-01 | `6cd12d82`, `966376be`, `3215882d` | obs gate D12 "flyway ordering" and "flyway scope probe" (control fails on a non-empty `public`, as designed; one-shot applies V1-V3; rerun and provider apply 0; no baseline row); `docker compose config -q` | **fixed**. Residual: the probe runs the provider bootJar's Flyway 11.14.1 engine. The official `flyway/flyway:11.14.1` image the compose file uses was not pulled or run. The all-environments Flyway scope decision is open (section 7, P-08). |
| **R-CACHE-1** AIS Redis cache deserialization failure returns 5xx instead of a cache miss | HLD § 3 principle 9, § 6.5, § 15.3, § 18.3, § 19.2, § 20, § 21.1, § 21.3, § 22.4, § 23.1, HLD ADR-007; ADR-015 § Decision 5; AIS HLD § 3; account-information TC-AIS-005, banking-metadata TC-META-005, corporate-treasury TC-TRSY-001; UAE-C39; XD-18 | E-01..E-06, D-17, X-05, E-R2-01 | `6342eabe`, `5539f299`, `f54e7420`, `28bdba5a`, `44c7647d`, `4bde3cfa`, `9942bc0f`, `13f84b14`, `2d35321d`, `5b1cde58`, `199aa378` | `RedisAisCacheAdapterTest`, `RedisMetadataCacheAdapterTest`, `RedisCorporateCacheAdapterTest` (malformed, null and legacy entries give a miss and eviction; no payload or key in logs; read, write and timeout fallback); `Redis*CacheFallbackTest`; `RedisCorporateTransactionEtagCacheTest`; `CorruptCacheEntryApiIntegrationTest` (API returns 200) in 3 services; `RealAdapterContainerIntegrationTest` (real Redis and Mongo, 3 per service, executed) | **fixed**. Latent: the container suites keep `@Testcontainers(disabledWithoutDocker = true)` and would skip on an agent without Docker (section 8.4). |
| **R-REPO-1** (baseline observation) The iCloud-synced checkout creates " 2" duplicate build files that break Flyway integration tests | none (environmental) | none | none | Final verification ran in a worktree under `/private/tmp`, outside iCloud sync, with 0 failures | **refuted as a code defect**: the cause is environmental. During implementation, iCloud sync also removed a worktree git index (index rebuilt with `git read-tree HEAD`). Recommendation: move the repository out of iCloud-synced folders. |

### 2.1 Defects Found During Remediation (Not in the Original Review)

| Id | Found by | Defect | Fix commit(s) | Proof | Status |
|---|---|---|---|---|---|
| B review: B-05 | B cluster review | Compensation could release a hold owned by another, already committed payment that shares the TPP-scoped reference | `e5331487` | `PaymentInitiationServiceTest#shouldNotReleaseAnEarlierAttemptsHoldWhenTheResubmissionConflicts`, `#shouldReleaseItsOwnNewHoldWhenAnotherWriterWinsTheBinding` | fixed |
| B review: B-03, B-06 | B cluster review | Planned durable-mode scenarios missing (lost binding row; tenant and correlation assertion) | `97cb2010`, `e82e0b21`, `9be92913` | `PaymentInitiationDurableModeIntegrationTest$JdbcMode/$JpaMode` | fixed |
| E review: E-06 | E cluster review | Container suites silently skipped on Docker Engine 29, and non-deterministic under load | `9942bc0f`, `13f84b14` | `RealAdapterContainerIntegrationTest` executed 3/3 per service | fixed (workaround: `docker-java.properties` `api.version=1.40`; remove once Testcontainers supports Engine 29) |
| D round 1: D-04, D-09 | D cluster review | An empty or null `monitoringNamespaces` rendered `from: []` or `from:` null, admitting every source | `369bf9e2`, `482a19e9` | k8s gate D3 and D9 negative renders, with and without schema validation; mutation of each guard turns the gate red | fixed; re-checked in final verification |
| D-15-R2-01 | Integration review (D) | The D-15 one-shot Flyway ran against the non-empty `public` schema of the shared `banking_system` database, so Connect and the local provider never started | `966376be`, `3215882d` | obs gate D12 flyway scope probe | fixed |
| X-01 | Integration review (contracts) | DEPLOY § 11.1 named `kafka_dlt-original-*` headers; the retry-topic recoverer writes `kafka_original-*` | `c39e2096` | obs gate XD-06 header names and constants probe | fixed |
| X-02 | Integration review (contracts) | DLT-audit ACL guidance granted READ to a principal the pod never uses | `0c912c3d` | obs gate XD-13 DLT audit principal | fixed (separation gap accepted; section 7, P-07) |
| X-03 | Integration review (contracts) | Consent connector had no `database.sslrootcert`; the allowlist admitted an unreferenced variable | `dca9cd87` | `ConnectorConfigContractTest#kubernetesDefinitionsCarryTheSameDatabaseConnectionAndTlsSettings`, `#configProviderAllowlistAdmitsExactlyTheReferencedVariables`; `FiniteRegexTest` | fixed (chart rendering of `OPF_CONSENT_DB_*` and the CA mount are still deferred) |
| X-04 | Integration review (contracts) | The consent-slot missing alert would page permanently and inhibit the provider-slot warning | `b142d20e` | promtool cases "consent connector not registered" and "metrics gap"; inhibition probe | fixed |
| X-05 | Integration review (contracts) | Services OpenShift overlay rendered no ServiceMonitor | `5b1cde58` | k8s gate D9 OpenShift ServiceMonitors | fixed |
| X-06, SEC-02 | Integration reviews (contracts, security) | Services chart had no identity egress; accepted `0.0.0.0/0`; an empty `egressNamespaces` rendered allow-all | `bcabba8d` | k8s gate D10 (23 assertions red before the fix) | fixed |
| SEC-01 | Integration review (security) | The resolved PII hash salt was logged in cleartext at every task start (Debezium default mask pattern) | `2b8cefdd` | `ConnectWorkerLogMaskingRuntimeTest`, `TaskConfigurationLogMaskingChainTest`, `ConnectorConfigContractTest#debeziumTaskLogMasksEverySettingThatReferencesASecret`; re-probe shows 0 salt lines | fixed in code; exposure handling open (section 7, P-06) |
| E-R2-01 | Integration round 2 | A banking-metadata test-source allow-list dropped the service's own 17 domain and application test sources | `199aa378` | `verifyTestSourceScope` (38 sources compiled, 83 legacy excluded); 98 tests run | fixed |

### 2.2 Status Summary

| Status | Count | Findings |
|---|---|---|
| fixed | 33 | All except the four below. Rows that carry residuals or pending approvals say so. |
| partially fixed | 3 | R-SEC-5 (REST TLS/auth accepted risk), R-COR-2 (no authoritative reservation adapter), R-DATA-4 (third retry tier unused) |
| deferred | 0 | none as a whole finding; deferred sub-items are listed in sections 5 and 7 |
| refuted | 1 | R-REPO-1 (environmental, not a code defect) |

## 3. Change Register per Cluster

Requirement references are abbreviated. The commit messages carry the full list.

### 3.1 Cluster A: Eventing pipeline (merge `2200a05b`)

| Change | Summary | Requirement refs | Commits |
|---|---|---|---|
| A-01 | Canonical event contracts bundled byte-identical into the SMT jar; consent-lifecycle-v1 promoted; candidate and wire fixtures | HLD § 10.2, § 11.4, § 18.4, § 23.1, § 26; XD-02 | `836538c3` |
| A-02 | One exact Jackson mapper for both SMTs; schema-aware projection and overlay rebuild that keep logical types | HLD § 7.1, § 9, § 10.2, § 11.3; DDD § 7 item 5; XD-01 | `fa119a5c` |
| A-03 | StringConverter key/value and SimpleHeaderConverter; `connectorChainTest` suite | HLD § 10.1, § 12.3, § 23.1, § 23.2; DDD § 6, § 10; XD-03 | `8286c706` |
| A-04 | `provide.transaction.metadata=false`; governed heartbeat prefix; privacy SMT gated by a negated control-topic predicate | HLD § 2.2, § 3 principle 4, § 3.1, § 11.4, § 12.2, § 21.1; XD-04 | `5affb022` |
| A-05 | RESTRICTED masks both account references; monotonic classification policy | HLD § 3 principle 4, § 11.1, § 11.3; ADR-006 § 3 | `0c148ccb` |
| A-06 | No producer, consumer or admin overrides in connector definitions | HLD § 18.2, § 20; DDD § 7 item 7; XD-05 | `4947176b` |
| A-07 | Governed quarantine, one entry per row as `<eventId>` `<lsn>` `<approvalRef>` separated by a pipe character (at most 50, default empty) and violation context `[eventId, lsn]` | HLD § 3 principle 10, § 6.2, § 7.2, § 11.2, § 11.4, § 11.5, § 14.2, § 21.1; DEPLOY § 11; XD-07 | `8ebede76` |
| A-08 | Guards that no SMT exception carries the salt or payload values (30 + 13 throw sites) | HLD § 11.3, § 11.5; DDD § 7 item 6; UAE-C10 | `3edcd47a` |
| A-09 | Topic script derives minISR from RF, rejects RF=2, converges existing topics; catalogue parity with HLD § 12.2 | HLD § 2.2, § 12.2, § 19.1, § 19.2, § 22.3; RUNBOOK § Kafka Replication; XD-06 | `40cd32bf` |
| A-10 | SMT image `USER 1001`, `COPY --chown=1001:0`, group-0 permissions | DDD § 8 items 2-3; HLD § 28; ADR-015 § Consequences; XD-20 | `f9b77974` |
| A-11 | Plugin jar ships no runtime-provided `org/slf4j` or `org/apache/kafka`; `verifyPluginJar` check | HLD § 18.4, § 23.2 | `06c09f6f` |
| X-03 | Consent connector `database.sslrootcert`; allowlist equals the referenced variable set | HLD § 18.1; DEPLOY § 5, § 13.1; XD-05 | `dca9cd87` |
| SEC-01 | `custom.sanitize.pattern` masks `*.hash.salt` in all three definitions; `connectRuntimeTest` log gate | HLD § 11.3, § 11.5, § 18.3; DDD § 7 items 2, 7; UAE-C10 | `2b8cefdd` |

### 3.2 Cluster B: Payment core (merge `734e1a72`)

| Change | Summary | Requirement refs | Commits |
|---|---|---|---|
| B-01 | V3 `event_dlt_audit` migration committed; version-glob `.gitignore` negations; `RequireDockerInCi` | DEPLOY § 8 step 1; RUNBOOK § DLT Triage, § Reconciliation; HLD § 21.4; XD-10, XD-17 | `19b16add` |
| B-02 | Outbox payload uses ISO strings for dates and a plain BigDecimal amount | payment-submitted-v1 schema; HLD § 7.2, § 10.2, § 10.3, § 11.2; XD-01 | `bd0f7b51` |
| B-03 | Permanent idempotency binding; typed conflict mapped to 409 | PIS HLD § 2 FR5, § 3, § 5; PI HLD § 2 FR2; HLD § 7.1, § 15.3, § 17; XD-11 | `36017181`, `97cb2010`, `e82e0b21` |
| B-04 | Injective `IdempotencyScope`; Redis write after commit, scope check, versioned hashed key | HLD § 6.5, § 7.1, § 8, § 15.3; DDD § 8 item 5 | `001f8988` |
| B-05 | Funds reservation port: idempotent reference, own-hold compensation, explicit mode, metered outcomes | IMPL PLAN (Data parity); PIS HLD § 1, FR3; PI HLD FR4; GUARDRAILS § 2.D; DDD § 3, § 5; ADR-003; XD-12 | `dc761976`, `e5331487` |
| B-06 | Deployment-bound tenant; event-context filter (UUID interaction id or 400; tenant mismatch 403) | HLD § 3 principle 5, § 10.1, § 11.4, § 21.2; ADR-006; PIS HLD § 4; DDD § 7 item 6; XD-08 | `6935ce89`, `e894ce31`, `9be92913` |
| B-07 | Byte-level payment-execution DLT audit listener under its own group | HLD § 10.1, § 14.1, § 14.2, § 21.1, § 21.3, § 23.2; RUNBOOK § DLT Triage; DEPLOY § 9; XD-13 | `ca458e97` |
| B-08 | No retry inside the caller's MANDATORY transaction; ArchUnit rule | DDD § 4; HLD § 8; GUARDRAILS § 2.F (inferred) | `e1aa66aa` |
| B-09 | Outbox, inbox and DLT audit wired in both durable modes; a consumer in memory mode fails fast | HLD § 13, § 24; DDD § 4 | `f02c862a` |
| B-10 | Non-executable payments go straight to the DLT; completion stamped by the execution clock | HLD § 12.2, § 12.4, § 14.1, § 17; ADR-013 § 2; CHECKLIST § 3 | `b0e9a94a` |
| B-11 | Durable-mode atomicity and insert ordering proven against PostgreSQL (JdbcMode and JpaMode) | HLD § 3.1, § 23.2; GUARDRAILS § 2.C; DDD § 10 | `037b20fb` |
| B-12 | Stdout-only logging by default; bounded opt-in file log; Logback aligned to the Boot BOM | HLD § 21.5; CHECKLIST § 7; RUNBOOK § Production Controls; DDD § 8 item 2; XD-09 | `a335121d`, `5b61d1db` |

### 3.3 Cluster C: Consent authorization service (merge `031a1ce4`)

| Change | Summary | Requirement refs | Commits |
|---|---|---|---|
| C-P01 | `SecurityConfigurationGuard` fails closed on unset, placeholder or `RUNTIME_MANAGED*` secrets and on H2 outside local/test | DISCOVERY § 2; DDD § 7 item 2; HLD § 18.3; IMPL PLAN (Data parity); DEPLOY § 13 | `f2513361` |
| C-P02 | Deny by default; DPoP-bound JWT resource server with issuer, audience, PS256/ES256 and scope | ADR-006; CMS HLD § 2 FR4/FR5, § 4; ADR-007 § Guardrails; IMPL PLAN Wave 0; ADR-004; `docs/enterprisearchitecture/compliance-security/FAPI2_DPOP_ANALYSIS.md`; XD-15 | `8790e826` |
| C-P03 | Every consent operation bound to the authenticated caller; 404 for non-visible consents; authorize needs a first-party PSU with SCA | HLD § 11.4; CMS HLD FR1/FR3/FR4; DISCOVERY § 3; TC-CAAP-007; DDD § 3, § 7 | `968e2d11` |
| C-P04 | Embedded AS off by default; registered clients; exact redirect_uri; code TTL at most 60 s | CMS HLD § 1; `docs/API_REFERENCE_GUIDE.md`; GUARDRAILS § 2.A; CAAP and trust-framework test suites | `0cb9edb5` |
| C-P05 | Actuator served only on the management port in production | HLD § 21.5; ADR-006; DDD § 8; RUNBOOK § Production Controls; XD-14 | `6f818e69` |
| C-P06 | Event-context filter and outbox metadata that follow XD-08 | HLD § 3 principle 5, § 10.1, § 21.2, HLD ADR-008; DDD § 2.2; CHECKLIST § 4; CMS HLD § 4 | `1fbbd566` |
| C-P07 | Pure consent reads; deterministic EXPIRED fact | HLD § 7.2; DDD § 3 rules 6, 8; TC-AUD-004; CMS HLD § 1; XD-16 | `3e325ce7`, `a941bde8` |
| C-P08 | Consent re-checked under a share lock before a code is redeemed | CMS HLD FR3, § 1; DDD § 3 rule 7; HLD § 11.4 | `91b5628f` |
| C-P09 | Multi-pod expiry sweep (`FOR UPDATE SKIP LOCKED`); V2 index migration | CMS HLD § 1 (#6), § 3; DDD § 3 rule 7, § 4; HLD § 19.1, § 20; DEPLOY § 8 | `c0a0ca4a` |
| C-P10 | Inputs bounded to column limits; RFC 7636 checks; OAuth JSON errors | TC-SEC-002; TC-CAAP-010; CHECKLIST § 3; CMS HLD § 4; GUARDRAILS § 2.B | `3b40d5ae` |
| C-P11 | `integrationTest` task for the postgres tag; `check` depends on it; LINE and BRANCH >= 0.85 | IMPL PLAN Wave 0; HLD § 23.1, § 23.2; DDD § 10; DISCOVERY § 8; ADR-015 § Decision 8; XD-17 | `15956b28`, `de602a07` |
| C-P12 | OpenAPI contract test that CI already referenced | ADR-007 § Guardrails; IMPL PLAN (OpenAPI parity) | `f75764d3` |
| C-P13 | README: runtime configuration, security rules, gates | DEPLOY § 13; CHECKLIST § 7 | `32f4efca` |

### 3.4 Cluster D: Deploy and operations (merge `3c472bd6`)

| Change | Summary | Requirement refs | Commits |
|---|---|---|---|
| D-00 | Gate scaffolding: k8s, observability and services gates with named assertions | DDD § 10; DEPLOY § 12; ADR-015 § Decision 8 | `76798731` |
| D-01 | Worker-level security for every Connect Kafka client; HLD § 20 producer settings; `SENSITIVE_PROPERTIES` | DDD § 7; HLD § 9, § 11.5, § 18.1, § 18.3, § 20; DEPLOY § 5; XD-05 | `39bf147d` |
| D-02 | Connect REST ingress by exact labels; override policy `None`; env config-provider allowlist | DDD § 7 items 2, 7; HLD § 5, § 11.3, § 11.5, § 18.2; RUNBOOK § Debezium Lag; DEPLOY § 13; ADR-015 § Compliance; XD-05, XD-19 | `0ad352fc` |
| D-03 | Registration Job isolated: own label and NetworkPolicy, checksum annotations, 600 s deadline | DEPLOY § 8 step 5; DDD § 7 item 7; HLD § 3 principle 10, § 18.4, § 19.1; XD-19 | `b5749bae`, `741a5ee6` |
| D-04 | Portable DNS egress; monitoring peers including user-workload monitoring; fail closed on an empty list | DEPLOY § 2, § 7; ADR-015; DDD § 8 item 8 | `fd90743c`, `369bf9e2` |
| D-05 | Tooling pods run the Connect image; no fixed UID | DDD § 8 items 2-3; HLD § 18.4, § 28; DEPLOY § 7; XD-20 | `f10056c5` |
| D-06 | Provider identity egress required and fail-closed; `/0` rejected | DDD § 7 item 1, § 8 item 8; DEPLOY § 5; ADR-004; RUNBOOK § Production Controls | `a7a6185d` |
| D-07 | Legacy Boot 3.3.6 BOM pinned beside the buildSrc Boot 4 plugin | DEPLOY § 3, § 13; DISCOVERY § 8; amanahfi settings.gradle | `c214a36d` |
| D-08 | Route and Ingress publish only `/open-finance/` | ADR-006; HLD § 5; DDD § 8 item 9; RUNBOOK § Production Controls; CMS HLD § 3; XD-14 | `120fa9b7` |
| D-09 | Services chart: consent actuator on management port 8081, consent config keys, fail closed on empty monitoring peers | DDD § 8; HLD § 21.5; DEPLOY § 5, § 13; DISCOVERY § 2; XD-14 | `6ffe174f`, `482a19e9` |
| D-10 | Provider chart: `OPF_LOG_FILE=""`, 512Mi `/tmp`, required tenant, funds posture, DLT audit group | HLD § 3 principle 5, § 14.2, § 21.5; DDD § 8 item 2; RUNBOOK; IMPL PLAN (Data parity); DEPLOY § 5; XD-08, XD-09, XD-12, XD-13 | `aefe6aaf` |
| D-11 | NULL-safe slot WAL metrics and alerts for both slots; `max_slot_wal_keep_size` guidance | HLD § 3.1, § 19.2, § 21.1, § 21.3, HLD ADR-002; DEPLOY § 2, § 11; RUNBOOK § WAL Retention | `a99cd79b` |
| D-12 | Connect JMX scraped on the pod loopback; canonical rule set; task-state alert | HLD § 14.2, § 18.4, § 19.2, § 21.1, § 21.3, § 21.5; RUNBOOK § Debezium Lag | `3f4fc7c9` |
| D-13 | Cross-workstream rollout prerequisites: ACLs, DLT retention cut, legacy outbox rows, key cutover | HLD § 12.2, § 14.2, § 18.2, § 22.1, § 22.3; DEPLOY § 11; RUNBOOK; XD-04, XD-06, XD-23 | `abebc324` |
| D-14 | Local alert notifications delivered to Loki through Alloy | ST-039 Drill B; HLD § 21.5; RUNBOOK | `7d608f9d` |
| D-15 | One-shot Flyway service replaces initdb migration mounts | DEPLOY § 2, § 8 step 1; HLD § 27 | `6cd12d82` |
| D-16 | Digest-pinned images required when `global.imagePolicy.requireDigest` is set | DEPLOY § 3, § 5; HLD § 18.4 | `32908835` |
| D-17 | Redis read-cache fallback surge alert | HLD § 21.1, § 21.3, HLD ADR-007; XD-18 | `2d35321d` |
| D-15-R2-01 | Local Open Finance Flyway scoped to schema `open_finance`; gate removes its containers with their volumes | DDD § 2.1; ADR-015 § Consequences; DEPLOY § 8, § 12; HLD § 21.5, § 27 | `966376be`, `3215882d` |
| X-01 | DEPLOY § 11.1 names the DLT headers the audit listener reads | XD-06, XD-13; HLD § 14.2, § 17 | `c39e2096` |
| X-02 | DLT audit READ granted to the provider principal; separation gap recorded | XD-13; HLD § 14.2, § 18.2; DEPLOY § 8.1, § 11.1 | `0c912c3d` |
| X-04 | Consent-slot missing alert only once its connector is registered; inhibition by `[service, slot_name]` | XD-04, XD-07; HLD § 21.3; DEPLOY § 2, § 13.1 | `b142d20e` |
| X-05 | Services OpenShift overlay enables the ServiceMonitor | XD-14, XD-18; HLD § 21.1, § 21.3; DDD § 8; DEPLOY § 13 | `5b1cde58` |
| X-06, SEC-02 | Services chart identity egress fails closed; blanket and empty egress rejected | UAE-C36; DDD § 7 item 1, § 8 item 8; DEPLOY § 5, § 13; XD-14, XD-15; ADR-006 | `bcabba8d` |

### 3.5 Cluster E: AIS read-cache resilience (merge `9a2e6f0d`)

| Change | Summary | Requirement refs | Commits |
|---|---|---|---|
| E-01 | Personal-financial-data cache: an unreadable entry is a miss with best-effort eviction and a bounded counter; no payload or key in logs | HLD § 3 principle 9, § 6.5, § 15.3, § 18.3, § 21.1, § 22.4, § 23.1; ADR-015 § Decision 5; AIS HLD § 3; DDD § 7 item 6 | `6342eabe` |
| E-02 | The same for banking-metadata | HLD § 6.5, § 15.3, § 18.3, § 22.4; banking-metadata-test-suite; CHECKLIST § 6 | `5539f299` |
| E-03 | The same for business-financial-data (corporate) | HLD § 6.5, § 15.3, § 18.3, § 22.4; DDD § 2.1; corporate-treasury-data-test-suite | `f54e7420` |
| E-04 | Redis read, write and timeout failures fall back; bounded command timeout; ETag cache | HLD § 15.3, § 19.2, § 20, § 21.1, HLD ADR-007; ADR-015 § Decision 5; DEPLOY § 2 | `28bdba5a` |
| E-05 | API returns 200 with a corrupt cache entry (one MockMvc test per service) | TC-AIS-005; TC-META-005; TC-TRSY-001; CHECKLIST § 5 | `44c7647d` |
| E-06 | Corrupt-entry eviction and bounded timeouts proven on real Redis | `AGENTS.md` § Testing Strategy; HLD § 23.1 | `4bde3cfa`, `9942bc0f`, `13f84b14` |
| E-R2-01 | Banking-metadata test source set compiles its own domain and application suites; `verifyTestSourceScope` | CHECKLIST § 6; `docs/HEXAGONAL_ARCHITECTURE_GUARDRAILS.md` § Testing Standards; `docs/architecture/REPOSITORY_STRUCTURE_POLICY.md` § Deprecated Roots | `199aa378` |

## 4. Binding Cross-Cluster Decisions (XD-01..XD-24)

These decisions bound more than one cluster. None was recorded in a team decision log (section 5.3).

| XD | Decision (one line) | Doc basis |
|---|---|---|
| XD-01 | payment-submitted v1 keeps `amount` as a JSON number and is made lossless end to end: BigDecimal with scale >= 0 and no exponent, `LocalDate.toString()`, ISO_INSTANT, exact mapper. A string amount would be a v2 contract (backlog). | HLD § 7.1, § 10.2, § 10.3, § 17; payment-submitted-v1 schema; UAE-C05..C07 |
| XD-02 | `contracts/events/open-finance/**` is the single wire-contract authority. The SMT jar bundles byte-identical copies. Shared fixtures. | HLD § 10.2, § 11.4, § 18.4, § 23.1, § 26; UAE-C08 |
| XD-03 | All three connector definitions use StringConverter for key and value and SimpleHeaderConverter. The key is the raw UTF-8 aggregate_id. | HLD § 6.6, § 10.1, § 12.3; DDD § 6. The converter choice itself is doc-silent (HLD § 20). UAE-C13 |
| XD-04 | `provide.transaction.metadata=false`; heartbeat prefix `open-finance-connect-heartbeat`; privacy SMT gated by a negated control-topic predicate; control topics provisioned with Connect-only ACLs | HLD § 2.2, § 3 principle 4, § 3.1, § 6.3, § 11.4, § 12.2 (silent), § 18.2, § 21.1; UAE-C01, C02 |
| XD-05 | Transport security and HLD § 20 producer settings live at Connect worker level; override policy `None`; env config-provider allowlist; `SENSITIVE_PROPERTIES` | HLD § 11.3, § 11.5, § 18.1-18.3, § 20; DDD § 7; DEPLOY § 5; UAE-C10, C34 |
| XD-06 | HLD § 12.2 is authoritative (retry.1m 1 d, retry.15m 2 d, retry.2h 7 d, dlt 14 d). RF=1 with minISR 1, or RF >= 3 with minISR >= 2; RF=2 rejected. Two retry tiers in use until commands carry an expiry. The DLT cut to 14 d happens only after every older record has an audit row. | HLD § 2.2, § 12.2, § 12.4, § 14.1, § 14.2, § 19.1, § 19.3, § 22.3; RUNBOOK § Consumer Lag; UAE-C11, C12 |
| XD-07 | `errors.tolerance=none` unchanged. A governed quarantine by exact `(eventId, LSN, approvalRef)`, default empty. No outbox edits, slot drops or offset rewinds. D owns the WAL alerts. | HLD § 3 principle 10, § 6.2, § 7.2, § 11.2, § 11.4, § 11.5, § 14.2, § 17, § 19.2, § 19.3, § 21; UAE-C03 |
| XD-08 | One event-context filter contract for B and C: camelCase MDC keys; UUID interaction id or 400; tenant from configuration with 403 on mismatch; W3C traceparent; `default` never emitted in durable modes | HLD § 3 principle 5, § 10.1, § 11.4, § 17, § 21.2, HLD ADR-008; UAE-C15, C16, C29 |
| XD-09 | Container logging is stdout-only (`OPF_LOG_FILE` empty); opt-in file caps; provider `/tmp` 512Mi | HLD § 21.5; RUNBOOK § Production Controls; DDD § 8 item 2; UAE-C24 |
| XD-10 | B owns the root `.gitignore` version-glob negations; V3 `event_dlt_audit`; versions unique per Flyway location; no destructive rollback | DEPLOY § 8, § 11; RUNBOOK § Signal Boundaries, § DLT Triage, § Reconciliation; HLD § 7.2 |
| XD-11 | The `(tpp_id, idempotency_key)` binding is permanent: same hash replays, different or unknown hash gets 409, never 500. `expires_at` is a retention floor of at least 24 h. | PIS HLD § 2 FR5, § 3, § 5; PI HLD § 2 FR2; HLD § 7.1; UAE-C17 |
| XD-12 | No default funds-reservation mode in durable persistence: `unavailable` (503) or `simulator` (sandbox only; the chart rejects it in production). Idempotent reference; compensation; counted outcomes. | IMPL PLAN (Data parity); PIS HLD § 1, FR3; PI HLD FR4; GUARDRAILS § 2.D; DDD § 5; ADR-012 (OF) § Decision 6; ADR-003. The core-banking API is doc-silent. UAE-C18 |
| XD-13 | Byte-level DLT audit listener with its own consumer group; `consumer_group` records the failing main group; ACLs rendered and documented | HLD § 14.1, § 14.2, § 18.2, § 23.2; UAE-C19 |
| XD-14 | Both charts publish only `/open-finance/`; the render guard rejects `/`, `/actuator`, `/internal`, `/oauth2`. Consent actuator on 8081 for monitoring namespaces only. Required consent config keys. | ADR-006; HLD § 5, § 21.5; DDD § 8 items 5, 8, 9; RUNBOOK § Production Controls; DEPLOY § 2, § 5, § 13; UAE-C25, C26, C31, C33 |
| XD-15 | Consent validates Keycloak FAPI realm tokens: issuer and JWKS, audience, PS256/ES256, DPoP-bound (Spring Security 7) | GUARDRAILS § 2.A, § 3; ADR-004 § Decision; IMPL PLAN |
| XD-16 | Reads never write EXPIRED. Sweep with `FOR UPDATE SKIP LOCKED`. Event id from `consentId:EXPIRED:expiresAt`; `occurredAt = expiresAt`; no schema change. | CMS HLD § 1, § 2 FR3, § 3; HLD § 7.2, § 10.2; UAE-C28 |
| XD-17 | Testcontainers durability suites in B and C fail, not skip, when `CI=true` and Docker is missing | DDD § 10; HLD § 23.1, § 23.2; DISCOVERY § 8; UAE-C32 |
| XD-18 | `openfinance_cache_fallback_total` with bounded `cache`, `operation` and `reason` tags and no ids; D alerts on a surge | HLD § 11.5, § 15.3, § 21.1, § 21.3, HLD ADR-007; UAE-C39 |
| XD-19 | Registration Job with its own label and NetworkPolicy, checksum annotations and deadline; REST ingress by exact labels; JMX never exposed; deferring REST TLS and auth is an ADR-015 exception | DDD § 7 item 7; DEPLOY § 8 step 5, § 13; HLD § 3 principle 10, § 18.1, § 18.4; RUNBOOK § Debezium Lag; ADR-015 § Compliance; UAE-C10, C35 |
| XD-20 | Image `USER 1001` with group-0 permissions; tooling pods use the Connect image; no runAsUser, runAsGroup or fsGroup in any render | DDD § 8 items 2-3; HLD § 28; ADR-015 § Consequences; DEPLOY § 7; UAE-C14 |
| XD-21 | Null `revocationReason` in consent-lifecycle v1 stays masked as `[REDACTED]`; the Data Protection owner decides | HLD § 3.1, § 10.2 |
| XD-22 | The PaymentExecutionCompleted fact is deferred: there is no approved contract or allow-list entry | DDD § 3 rule 8; HLD § 11.2, § 13; DISCOVERY § 3 |
| XD-23 | Before a connector redeploy where `ffe83796` ran in jpa mode, run the legacy-row precondition query (DEPLOY § 11.2). Matching rows are handled only by quarantine plus reconciliation. | HLD § 11.2, § 21.4, § 22.1; DEPLOY § 11; UAE-C03 |
| XD-24 | Three ADR-015 exceptions, each with an owner, compensating controls and a proposed 2-sprint expiry: (a) DPoP jti per-pod, (b) Connect REST without TLS or auth, (c) client-certificate mTLS behind an edge-terminating Route. ARB approval is required. | ADR-015 § Compliance; CMS HLD § 2 FR5, § 5; GUARDRAILS § 2.A; ADR-007 § Guardrails; HLD § 18.1 |

## 5. Deviations and Doc Gaps

### 5.1 Deviations from the plan

| # | Change | Deviation | Justification |
|---|---|---|---|
| 1 | B-05 (`e5331487`) | Compensation no longer runs when `reserve()` itself throws; it releases only a hold that this attempt created. This departs from XD-12 and from the recorded UAE-C18 application ("compensated including when reserve itself throws"). | The B review showed that a shared reference could release another committed payment's hold. PIS HLD § 1 and ADR-003 define compensation as undoing the step's own action. The port contract now requires an atomic `reserve()`. An unknown ledger outcome goes to reconciliation (HLD § 21.4). |
| 2 | B-07 | Header names follow spring-kafka 4.0.6 (`kafka_original-*`), not the planned `DLT_ORIGINAL_*`. The plain-recoverer names are the fallback. | Verified on a real dead-lettered record and by `javap`. DEPLOY § 11.1 was aligned by X-01. |
| 3 | B-03 | A typed `IdempotencyConflictException` instead of `IllegalStateException` | An `IllegalStateException` thrown from a `@Repository` is translated into a 500-mapped exception (proven red). The HTTP contract, 409, is unchanged. |
| 4 | B-05 | The outcome counter lives in an infrastructure decorator (`MeteredFundsReservationAdapter`), not in the application service | DDD § 3 rule 3 (application depends only on domain ports); HLD § 11.5, § 21.1 |
| 5 | B-06, C-P06 | The literal `default` tenant is also rejected in durable modes and as a configured value. The UUID check is case-insensitive. | XD-08 says `default` is never emitted; RFC 4122 hex is case-insensitive on input |
| 6 | B-12 | Extra commit `a335121d` aligns Logback to 1.5.34 (the Boot 4.0.7 BOM) | buildSrc pinned logback-classic 1.4.14, so the provider jar could not initialise logging (HLD § 21.5, DDD § 10) |
| 7 | B-01, B-08 | `RequireDockerInCi` was delivered in B-01, and one B-11 item moved to B-08 | XD-17 was needed as soon as B-01 added a Testcontainers test |
| 8 | A-02 | Shipped Jackson 2.18.4 (the plan said 2.17.3); test classpath pinned to the shipped version | networknt 2.0.4 upgrades it; the required mapper features exist in 2.18.4 and are tested |
| 9 | A-09 | Also fixed Helm rendering `retention.ms` as `6.048e+08` (now int64) | Kafka rejects a float for a LONG setting |
| 10 | A-11 | An artifact-view filter instead of a path exclude; added `verifyPluginJar` | A path exclude would leave slf4j Maven metadata in the jar, so SBOM tooling would report an unshipped library (HLD § 18.4) |
| 11 | C-P02 | The `jws-algorithms` default `PS256,ES256` was kept (C-P02 said no default). A decoder customizer was added. | XD-15 allows an env-overridable default. Boot applies `jws-algorithms` only to the jwk-set-uri decoder (verified), so without the customizer RS256 would be accepted. |
| 12 | C-P04, C-P03 | C-P04 was committed before C-P03 | Keeps every commit green with no temporary permit-all test chain |
| 13 | C-P10 | `redirect_uri` accepts https only (the plan allowed http for loopback) | UAE-C30 says "absolute https URI"; the repo docs are silent |
| 14 | D-15, D-15-R2-01 | D-15 as planned (default schema and history table) regressed the shared-database compose stack. Flyway is now scoped to schema `open_finance`, and `baselineOnMigrate` is forbidden. | DDD § 2.1 and ADR-015: each context owns its schema. A counter-test showed that `baselineOnMigrate` skips V1. |
| 15 | D-11, X-04 | The consent-slot "missing" alert is conditional on the consent connector being registered | The consent connector cannot be registered in this release (the chart lacks `OPF_CONSENT_DB_*`); HLD § 21.3 says only page-worthy conditions page |
| 16 | X-02 | Option D: the DLT audit listener uses the provider credential | A dedicated credential needs code and chart changes; the gap is recorded (section 7, P-07) |
| 17 | SEC-01 | Masking by `custom.sanitize.pattern` (config) instead of renaming the SMT option | Config-only; no image rollout and no change to the SMT key |
| 18 | E-01..E-03 | `recordFallback` takes a String error type, not the exception | Makes it structurally impossible to log the exception message (HLD § 18.3) |
| 19 | E-06 | Docker Engine 29 workaround (`docker-java.properties`, `api.version=1.40`); MOCK web environment; `spring.mongodb.uri` | The suites had never executed before; the workaround should be removed once Testcontainers supports Engine 29 |
| 20 | E-R2-01 | Edited `services/openfinance-banking-metadata-service/build.gradle`, outside plan-E's `src/**` scope; the 83 legacy `com.loanmanagement.*` test sources stay excluded | No other cluster owns the file. `REPOSITORY_STRUCTURE_POLICY.md` allows deleting legacy files only as approved cleanup. |
| 21 | Cluster D | No implementation log was recorded | The D evidence is its commit messages, the D round-1 review and the integration reviews. This is a traceability gap, not a code defect. |

### 5.2 Deviations from documents (deliberate)

| # | Document text | Implementation | Justification |
|---|---|---|---|
| 1 | `AGENTS.md` § Error Handling: infrastructure exceptions are translated to domain exceptions | An unreadable cache entry is a miss (E-01..E-03) | HLD § 6.5 and § 19.2 are more specific |
| 2 | HLD § 20: "Connect producer overrides" set acks, idempotence, LZ4, 64 KiB, 5 ms | The same values set at worker level, with override policy `None` (A-06, D-01, D-02) | HLD § 18.2 and DDD § 7 item 7 favour worker-owned client settings. The HLD owner should reword § 20 to "Connect producer settings". |
| 3 | HLD § 12.2: three retry tiers | Two tiers in use; `.retry.2h` is provisioned only | HLD § 12.4 requires a command expiry that the command does not carry (XD-06) |
| 4 | HLD § 12.2: the `.dlt` key is the Event ID | The aggregate key is kept (HLD § 12.3); the event id is recorded in `event_dlt_audit` | Ordering boundary |
| 5 | HLD § 11.3: "security-approved keyed algorithm" | The salted SHA-256 is unchanged | Changing it alters every pseudonym, which is contract-affecting; Information Security decides (P-10) |
| 6 | HLD § 14.2: DLT access separated from normal consumer permissions | Separate group and ACL, but the same principal (X-02) | One SASL credential is rendered today (P-07) |
| 7 | ADR-004: FAPI 1.0, RS256 | FAPI 2.0 profile, PS256/ES256 | GUARDRAILS § 2.A and § 3 are later and more specific |
| 8 | ADR-013: 80% coverage | 85% line and branch in the consent service | HLD § 23.1 (stricter rule applied) |
| 9 | `docs/architecture/decisions/ADR-008-kubernetes-production-deployment.md`: `runAsUser: 1000` | No fixed UID in any render | DDD § 8 and ADR-015 supersede it for Open Finance |
| 10 | UAE-C27: bulk-invalidate codes on revoke | Share-lock re-check at exchange (C-P08) | DDD § 3 rule 7, one aggregate per transaction |
| 11 | UAE-C30 / RFC 6749 § 4.1.2 spirit: burn the code after a failed exchange | Not done | The embedded AS is off by default |
| 12 | CMS HLD § 5: Redis `dpop:nonce:{jti}` anti-replay store | Spring Security per-pod JTI cache (1000 entries, no nonce) | XD-24(a), not approved |
| 13 | ADR-007 § Guardrails: mTLS | No client-certificate check behind an edge-terminating Route | XD-24(c), not approved; gateway control per CMS HLD § 1 |
| 14 | Base chart published `/` | Only `/open-finance/` is routed, so the provider's `/open-insurance/v1/**` APIs are not reachable through Route or Ingress | XD-14; needs PO or ARB confirmation (P-09) |

### 5.3 Process deviations

- The run instructions excluded the team decision tooling (`team_admin.py decision-add`, decision log, ledger) and any external messages. As a result:
  - XD-01..XD-24, the accepted risks and the irreversible items (the XD-03 key encoding; the v2 amount question) are not in a decision log. This document and the commit messages are the only record. They should be entered in the decision log with the required challenge reviews.
  - No ARB exception request was drafted or sent.
- Nothing was pushed. `remediation/integration` exists only locally.

### 5.4 Doc gaps and conflicts for doc owners

Deduplicated from the design record, with gaps found during implementation and integration added. Each "Interim resolution" is what the code does now; it is not a doc decision.

| Id | Topic | Documents in tension or silent | Interim resolution | Doc owner action |
|---|---|---|---|---|
| G-01 | Unreadable cache entry | HLD § 15.3 does not name the case; `AGENTS.md` § Error Handling conflicts | Miss plus best-effort eviction (HLD § 6.5, § 22.4, HLD ADR-007) | Add the case to HLD § 15.3 |
| G-02 | Source-side poison row | HLD § 11.2 forbids silent skips; a source-side DLT is not designed | Governed `(eventId, LSN, approvalRef)` quarantine (XD-07) | Document the quarantine; design a corrective-event capability for producers |
| G-03 | Debezium control topics | HLD § 12.2 catalogue omits them | XD-04 | Add `open-finance-connect-heartbeat.opf` and `.opf-consent` to § 12.2 |
| G-04 | Command topic naming | HLD § 12.1 vs DISCOVERY § 5 (intent segment) | Unchanged | Align naming |
| G-05 | Retry tiers and command expiry | HLD § 12.2 (three tiers) vs RUNBOOK § Consumer Lag and code (two); HLD § 12.4 requires an expiry that the command lacks; no payment-execution command contract under `contracts/` | Two tiers (XD-06) | Settle one policy; define the command contract with an expiry |
| G-06 | DLT key | HLD § 12.2 (Event ID) vs § 12.3 and code (aggregate key) | Aggregate key | Correct § 12.2 |
| G-07 | Rejected payment outcome | HLD § 14.1 ("persist an explicit rejected outcome") vs § 21.3 (page on DLT arrival) | The DLT audit row is the persisted outcome | Decide whether a rejection fact contract is needed |
| G-08 | Implementation mapping | HLD § 26 lacks V3 `event_dlt_audit`, `PaymentExecutionDltAuditListener`, `TenantBinding`, `FundsReservationConfiguration`, `OpenFinanceJson`, `quarantine.entries`, `connectorChainTest`, `connectRuntimeTest`, the canonical consent schema and the example fixtures | n/a | Update § 26 |
| G-09 | Tenant source and mismatch status | HLD § 3 principle 5, § 11.4, § 21.2; no identity doc defines a tenant claim; the mismatch status is silent | Deployment-configured tenant, 403 on mismatch (XD-08) | Define the tenant claim; confirm 403 |
| G-10 | Idempotency model | PIS HLD § 5 (PK idempotency_key only) vs HLD § 7.1 (PK (idempotency_key, tpp_id)) vs PI HLD § 5 (no key); post-expiry semantics silent | HLD § 7.1 governs; permanent binding; "24 h" is a retention minimum (XD-11) | Align the three HLDs |
| G-11 | Core-banking funds reservation | PIS HLD FR3 and PI HLD FR4 (synchronous check-and-reserve) vs DISCOVERY § 3 (Payment Execution owns the core-banking ACL); no API contract | Fail-closed `unavailable` (XD-12) | Specify the core-banking reserve/release API (P-04) |
| G-12 | Payment Initiation runtime ownership | ADR-007 (services/* only) vs ADR-015 Decision 6, HLD § 26, § 28 (provider in open-finance-context) | ADR-015 and the HLD govern this slice | Reconcile ADR-007 |
| G-13 | Amount representation | Event v1 uses a JSON number; the REST HLD examples and the UAE API use decimal strings | v1 exact; v2 backlog (XD-01) | Compliance to verify the current UAE standard amount pattern; contract decision (P-10) |
| G-14 | Payment status value | The contract carries the enum constant (`ACCEPTED_SETTLEMENT_IN_PROCESS`), not the API value (`AcceptedSettlementInProcess`) | Unchanged | Contract governance; a change is a major version |
| G-15 | Production authorization server | DISCOVERY § 2 describes an embedded exchange; CMS HLD § 1, `API_REFERENCE_GUIDE.md` and the OpenAPI say Keycloak | Embedded AS off by default; Keycloak is production | Amend DISCOVERY § 2 |
| G-16 | FAPI profile | ADR-004 (FAPI 1.0, RS256) vs GUARDRAILS § 2.A and § 3 (FAPI 2.0) | GUARDRAILS applied | Supersede ADR-004 text |
| G-17 | Coverage threshold | ADR-013 (80%) vs HLD § 23.1 (85% for security-critical code) | 85% in the consent service | Align ADR-013 |
| G-18 | Consent identity parameters | Scope name, customer and participant claim names, first-party client list and SCA acr value are all doc-silent | Configurable with no defaults; the service fails closed when they are missing | OpenAPI and identity owners to standardise (P-05) |
| G-19 | Consent OpenAPI | The canonical spec documents 200/201/400/404; the implementation adds 401/403/409, an optional `?customerId=` (deprecation planned, DDD § 7 item 6) and an optional `X-Tenant-ID` | Backward-compatible additions | OpenAPI owner to update the spec |
| G-20 | DPoP replay store | CMS HLD § 5 (Redis `dpop:nonce:{jti}`) vs the per-pod JTI cache | XD-24(a) | Decide on a shared jti store behind a port |
| G-21 | mTLS at the edge | ADR-007 § Guardrails vs edge-terminating Route. XD-24(c) is not documented in any repo doc. | Gateway control (CMS HLD § 1) | Document the exception in DEPLOY or ADR-015 |
| G-22 | Burning the code on a failed exchange | UAE-C30 vs RFC 6749 § 5.2 error semantics | `invalid_grant` for verifier failures, `invalid_request` for missing parameters; burning deferred | Decide if the embedded AS is ever enabled |
| G-23 | Consent payload | CMS HLD § 4 (permissions, expirationDateTime) vs the implemented OpenAPI (customerId, participantId, scopes, purpose, expiresAt) | ADR-007 makes the OpenAPI canonical | Update CMS HLD § 4 |
| G-24 | Supporting-doc hygiene | `docs/architecture/KEYCLOAK_FAPI_DISTRIBUTED_CONSENT_ARCHITECTURE.md` lines 747-751 contain leftover tool-call markup | Treated as non-normative | Clean up |
| G-25 | Trace context | HLD § 21.2 says the active span is serialized as traceparent | Consent forwards only validated inbound context until a tracing bridge exists | Confirm |
| G-26 | Null `revocationReason` | v1 emits `[REDACTED]` for null | Unchanged (XD-21) | Data Protection owner decides |
| G-27 | Pseudonymisation algorithm | HLD § 11.3 "keyed algorithm" vs salted SHA-256 | Unchanged | Information Security decides (contract-affecting) |
| G-28 | Connect REST transport | HLD § 18.1 ("TLS for Connect traffic") is ambiguous about REST | NetworkPolicy restriction per DDD § 7 item 7 | Clarify § 18.1; ADR-015 exception XD-24(b) |
| G-29 | Retention values | HLD § 12.2 values are labelled "local defaults"; § 2.2 says jurisdiction retention comes from configuration | Chart defaults aligned to § 12.2 with environment overrides; retention matrix in section 6.3 | Publish the approved retention matrix |
| G-30 | Read-model fallback store | HLD § 15.3, § 19.2 and AIS HLD say PostgreSQL; the RTM PFM row and DISCOVERY § 2 say MongoDB | No impact on this remediation | Align |
| G-31 | AIS cache key naming | AIS HLD § 5 (`ais:account:{id}:*`) vs the consent-scoped implementation and the HLD § 5 "hashed keys" boundary row | Unchanged | Decide the key layout |
| G-32 | Redis timeout rule | HLD § 20 "Redis command timeout < database request timeout" cannot be checked: the MongoDB URIs set no request timeout | Redis 100 ms (doc-silent value) | Set a database request timeout |
| G-33 | Redis serializer example | ADR-013's Jackson 2 serializer example vs typed Jackson 3 in code | Treated as illustrative | Update ADR-013 |
| G-34 | Container UID | ADR-008 (`runAsUser: 1000`) | Superseded for Open Finance by DDD § 8 and ADR-015 | Mark ADR-008 as superseded for Open Finance |
| G-35 | UAE data protection citation | ADR-012 (ICF) § 5 lists a "UAE Data Protection Law" only for consent, data-subject rights and cross-border transfer | Not cited for minimisation or logging controls (UAE-C38) | Compliance to confirm the legal basis |
| G-36 | Production alert rules | The provider chart ships no PrometheusRule; HLD § 21.3 alerts exist only in the local stack | DEPLOY § 2 requires production monitoring to deploy the reference rules | Decide on a chart-shipped PrometheusRule |
| G-37 | Consent connector on Kubernetes | The provider chart's Connect deployment lacks `OPF_CONSENT_DB_*` and the consent CA mount; DEPLOY § 13.1 lists the prerequisites | Consent connector not registered in this release | Specify and render the consent connector path |
| G-38 | Connect pod storage | The ephemeral-storage budget equals the 2Gi limit | Known exception, owner D | Size after a kind check |
| G-39 | Payment consent binding | `PaymentConsent.canInitiate` does not bind the consent to the TPP (CMS HLD FR4, HLD § 11.4); `InMemoryPaymentConsentAdapter` is active in production | Backlog | Story with cluster C |
| G-40 | Runbook connector name | `docker-compose.yml` registers `open-finance-outbox`; RUNBOOK and the chart use `open-finance-outbox-postgres` | Unchanged | Align the local name or the runbook |
| G-41 | UAE citations to verify | PDPL Art. 2 carve-out; AML five-year basis (FDL 20/2018 Art. 16, Cabinet Decision 10/2019 Art. 24) and whether it is superseded; CBUAE data-localisation clause; FAPI 2.0 authorization-code lifetime clause; UAE OF amount pattern | Not quoted as normative anywhere in code | Compliance to confirm before any artefact quotes them |
| G-42 | Obsolete migration file | The untracked `V20260802_01__create_open_finance_eventing.sql` in the main checkout lacks `outbox.idempotency_key` (HLD § 7.2) and breaks compose initdb ordering there | It stays ignored and must never be committed | User deletes it (P-12) |

## 6. UAE Regulatory Constraints Applied

### 6.1 Provenance

| Backing | Constraints | Meaning |
|---|---|---|
| Repo-doc-backed | UAE-C01..C25, C27..C29, C31..C36, C39 (35) | The obligation is stated in a repository document (HLD, DDD, DEPLOY, RUNBOOK, capability HLDs, test suites, ADRs). The UAE lens only sharpened how it is tested. |
| External standard | UAE-C26, C30 | FAPI 2.0 Security Profile (PAR, PKCE S256, exact redirect matching, sender-constrained tokens, short code lifetime), RFC 6749, RFC 7636. The repo docs require FAPI 2.0 (GUARDRAILS § 2.A), but clause-level details come from the external standards and were not verified against their texts. |
| External UAE regulatory knowledge | UAE-C37, C38 | AML/CFT record keeping, and the PDPL scope carve-out with the CBUAE instruments as primary. Not in repo docs, and the article numbers are unverified (G-41). |

No code comment or artefact produced by this remediation claims "PDPL-compliant" (UAE-C38). Controls are cited to the HLD and the CBUAE basis, and the compliance and privacy function confirms the legal interpretation (HLD § 3).

### 6.2 Mapping to enforcement

| Regulatory area | Constraints | Where enforced (change, test or gate) | Backing |
|---|---|---|---|
| CBUAE Open Finance: consent, authorization and API security (FAPI 2.0 profile named by the repo docs) | C25, C26, C27, C30, C31, C33 | C-P02 (`ConsentApiSecurityIntegrationTest`), C-P03, C-P04 (`EmbeddedAuthorizationServerDisabledTest`, registered clients, code TTL at most 60 s), C-P08 (share-lock re-check), C-P10 (RFC 7636 checks), C-P01 (`SecurityConfigurationGuardTest`), C-P05 and D-09 (management port), D-08 (only `/open-finance/` routed) | Repo docs (CMS HLD, GUARDRAILS § 2.A, ADR-006, ADR-007) for C25, C27, C31, C33. External standard for C26 and C30. The CBUAE Open Finance Regulation is cited only as context in ADR-012 (OF) § Context ("C7/2023"); no normative text is in the repo. |
| Consent and payment evidence integrity (audit trail) | C05, C06, C07, C16, C19, C20, C28, C29 | A-02, A-03, B-02 (exact amount; ISO dates); B-01, B-07 (one audit row per DLT record); B-10; C-P07, C-P09 (deterministic EXPIRED fact); B-06, C-P06 (UUID correlation, validated context) | Repo docs (HLD § 10, § 14, § 17, § 21.2; CMS HLD § 3). C16's claim that the UAE standard carries `x-fapi-interaction-id` as a UUID is external and unverified. |
| Payment safety: idempotency, funds, atomicity | C17, C18, C21, C22, C23 | B-03, B-04, B-05, B-08, B-09, B-11; `PaymentInitiationDurableModeIntegrationTest` (JdbcMode and JpaMode) | Repo docs (PIS HLD, PI HLD, HLD § 7-8, § 15). C18 is only partially met in function (section 7, P-04). |
| Data minimisation and pseudonymisation in events (PDPL principles as baseline; CBUAE instruments primary) | C01, C02, C08, C09, C10, C13, C38 | A-04 (negated control predicate), A-05 (RESTRICTED masking), A-01 (single contract authority), A-08 and SEC-01 (salt kept out of exceptions and task logs), D-01 and D-02 (secret handling, env allowlist) | C01-C13 are repo-doc-backed (HLD § 3 principle 4, § 11). C38's framing is external knowledge. |
| Security of processing and least privilege | C14, C15, C24, C34, C35, C36 | A-10, D-05 (numeric UID); B-06, D-10 (tenant); B-12, D-10 (stdout logs); D-01 (SASL_SSL for every client); D-02, D-03 (REST ingress, registration isolation); D-04, D-06, X-06 (DNS, identity egress, no `/0`) | Repo docs (DDD § 7-8, HLD § 18, DEPLOY § 5). C15 is partially met: the `tppId` header trust is deferred (P-11). |
| Data residency | C24, C36 | D-06 and X-06 (approved identity egress only; no blanket egress); RUNBOOK § Production Controls (regional residency for logs, traces and metrics); telemetry endpoints documented in-region (D-13) | Repo docs (RUNBOOK). A CBUAE data-localisation clause is external and unverified (G-41). |
| Operational resilience (availability of Open Finance services) | C03, C04, C11, C12, C32, C39 | A-07, D-11, D-12 (poison row, WAL); A-09 (ISR); XD-17 gates (Testcontainers fail in CI); E-01..E-06 (cache fallback) | Repo docs (HLD § 3.1, § 12, § 19, § 23) |
| AML/CFT record keeping and retention | C37 | No purge job was added. No outbox delete or edit. The DLT retention cut is gated by the DEPLOY § 11.1 audit precondition. `event_dlt_audit` rows hold no payload. | External knowledge: FDL 20/2018 Art. 16 and Cabinet Decision 10/2019 Art. 24 (five years). Unverified, and possibly superseded (G-41). The repo-doc basis is HLD § 2.2, § 17, § 22.1, § 22.3. |

### 6.3 Retention matrix (for Compliance confirmation)

| Store | Retention after this remediation | Basis |
|---|---|---|
| Provider fact topics (`openfinance.provider.payment.v1`, `.consent.v1`) | 7 days, delete | HLD § 12.2 (labelled local default; production from configuration, § 2.2) |
| `openfinance.provider.account-data.v1` | compacted | HLD § 12.2 |
| Payment-execution command and retry topics | command 7 d; `.retry.1m` 1 d; `.retry.15m` 2 d; `.retry.2h` 7 d | HLD § 12.2 |
| `.dlt` | 14 d target. The cut from 30 d requires that every older record has an `event_dlt_audit` row and a triage outcome (DEPLOY § 11.1). | HLD § 12.2, § 14.2; XD-06 |
| `event_outbox` | Until archived. Deletion only after connector health, lag within threshold, the safety horizon and confirmed archive ingestion. | HLD § 22.1 |
| `event_dlt_audit` | No purge added; policy value to be set | HLD § 17; UAE-C37 |
| Immutable audit store (outside this repo) | At or above the policy value: five years or more for AML-relevant records (external knowledge, to verify) | HLD § 17, § 22.3; UAE-C37 |
| Redis | Bounded TTL; cache loss recoverable | HLD § 22.4 |
| Container logs | stdout only; residency and retention by the platform pipeline | HLD § 21.5; RUNBOOK § Production Controls; XD-09 |

### 6.4 Constraints applied only in part

| Constraint | Gap | Reference |
|---|---|---|
| UAE-C10 | The salt was exposed in task logs before `2b8cefdd`. Salt rotation is contract-affecting and was not done. | P-06 |
| UAE-C15 | `tppId` still comes from an unauthenticated header | P-11 |
| UAE-C18 | No authoritative core-banking reservation. The compensation wording changed (section 5.1 #1). | P-04 |
| UAE-C26 | Full FAPI 2.0 parity (PAR, private_key_jwt, DPoP-bound issuance) is delegated to Keycloak | section 5.2 |
| UAE-C27 | Equivalent mechanism (share-lock re-check) instead of bulk invalidation | section 5.2 #10 |
| UAE-C30 | Burning the code on a failed exchange is deferred | G-22 |

## 7. Pending Decisions and Accepted-Risk Items

**None of the items below is approved.** No ARB request, Compliance request or other external message has been drafted or sent in this remediation. Each needs an explicit decision by the named approver before production approval.

| Id | Item | Approver | Current posture in code | Effect while undecided |
|---|---|---|---|---|
| P-01 | ADR-015 exception XD-24(a): DPoP `jti` replay protection is per pod only (static cache, 1000 entries, no nonce). Owner C. Compensating control: gateway DPoP validation. Proposed expiry: 2 sprints. | ARB (ADR-015 § Compliance) | Spring Security per-pod JTI cache | Cross-pod proof replay is possible within the proof lifetime unless the gateway blocks it |
| P-02 | ADR-015 exception XD-24(b): Kafka Connect REST without TLS or authentication. Owner D. Compensating controls: exact-label NetworkPolicy on 8083, override policy `None`, env config-provider allowlist, `custom.sanitize.pattern` masking. Proposed expiry: 2 sprints. | ARB | NetworkPolicy-only protection. Connect remote JMX is also unauthenticated and bound to all pod interfaces; only the NetworkPolicy blocks 9998. | Any workload that the policy admits can manage connectors |
| P-03 | ADR-015 exception XD-24(c): client-certificate mTLS is not verifiable behind an edge-terminating OpenShift Route. Owners C and D. Compensating control: gateway mTLS (CMS HLD § 1). Not yet documented in any repo doc (G-21). | ARB | Edge TLS only | ADR-007 § Guardrails mTLS is unmet at the application |
| P-04 | Funds reservation posture. Production runs `OPF_FUNDS_RESERVATION_MODE=unavailable`: immediate (AcceptedSettlementInProcess) payments get 503; future-dated and rejected payments are unaffected. The alternative is a documented core-banking API with an idempotent reserve and release by reference and a hold expiry. | Product owner and user; core-banking owner | Fail-closed; `simulator` rejected at render time in production, prod and prd | Immediate payments are unavailable in production. Once the provider alert `job` label is fixed, `OpenFinanceApiErrorBudgetBurn` would count this designed 503 (section 8.5). |
| P-05 | Deployment prerequisites, per environment: tenant id (`OPF_TENANT_ID`, `OPENFINANCE_CA_TENANT_ID`); Keycloak FAPI realm issuer URI, audience, required consent scope, first-party client ids and SCA `acr` value; IdP egress namespaces or CIDRs; consent DB CA and `OPF_CONSENT_DB_*` for the consent connector | Identity and platform teams | Provider chart: `tenant.id: ""`, `funds.reservationMode: ""` and empty `identityEgress`, so the render fails closed. Consent deploy values carry placeholders (`example-lfi`, `https://identity.example.com/realms/open-finance`, `example-consent-portal`, `urn:example.com:acr:sca`, `192.0.2.10/32`). | The provider cannot deploy without values. Risk: the consent guard does not reject the `example*` placeholders, so a deployment that forgets to override them starts, then fails authentication or binds a guessable client id. |
| P-06 | PII hash salt exposure (SEC-01). In any environment where a connector task started before `2b8cefdd`, the salt was logged in cleartext (stdout, Loki, `/kafka/logs`). Purge the affected logs and archives, and decide on salt rotation, which changes every pseudonym and is therefore contract-affecting. | Information Security and Data Protection owner (UAE-C10) | Masked from `2b8cefdd` on, with a runtime gate | Treat as a personal-data security incident until purge and rotation are decided |
| P-07 | HLD § 14.2 separation gap: the DLT audit listener uses the provider's Kafka principal (X-02). Follow-up: a dedicated credential. | ARB or HLD owner | Separate group and ACL, same principal | DLT access is not separated from the normal consumer principal |
| P-08 | Should the provider scope Flyway to schema `open_finance` in every environment, with a one-time history relocation for existing databases? (D-15-R2-01 item 5) | Provider workstream | Scoped only in `docker-compose.yml` | Environment-specific Flyway configuration |
| P-09 | The insurance APIs (`/open-insurance/v1/**`) are served by the provider jar but no longer routed (XD-14) | Product owner and ARB | Only `/open-finance/` is routed | Insurance APIs are unreachable externally |
| P-10 | Contract decisions: v2 string amount (XD-01, irreversible, needs a challenge review); null `revocationReason` (XD-21); keyed MAC vs salted SHA-256 (G-27); PaymentExecutionCompleted contract (XD-22); command expiry and the third retry tier (XD-06) | Contract governance, Data Protection, Information Security | v1 unchanged | None until a new version is approved |
| P-11 | P0 Wave 0 security story: derive `tppId` from the authenticated client, add an ownership check on GET `/payments/{id}`, add a provider FAPI SecurityFilterChain. Per the security review, the provider falls back to Boot's default resource-server chain (Bearer accepted, no DPoP); this is unverified on a cluster. | Product owner | `tppId` from `x-fapi-financial-id` | A caller can claim another TPP's id and probe its idempotency keys (409 vs 201) |
| P-12 | Delete the obsolete untracked `V20260802_01__create_open_finance_eventing.sql` in the main checkout | User (file is outside the remediation worktree) | Ignored by `.gitignore` | It breaks compose initdb ordering in the main checkout |
| P-13 | Migrate or delete the 83 legacy `com.loanmanagement.*` test sources in banking-metadata | Repository owner (`REPOSITORY_STRUCTURE_POLICY.md`) | Excluded by `verifyTestSourceScope` | Legacy tests do not run |

## 8. Verification Evidence

### 8.1 Final verification (quoted from the verification record, run on the integration worktree at `199aa378`, Docker Desktop available, JDK 26 launcher)

| # | Command | Exit | Result |
|---|---|---|---|
| 1 | `./gradlew --no-daemon test integrationTest --continue` (root; six FROM-CACHE test tasks re-run with `--rerun`) | 0 | 1,332 tests, 0 skipped, 0 failed, 0 errors (431 XML suites). Every included module configured and compiled. Provider `integrationTest`: 91 tests in 24 Testcontainers PostgreSQL suites, including `RequireDockerInCiTest`, `PaymentInitiationDurableModeIntegrationTest` (JdbcMode, JpaMode), `JdbcDltAuditTrailIntegrationTest`, `PaymentExecutionRetryRoutingIntegrationTest`, `IdempotencyLockMixedVersionRaceIntegrationTest`, `PaymentIdempotencyBindingIntegrationTest`, `TransactionalOutboxPaymentEventAdapterIntegrationTest`. |
| 2 | `./gradlew --no-daemon :open-finance-context:open-finance-infrastructure:architectureTest :integration-context:kafka-connect-open-finance-smt:connectorChainTest :integration-context:kafka-connect-open-finance-smt:check` plus `jacocoTestCoverageVerification` (domain, application, infrastructure) and `bootJar --no-configuration-cache`; SMT suites re-run with `--rerun` | 0 | architectureTest 7; connectorChainTest 26; connectRuntimeTest 3 (registers the connectors on the real Connect image in Docker); 0 skipped. Coverage gates passed (infrastructure LINE >= 0.85); `verifyPluginJar` passed; `open-finance-provider.jar` 136,358,645 bytes. |
| 3 | `CI=true ./gradlew -p services/openfinance-consent-authorization-service clean test integrationTest jacocoTestCoverageVerification bootJar --no-daemon --no-configuration-cache` | 0 | test 407 + integrationTest 23 = 430; 0 skipped. All 66 test classes produced XML. |
| 4 | `./gradlew -p services/openfinance-<s>-service clean check --no-daemon --no-configuration-cache` for banking-metadata, business-financial-data, personal-financial-data, open-products, atm-directory, confirmation-of-payee | 0 (each) | 318 tests (98, 99, 115, 2, 2, 2); 0 skipped. The three `RealAdapterContainerIntegrationTest` suites (Mongo and Redis Testcontainers) executed. |
| 5 | `bash scripts/verify-open-finance-k8s-ocp.sh` | 0 | `helm lint` 1 chart, 0 failed; "Render assertions passed."; the D-04 and D-09 round-1 blockers are confirmed closed (null, `[]` and blank peer lists rejected) |
| 6 | `CI=true bash scripts/verify-open-finance-observability.sh` | 0 | promtool check (16 rules) and test SUCCESS; amtool SUCCESS; inhibition probe; alloy validate; compose config; Flyway scope probe (control fails as designed; one-shot executed 3; rerun 0; provider 0); DLT header constants probe; Connect tooling and entrypoint probes; postgres_exporter slot scrape; Connect JMX scrape. No containers left behind. |
| 7 | `CI=true bash scripts/verify-open-finance-services.sh` | 0 | All 7 services: test, coverage and bootJar; helm lint and renders for the 4 deployable services. SMT tasks came FROM-CACHE here; row 2 is their executed evidence. |
| 8 | `docker compose -f docker-compose.yml config -q`; `docker compose -f docker-compose.open-finance-eventing.yml config -q` | 0 | no output |
| 9 | Skipped-test census over every JUnit XML written after row 1, plus a source scan for `@Disabled`, assumptions and `disabledWithoutDocker` | 0 | 614 XML suites, 2,116 unique test cases (1,332 + 7 + 26 + 3 + 430 + 318): **0 skipped**, 0 failed, 0 errors. Every Docker-dependent suite ran against real containers. |

Expectation: skipped = 0 in every run. Observed: 0 in every run.

### 8.2 Independent spot check by this document's author

| Command | Exit | Output |
|---|---|---|
| `bash scripts/verify-open-finance-k8s-ocp.sh` at `199aa378` (TMPDIR in the session scratch area) | 0 | "1 chart(s) linted, 0 chart(s) failed", "Render assertions passed.", "Open Finance Kubernetes and OpenShift deployment gates passed." The working tree stayed clean. |

### 8.3 Evidence levels

- **Re-executed at the tip** (final verification, section 8.1): all test counts, coverage gates and gate scripts.
- **From implementer and reviewer logs, not re-executed at the tip:**
  - Red-before-green runs per change.
  - Mutation runs:
    - D chart guards; the X-04 promtool lookback; the SEC-01 unmasked definitions (3/3 runtime failures quoting the leaked salt line); the X-03 allowlist.
    - E-R2-01: 17 sources reported missing on the old filter.
  - The SEC-01 baseline probe (1 salt line logged) and the after-fix probe (0 lines).
- **Cited reading only:** doc-section references in the commit messages and in this document. They were checked for existence of the sections, not re-reviewed for interpretation.

### 8.4 Known limitations of the evidence

| # | Limitation | Owner | Suggested fix |
|---|---|---|---|
| 1 | `TransactionalOutboxPaymentEventAdapterTest#shouldMatchContractCandidateFixtureFieldNamesAndTypes` guards on `assumeTrue`, so it skips instead of failing if the fixture or the `openfinance.repositoryRoot` property disappears. It ran in this verification. | B | Replace `assumeTrue` with an assertion |
| 2 | `RealAdapterContainerIntegrationTest` (three services) keeps `@Testcontainers(disabledWithoutDocker = true)`. `./gradlew -p services/<s> check` on an agent without Docker exits 0 with 3 skipped per service. Only the services gate with `CI=true` fails closed. This conflicts with DDD § 10 and HLD § 23. | E | Remove `disabledWithoutDocker`, or add a RequireDockerInCi-style guard |
| 3 | The services gate calls system `gradle` (9.7.1, not the 9.4.0 wrapper) with the build cache on, so a warm cache replays SMT and `connectRuntimeTest` results. That result depends on the Connect image and Docker, which are not task inputs. | D, with A | `--rerun`, or `outputs.cacheIf { false }` for `connectRuntimeTest`; use `./gradlew` |
| 4 | Not verified on a real cluster: kind + Strimzi SASL_SSL end to end (task RUNNING, Job HTTP 200/201, a PUT with `producer.override` returning 400, `helm test`); OpenShift `getent` under the policy; user-workload Prometheus target visibility; the Connect worker under an arbitrary UID on restricted-v2 | D | Run on kind and OpenShift before production |
| 5 | The official `flyway/flyway:11.14.1` image was not pulled or run; the probe uses the provider bootJar's Flyway 11.14.1 engine | D | Run the compose stack once with the pulled image |
| 6 | `functionalTest` (15 UAT classes) was not run. Its source set has pre-existing Boot 3 compile errors. | Provider workstream | Separate story |
| 7 | The root `build.gradle` sets test `srcDirs` to `[]`, so the 4 root `src/test` classes never compile (unchanged since `ffe83796`) | Repository owner | Out of remediation scope |
| 8 | `.github/workflows/ci.yml:431` runs a `contractTest` task that does not exist in banking-metadata (unchanged since `ffe83796`) | CI owner | `test --tests "*BankingMetadataOpenApiContractTest"` |
| 9 | Banking-metadata `domain/model` line coverage is 84.9%, under the per-package 85% in CHECKLIST § 6 (the build gate checks only the total, 90.79%). There is no ArchUnit hexagonal test for this bounded context. | E | Add tests and an architecture test |
| 10 | The services gate treats a `git check-ignore` error exit (128) as "not ignored" (`verify-open-finance-services.sh:94`, `:185`) | D | Fail on exit codes other than 0 and 1 |

### 8.5 Open follow-ups (non-blocking review observations, not fixed)

| Area | Observation | Owner |
|---|---|---|
| FAPI | DPoP proof algorithm not pinned: RS256 proofs are accepted, although the challenge advertises PS256 and ES256 | C |
| FAPI | The embedded AS has no refusal under the production profile; `server.forward-headers-strategy=native` trusts every RFC 1918 proxy for the DPoP `htu` check | C |
| Context | The provider validates only the first `X-FAPI-Interaction-ID` value and accepts a blank `X-Tenant-ID`; the consent service rejects both. B's error body echoes only the inbound interaction id. | B |
| Logging | Consent logs do not print `correlationId` or `tenantId` | C |
| Charts | Provider chart accepts `tenant.id=default` (the provider then refuses to start); `approvedCidr` rejects only `/0` (for example `0.0.0.0/1` plus `128.0.0.0/1` pass); services `additionalEgressCidrs` admits only TCP 443; the registration Job and the helm-test pod have no resource limits | D |
| Monitoring | Provider alerts match `job="open-finance-provider"`, which never matches under the chart ServiceMonitor (pre-existing; affects `OpenFinanceApiErrorBudgetBurn`, `OpenFinanceProviderDown`, `HikariPoolPendingConnections`). No lag alert for the DLT-audit group. The quarantine PluginMetrics are not exported through JMX. Promtool WAL fixtures cannot tell 512 MiB from 600 MiB. No gate ties runbook anchors to headings. | D |
| Data minimisation | `ConsentResponse` returns `customerId` and `revocationReason` to TPPs; `?customerId=` can land in access logs; consent-lifecycle v1 does not constrain `customerReference` to `sha256:` | C, Data Protection |
| Redis | The chart sets no Redis TLS and marks the password optional (pre-existing; DEPLOY § 2 requires TLS and authentication) | D |
| Errors | `ConsentExceptionHandler` echoes `getMessage()` for any `IllegalArgumentException` or `IllegalStateException` | C |
| Cache | A renamed nullable field deserialises as null and is served as a hit until the TTL (Jackson 3 defaults); a versioned cache-schema key segment is a follow-up | E |

## Appendix A. Original Findings and Cluster Sub-Findings

| Original finding | Cluster sub-finding(s) | Design verification |
|---|---|---|
| R-DEPLOY-1 | B1; D12(b) | confirmed |
| R-DEPLOY-2 | A1 | confirmed |
| R-DEPLOY-3 | A2; D7; D8 | A2 partially confirmed ("retries forever" wording refuted; WAL risk stands); D7 partially confirmed (`max_slot_wal_keep_size` already set locally); D8 confirmed |
| R-DEPLOY-4 | D1 | confirmed |
| R-DEPLOY-5 | D2 | confirmed |
| R-DEPLOY-6 | D3 | confirmed |
| R-DEPLOY-7 | A7; D4 | confirmed |
| R-DEPLOY-8 | A9; B11 | A9 partially confirmed; B11 confirmed |
| R-SEC-1 | C1 (C8 related) | confirmed |
| R-SEC-2 | C2 | confirmed |
| R-SEC-3 | B2 | confirmed and extended (`tppId` also from a header) |
| R-SEC-4 | C3 | confirmed |
| R-SEC-5 | D9 | confirmed |
| R-COR-1 | B3 | confirmed |
| R-COR-2 | B4 | confirmed |
| R-COR-3 | B5 | confirmed |
| R-COR-4 | B6 | confirmed |
| R-COR-5 | B7 | confirmed |
| R-COR-6 | B8 | confirmed |
| R-COR-7 | B9 | confirmed |
| R-COR-8 | B10 | partially confirmed |
| R-COR-9 | C4 | confirmed |
| R-COR-10 | C5 | confirmed |
| R-COR-11 | C6 | confirmed |
| R-COR-12 | C7 | confirmed |
| R-DATA-1 | A3 | confirmed and extended (contract SMT also parsed with a default mapper) |
| R-DATA-2 | A4 | confirmed |
| R-DATA-3 | A5 | partially confirmed (consent payload drift refuted; the canonical consent schema was missing) |
| R-DATA-4 | A6 | confirmed and extended (Helm DLT 30 d; missing topics) |
| R-DATA-5 | A8 | confirmed |
| R-OPS-1 | B12e; D5 | confirmed |
| R-OPS-2 | D6 | confirmed and extended (shared-infrastructure Testcontainers and JUnit alignment) |
| R-OPS-3 | D10 | confirmed |
| R-OPS-4 | D11 | partially confirmed (alerts visible in UI/API; empty receiver documented as local intent) |
| R-OPS-5 | D12(a) | confirmed |
| R-CACHE-1 | E1 and two adjacent read/write-path findings; corporate ETag cache | confirmed; the ETag cache was refuted for E1 but hardened in E-04 |
| R-REPO-1 | none | environmental |

Other cluster observations outside the 37 findings:
- B12a (no PaymentExecutionCompleted fact): deferred, XD-22.
- B12b (`@Version` missing): refuted.
- B12c (Money value object for commands): deferred.
- B12d (`findExpiredConsents` unimplemented): refuted.
- A10 (evidence integrity of the SMT jar check): fixed by A-11.
