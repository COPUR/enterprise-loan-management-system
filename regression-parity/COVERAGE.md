# Parity coverage manifest

Round 11, 2026-10-17. Harness and catalog at the commit that adds this file; last parity runs on the frozen
build c9fb6b67 (later commits change documentation and a registry comment only). This manifest says, per
alignment row, what a parity run compares today and what keeps `--cutover` from passing. The run evidence
lives outside the repository (run folders named `2026-10-17-r11-frozen-<row>`).

## Rows

| Row | Service(s) and head | Scenarios | Responses (M/I/R, shipped registry) | Domain events | Stored state |
|---|---|---|---|---|---|
| LP-01 | loan b7fdcf4 (+ customer outbox) | LN-01..LN-20 | 1/19/0 | compared (registered) | compared |
| LP-02 | loan b7fdcf4, backfill + legacy rows | LN-M01 | runnable with `--monolith-db`; all derived fields ruled | compared (monolith emits none) | not applicable (read-only) |
| LP-05 | payments 48da9ad (+ risk, compliance outboxes) | PM-01..PM-16 | 0/16/0 | compared (registered) | compared |
| CR-01 | customer 3f00794 | CU-01..CU-14 | 4/10/0 | compared (published) | compared |
| CR-02 | customer 3f00794, backfill + step 3a + legacy rows | CU-M01 | runnable with `--monolith-db`; all derived fields ruled | compared (monolith emits none) | not applicable (read-only) |
| CR-04 | risk 89243a9 | RK-01..RK-14 | 1/13/0 | compared (monolith emits none) | compared |
| CR-08 | compliance d487961 | CP-01..CP-10 | 1/9/0 | compared (monolith emits none) | compared |
| OF-01 | consent eb908f9 | OF-CON-* | 1/8/0 | not compared (context not in `events.yaml`) | not compared (no read-back for consent writes) |
| OF-02 | retail bde8250 | `openfinance.yaml` | 3/6/0 | not compared | not applicable |
| OF-03 | corporate 2fbef8a | `openfinance.yaml` | 4/5/0 | not compared | not applicable |
| OF-04 | payee 0fe7dfb | `openfinance.yaml` | 2/3/0 | not compared | not compared (no read-back for of.cop.confirm) |
| OF-05 | metadata 220e8c6 | `openfinance.yaml` | 3/5/0 | not compared | not applicable |
| OF-06 | products 5ce2fe9 | `openfinance.yaml` | 4/2/0 | not compared | not applicable |
| OF-07 | ATM 754e4b9 | `openfinance.yaml` | 2/3/0 | not compared | not applicable |
| LP-08 | mandates 3baec66 (+ consent) | `recurring-mandates.yaml` | 5/14/0 | not compared | not compared (no read-back for mandate writes) |
| LP-09 | bulk 0a1ec00 (+ consent) | `bulk-payments.yaml` | 3/15/0 | not compared | not compared (no read-back for bulk writes) |
| LP-10 | request-to-pay d7a0660 | `request-to-pay.yaml` | 3/12/0 | not compared | not compared (no read-back for rtp writes) |
| AC-01 | accounts ledger 2db7a04 | `accounts.yaml` | 0/11/0 | not compared (context not in `events.yaml`) | not compared (no read-back for account.open, journal.post) |

No row has a regression, an ORACLE_MISMATCH or a NOT_UNIFORM answer with the shipped registry.

## Registry

150 rules: 90 approved, 54 proposed, 6 pending_decision. The six pending_decision rules
(INT-LOAN-SCHEDULE-BALANCE, INT-LOAN-PRINCIPAL-PAYOFF, INT-EV-LOAN-SCHEDULE-BALANCE,
INT-EV-LOAN-PRINCIPAL-PAYOFF, INT-EV-LOAN-PRINCIPAL-PAYOFF-PAYMENT, INT-OF-BFD-ENTITLEMENT-FROM-SCOPES) expire
2026-11-08; after that date the registry refuses to load until each is decided.

## Why `--cutover` still fails

1. Unapproved rules: every row except LP-05's responses uses at least one proposed or pending_decision rule.
2. Events are not compared for the open-finance contexts, LP-08/09/10 and AC-01 (no recorder or outbox mapping
   for them yet).
3. Stored state is not compared where a write has no read-back in `state.yaml` (open finance, LP-08/09/10,
   AC-01).
4. No run has used a fresh ephemeral environment yet.

## Not covered

- Kafka consumer effects and the dead-letter path; service-internal tables (schedules, ledgers) beyond what a
  read-back answers.
- CR-05 and CR-09 (risk and compliance data splits): archive-only, no HTTP read path.
- An empty registry no longer loads: the migrated scenarios cite their derivation rules. Run a "without rules"
  comparison with a registry that keeps only the match-less rules.
