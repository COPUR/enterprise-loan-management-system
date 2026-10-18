# Parity coverage manifest

Rounds 12 and 13. Rows LP-01, LP-02, LP-08 and AC-01 were last run on 2026-10-18 on the frozen harness and catalog of
branch commit 6e44118 (run folders `2026-10-18-r13b-<row>`); every other row was last run on 2026-10-17 on 3f4261f0
(run folders `2026-10-17-r12-<row>`). Each run is against the service heads named in its row, with `--service-db` for every
declared outbox. The 365-day consent cap steps on OF-01 came later; see the OF-01 row. This manifest says, per
alignment row, what a parity run compares today and what keeps `--cutover` from passing. The run evidence lives outside the repository (the run folders above; earlier
passes of round 12 sit in their `superseded-*` subfolders).

## Rows

| Row | Service(s) and head | Scenarios | Responses (M/I/R, shipped registry) | Domain events | Stored state |
|---|---|---|---|---|---|
| LP-01 | loan ac2e0d2 (+ customer 51d4270 outbox) | LN-01..LN-20 | 1/19/0 (run 2026-10-18-r13b-LP-01): the service answers the principal-only balance; `--cutover` fails only on proposed rules (INT-CURRENCY, INT-LN-PAYOFF-REFUSAL-STATUS) and LN-M01 needing the lane | compared (registered) | compared |
| LP-02 | loan ac2e0d2, backfill + legacy rows | LN-M01 | 1/20/0 PASSED in the lane run on loan ac2e0d2 (run 2026-10-18-r13b-LP-02, `--monolith-db`); derived fields ruled. Run 2026-10-18-r13-LP-02 (loan 0066431, principal-only backfill, Lending option (a)): 0/2/5 per loan step, REGRESSION on `$.outstandingBalance`, the legacy rows carrying principal plus interest on the open installments (b1 10800.00, c1 32400.00, d1 11999.97, f1 and f2 13200.00) against the service's unpaid principal (9000.00, 21600.00, 10000.00, 12000.00, 12000.00); the fully paid a1 and e1 match. That difference is pinned on both sides per loan step by INT-LN-MIGRATED-PRINCIPAL-ONLY (proposed); the user chose principal only (2026-10-18), so the rule waits on the lending squad's approval | compared (monolith emits none) | not applicable (read-only) |
| LP-05 | payments a0e08be (+ risk 2c3e02a, compliance 8af246d outboxes) | PM-01..PM-16 | 0/16/0; `--cutover` PASSED | compared (registered) | compared |
| CR-01 | customer 51d4270 | CU-01..CU-14 | 4/10/0 | compared (published) | compared |
| CR-02 | customer 51d4270, backfill + step 3a + legacy rows | CU-M01 | INTENTIONAL in the lane run (`--monolith-db`); derived fields ruled | compared (monolith emits none) | not applicable (read-only) |
| CR-04 | risk 2c3e02a | RK-01..RK-14 | 1/13/0 | compared (monolith emits none) | compared |
| CR-08 | compliance 8af246d | CP-01..CP-10 | 1/9/0 | compared (monolith emits none) | compared |
| OF-01 | consent 942336d | OF-CON-* | 1/8/0 on 2026-10-17, before the 365-day cap; against 942336d (90-day cap) OF-CON-04/expiry-within-365-days is now a REGRESSION until the 365-day consent build (13c7cf4, pending rework) deploys | compared (monolith emits none), consent outbox | compared |
| OF-02 | retail e911632 | `openfinance.yaml` | 3/6/0 | compared (none: no outbox) | not applicable |
| OF-03 | corporate f159b1c | `openfinance.yaml` | 5/4/0; also 5/4/0 without INT-OF-BFD-ENTITLEMENT-FROM-SCOPES (the explicit grant restores the monolith's masking) | compared (none: no outbox) | not applicable |
| OF-04 | payee 46c0f8c | `openfinance.yaml` | 1/4/0 | compared (monolith emits none), payee outbox | not compared (of.cop.confirm has no GET) |
| OF-05 | metadata 116378d | `openfinance.yaml` | 3/5/0 | compared (none: no outbox) | not applicable |
| OF-06 | products 2dfd3b8 | `openfinance.yaml` | 4/2/0 | compared (none: no outbox) | not applicable |
| OF-07 | ATM c984a5d | `openfinance.yaml` | 2/3/0 | compared (none: no outbox) | not applicable |
| LP-08 | mandates afb17b5 (+ consent 942336d) | `recurring-mandates.yaml` | 0/19/0 PASSED with the rule (run 2026-10-18-r13b-LP-08); 0/18/1 on afb17b5 before INT-VRP-COLLECTION-AMOUNT-AT-SCALE (run 2026-10-18-r13-LP-08): the service now answers and stores "25.00", so `collect~state` agrees; the remaining difference is the monolith echoing "25" on the 201, which that rule (proposed; `amountAtScale: 2`, so only an equal figure answered at AED's two decimals passes) accepts | compared (monolith emits none), mandate and consent outboxes | compared, except `vrp.mandate.revoke` (204, no body) |
| LP-09 | bulk 2788078 (+ consent 942336d) | `bulk-payments.yaml` | 0/18/0 | compared (monolith emits none), bulk and consent outboxes; D13's Expired seen in `read-expired` | not compared (bulk.file.upload*: the monolith's status GET advances the file on every poll) |
| LP-10 | request-to-pay 7eafdf2 | `request-to-pay.yaml` | 1/14/0 | compared (monolith emits none), request-to-pay outbox | compared for rtp.create; not for rtp.accept/reject (the monolith's 60 s status cache) |
| AC-01 | accounts ledger bb0728b | `accounts.yaml` | 0/11/0 PASSED with the shipped registry (run 2026-10-18-r13b-AC-01); the microsecond fix closed the timestamp-precision finding; `--cutover` fails only on proposed rules | compared (registered) | compared; `journal.post` on the ledger side only |

No row has an ORACLE_MISMATCH or a NOT_UNIFORM answer with the shipped registry. Closed on ledger bb0728b (run
2026-10-18-r13b-AC-01, 0/11/0): AC-01's ten round-12 regressions were one finding, 27 `STATE_NOT_PERSISTED` differences of the same shape on the ledger side (round-12 run, both registries):
the 201/200 answers to `account.open` and `journal.post` carry `openedAt` / `bookedAt` at nanosecond precision
(`2026-10-17T19:35:52.290569298Z`) while the read-back answers the stored `timestamptz` at microsecond precision
(`2026-10-17T19:35:52.290569Z`). No rule can accept a read-back that disagrees with its own side's answer; the
ledger should answer the instant it stores (truncate its clock to microseconds). Every event difference of the
row is explained: the eight `INT-EV-ACC-*` rules each fired exactly as pinned, and the ledger's per-currency
balance sum over all 17 accounts of the run was 0.0000 (checked by SQL beside the run, not by the harness).

## Round-12 review fixes (2026-10-17, run)

The review of the round-12 harness found that where the monolith emits none a service that writes no event at
all compared equal to nothing and passed (`--cutover` included). The fixes, each held by a test that failed on
the pre-fix commit: every step a count-pinned event rule covers now carries `expectServiceEvents: {name: count}`
(210 steps; `ShippedCatalogTest` ties each rule's steps to one) and a count other than that is
`SERVICE_EVENT_EXPECTED`, a REGRESSION no rule can accept; a step's event window opens before its `pauseMs`, the
next opens as the previous settles, and the settled scenario-end window is compared under `~end`; a
service-only event is reported leaf by leaf (`[i].key`, `[i].<field>`) and the three `INT-EV-ACC-COUNTERPARTY-*`
rules pin the clearing account, the posted amount and the currency per step; LP-09-D13 reads its consent after
the expiry in a step of its own (`read-expired`, `of.consent.get`), where INT-EV-OF-CONSENT-EXPIRED is now
pinned to that one step and D13's consent id; LP-09-D08 and D09 expect exactly one Rejected over the scenario
(INT-EV-BULK-FILE-REJECTED accepts it per window, `~end` included); the approved
INT-EV-LOAN-CUSTOMER-RESERVATION is narrowed to the disburse and payoff steps it was evidenced on (stepValues,
no widening); `state.yaml`'s `ignore` names the side it applies to (`vrp.payment.create`'s amount is now the
monolith's only); a read-back can no longer skip the services side; a called service `stores.yaml` does not
mention makes the facet not compared with that reason; OF-CON-01/authorize (refused 403) is no longer named by
INT-EV-OF-CONSENT-AUTHORIZED. The live results these change: every step with an expectation now fails if the
service writes none (or more); the counterparty legs fail on a wrong account or amount; D13's Expired must land
in `read-expired`'s window; the collection's stored amount is compared on the services side; AC-01's
`journal.post` and `account.open` responses show their events' leaves under the counterparty rules. The consent
service at 942336d (open-finance decision 4) adds `fullBalancesGranted` to its consent answers: accepted as
`false` on the nine OF-01 answers the 2026-10-17 run showed it on (INT-OF-CONSENT-FULL-BALANCES-GRANT-FLAG,
proposed); `true` stays ADDITIVE.

## Round-12 re-check fixes (2026-10-17, run)

The re-check of the round-12 fixes found that a rule pinning only an event's count accepted every key and field
leaf beneath it, so a disburse reserving the wrong amount on the wrong customer passed `--cutover` under the
approved INT-EV-LOAN-CUSTOMER-RESERVATION. Fixed, each held by a test red on the pre-fix commit
(`R12RecheckRegressionTest`): a rule accepts a service-only event's leaf only where it pins that leaf, an unpinned
leaf is a REGRESSION, and a VALUE rule pinning a count accepts no paired field difference; every event rule now
pins `[*].key` (`ShippedCatalogTest`), and the five approved ones (INT-EV-LOAN-CUSTOMER-RESERVATION,
INT-EV-SERVICE-CREDIT-CALLS, INT-EV-LOAN-DISBURSE-GUARD-CREATED, INT-EV-RISK-ASSESSED, INT-EV-CMP-SCREENED) are
narrowed with their approval unchanged. Pins from the scenarios and the service id classes: keys to the captured
ids (`${customerId}`, `${fileId}`, `${bulkConsentId}` / `${psuConsentId}` / `${consentId}`, `${mandateId}`,
`${accountId}`, the answered `${answered:$.loanId}`), the reservation and release to `CUST-12345678`, `10000.00`,
`USD`, CU-13's to `1000.00` AED, LN-18's created loan to `CUST-87654321`, `20000.00`, `USD`; the clearing
account's Opened carries `customerId` null (the ledger writes no holder for an internal account). Pinned by shape
or as a choice because no checkout at hand has the envelope factories at the heads above (unverified until the
first run): the assessment and screening keys on `payment.create` steps (`shape:prefixed-uuid`, `RISK-<uuid>` and
`CMP-<uuid>` from the id classes) and on `risk.assess` / `compliance.screen` steps as the answered
`${answered:$.assessmentId}` / `${answered:$.screeningId}`; the payee verification key (`shape:uuid` or
`shape:prefixed-uuid`); INT-EV-VRP-PAYMENT-ACCEPTED's key (`${mandateId}` or `${paymentId}`); the consent revoked
in LP-08-D08 (`${mandateId}`, the mandate holding the consent's id, or `${psuConsentId}`). Also fixed: the next
window starts where the previous settled read ended (no gap before a fresh watermark); the ephemeral workflow
dispatches the lending lane only by default; the self-parity run moved to a test fixture (`SelfParity`), out of
the harness API. The live results these change: a service-only event with a wrong key, amount or currency now
fails as a REGRESSION on every row, and a shape pin that does not fit the service's id form shows as a REGRESSION
on that step, never as a hidden pass.

## Registry

170 rules: 103 approved, 66 proposed, 1 pending_decision (the eight `INT-EV-ACC-*` rules, the thirteen open
finance and payment-capability event rules of round 12, the review-time INT-OF-CONSENT-FULL-BALANCES-GRANT-FLAG
and the round-13 INT-LN-PAYOFF-REFUSAL-STATUS, LN-11's 409 INVALID_LOAN_STATE after a payoff where the monolith
answers 500, INT-VRP-COLLECTION-AMOUNT-AT-SCALE, LP-08-S04's collection answered at the stored
currency scale, and INT-LN-MIGRATED-PRINCIPAL-ONLY, LN-M01's five open flat-rate loans answered principal-only
where the legacy rows carry principal plus interest, pinned on both sides per loan step, start proposed). The repository owner's round-11 answer
("accept all recommendations", 2026-10-17 19:14Z) approved 13 rules (approvedBy COPUR, approvedOn 2026-10-17) and
rejected the five loan schedule-balance rules (INT-LOAN-SCHEDULE-BALANCE, INT-LOAN-PRINCIPAL-PAYOFF,
INT-EV-LOAN-SCHEDULE-BALANCE, INT-EV-LOAN-PRINCIPAL-PAYOFF, INT-EV-LOAN-PRINCIPAL-PAYOFF-PAYMENT), which are
removed: the loan service must keep the monolith's principal-only balance, and until it does those differences
are regressions on LP-01. The thirteen round-12 event rules (INT-EV-OF-CONSENT-CREATED, -AUTHORIZED, -REVOKED,
-EXPIRED, INT-EV-OF-COP-VERIFIED, INT-EV-VRP-MANDATE-CREATED, -REVOKED, INT-EV-VRP-PAYMENT-ACCEPTED,
INT-EV-BULK-FILE-ACCEPTED, -REJECTED, INT-EV-RTP-CREATED, -ACCEPTED, -REJECTED) pin each service event to exactly
one per accepted step; eleven were seen exactly so on the 2026-10-17 runs; the two timing-dependent ones (the
consent expiry sweep's Expired, the bulk processor's Rejected) are, since the review fixes, pinned to D13's
`read-expired` step and to one per scenario over every window. The one pending_decision rule (INT-OF-BFD-ENTITLEMENT-FROM-SCOPES) expires 2026-11-08; after that
date the registry refuses to load until it is decided.

## Why `--cutover` still fails

1. Unapproved rules and the rejected schedule balance: most rows still use at least one proposed or
   pending_decision rule (INT-CURRENCY and INT-LP02-CURRENCY on the loan rows, INT-CURRENCY-CUSTOMER and
   INT-CR02-KYC-MIGRATED on the customer rows, the INT-ACC-* and INT-EV-ACC-* rules on AC-01, the INT-EV-OF-*,
   INT-EV-VRP-*, INT-EV-BULK-* and INT-EV-RTP-* rules on OF-01, OF-04 and LP-08/09/10,
   INT-OF-BFD-ENTITLEMENT-FROM-SCOPES on OF-03, INT-LN-PAYOFF-REFUSAL-STATUS on LP-01 and
   INT-LN-MIGRATED-PRINCIPAL-ONLY on LP-02). Loan ac2e0d2 answers the principal-only balance, so LP-01 has no
   regression left; migrated flat-rate loans are backfilled principal-only (the user's choice), which the LP-02 rule
   records until the lending squad approves it.
2. Events are mapped for every row since round 12 (AC-01 through the ledger outbox; the open-finance contexts and
   LP-08/09/10 under `monolithEmitsNone`), and the review fixes (expectations, the end window, the leaf pins) ran in
   the final round-12 runs on 3f4261f0, but every round-12 event rule is still proposed.
3. Stored state is not compared where a write has no read-back in `state.yaml`: `of.cop.confirm` (no GET),
   `bulk.file.upload*` (the monolith's status GET advances processing), `vrp.mandate.revoke` (204, no body),
   `rtp.accept` and `rtp.reject` (the monolith's cached status read). AC-01's state is compared and agrees on
   ledger bb0728b (the timestamp-precision finding above is closed).
4. No run has used a fresh ephemeral environment yet.

## Open items from round 12

- Events written between step windows were not compared: on the 2026-10-17 run the bulk processor wrote
  `Payments.BulkFile.Rejected.v1` and the consent service's expiry sweep (PT1M) wrote LP-09-D13's one
  `OpenFinance.Consent.Expired.v1` between or after steps, so no step saw them. Fixed in the harness (windows
  open before a pause, chain, and a settled `~end` window closes the scenario) and in the catalog (D13's
  `read-expired` step; D08/D09 expect one Rejected per scenario); the first run after the fix must confirm the
  Expired lands in `read-expired`'s window (the consent service's read path saves the EXPIRED status; whether
  that save writes the outbox row could not be confirmed from the checkout at hand) and the Rejected in one of
  D08's and D09's windows.
- The thirteen open-finance and payments event rules of round 12 are proposed, not approved; the per-row results
  above say what each run saw. Owners: open finance squad; lending and payments squad.
- The OF-02, OF-03 and OF-05 rows (Mongo-backed, read-only, no outbox) were not run in round 12; OF-06 and OF-07
  show what they would: events compared with the basis "none: monolith emits none, no outbox declared".
- Monolith finding (self-parity, LP-08-S04 and LP-08-D09): `vrp.payment.create` echoes the instructed amount as
  sent (`"25"`, `"10.001"`) and its GET shows it at the currency scale (`"25.00"`, `"10.00"`), so the monolith
  stores an amount other than the one it accepted in D09. The read-back leaves `$.Data.InstructedAmount.Amount`
  and `$.Meta.IdempotencyReplay` out (state.yaml); the rest of the collection is compared. The services answer
  400 to D09 (INT-VRP-COLLECTION-DECIMALS-400); the monolith's silent rounding is for the recurring mandates
  squad to confirm as a defect.

## Not covered

- Kafka consumer effects and the dead-letter path; service-internal tables (schedules, ledgers) beyond what a
  read-back answers. The ledger's per-currency zero-sum invariant (sum of `booked_balance` per currency is 0) has
  no harness hook yet; the round-12 run checked it by SQL beside the run.
- CR-05 and CR-09 (risk and compliance data splits): archive-only, no HTTP read path.
- An empty registry no longer loads: the migrated scenarios cite their derivation rules. Run a "without rules"
  comparison with a registry that keeps only the match-less rules.
