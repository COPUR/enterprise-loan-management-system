# Growing the Gherkin suite with TOGAF ADM cycles

Ali, t97u (5 Dec 2026, 15:33 Asia/Dubai): "Create more Gherkins iteratively according to TOGAF ADM steps practices."
Status: iteration 1 written on the Mac (not committed). Owners add it to their acceptance-suite branches (see the Orchestrator addendum).

## 1. The idea in one paragraph

Each MVP increment is one pass through the ADM. Every phase leaves behind executable scenarios, not only documents, so architecture decisions are tested the same way the journeys are. Journeys stay bounded inside one product family (t65u), and the product strategy stays local-first and build-not-buy. The wording below is our own summary of the method; it does not quote the TOGAF standard.

## 2. What each phase contributes

| Phase | Question it answers for us | Scenarios it yields | Tag |
|---|---|---|---|
| Preliminary | Which principles must never break? | Guardrails: journeys stay inside the family, consent checks fail closed, human signature and publish gates, per-agent kill switch, local-first models | `@adm-prelim` |
| A Architecture Vision | Which value stream and stakeholder concern does the MVP serve? | Outcome scenarios a stakeholder would recognise (customer sees all consents, borrower sees full cost, Sharia board sees the rule version, editor sees the production status) | `@adm-a` |
| B Business | Which processes, rules, roles and business events apply? | Rule and role scenarios (roles that may not pay, limits, single acceptance, fixed murabaha price, audited approvals) | `@adm-b` |
| C Information Systems: data | Who owns the data, how far may it travel, how long is it kept? | Consent-scoped access, PII masking in logs and events, erasure that keeps the audit trail, pseudonymity | `@adm-c` |
| C Information Systems: application | Are the API and event contracts respected? | CloudEvents envelope on every event, idempotent commands, event payloads that match the contract | `@adm-c` |
| D Technology | Does the platform meet its objectives? | p95 under 300 ms for synchronous reads, mTLS at the gateway, outbox survives a broker outage, traces carry agent.id / consent.id / mandate.id, no secret leaks, retry and dead-letter, rate budgets, local model runtime | `@adm-d` |
| E Opportunities and Solutions | Build or buy for each sub-product? | Build-not-buy triggers as tests (a 5-minute video renders locally in under 60 minutes; no external TTS or video service) | `@adm-e` |
| F Migration Planning | In which transition architecture does each capability land? | No separate scenarios: the `@mvp-vX.Y` tag is the transition architecture. v0.1 = thinnest journey, v0.2 = rules + NFRs that make it shippable, v0.3 = compensation and extensions, v0.4 = autonomy | (`@mvp-v*`) |
| G Implementation Governance | Does the build conform to the architecture contract? | Provider verified against its OpenAPI file, events validated against AsyncAPI, a contract must exist, domain layer free of adapters (ADR conformance), gate files and the shippability score | `@adm-g` |
| H Change Management | Can the architecture change without breaking consumers? | Backward compatibility against the last released contract (oasdiff, per the business-architecture mandate), release toggles per use case, deprecation notices | `@adm-h` |
| Requirements Management | Is every scenario traced to a requirement? | No scenarios: `@UC-*` tags, `traceability.csv` (with the `adm_phase` column) and the phase x family matrix | (`@UC-*`) |

Rules for every ADM scenario:
- Same location and tags as the MVP suite: `<family>/adm/*.feature`, `@mvp @<family>`, one of `@p0/@p1/@p2`, one `@mvp-vX.Y`, `@UC-*`, plus exactly one `@adm-<phase>`; `@gap` where the code or contract is missing.
- Only real repos, contract files and topics, cited in comments. No invented endpoints; where a contract is missing, the scenario asserts that it must exist and is tagged `@gap`.
- Steps come from the shared v1.1 library (`steps/common_steps.py` plus one file per family).

## 3. Iteration 1 (now): transition architectures v0.1 and v0.2

Priority was Phases B, C, D and G (they make v0.1/v0.2 shippable), then A, H and Preliminary.

| Family | ADM scenarios (expanded) | prelim | A | B | C | D | E | G | H |
|---|---|---|---|---|---|---|---|---|---|
| OPF | 16 (20) | 2 | 1 | 2 | 3 | 4 | - | 2 (5) | 2 (3) |
| CBDC | 11 (11) | 1 | - | 3 | 2 | 2 | - | 2 | 1 |
| LEND | 12 (16) | 1 | 1 | 2 | 2 | 3 | - | 2 (6) | 1 |
| EVPNC | 12 (12) | 1 | - | 2 | 3 | 2 | - | 3 | 1 |
| DEN | 12 (12) | 1 | 1 | 2 | 2 | 3 | 1 | 1 | 1 |
| MSF | 10 (10) | 2 | 1 | 2 | 1 | 1 | - | 2 | 1 |
| Total | 73 (81) | 8 | 4 | 13 | 13 | 15 | 1 | 12 (19) | 7 (8) |

Version placement: G-phase contract checks that guard v0.1 are `@mvp-v0.1 @p1`; everything else is v0.2 or later, so the v0.1 P0 bar the owners are wiring today is unchanged. The new P1 checks do enter the v0.1 weighted score.

## 4. Later cycles

| Iteration | Transition architecture | Starts when (trigger) | Phases and scenarios it adds |
|---|---|---|---|
| 2 | v0.3 | The family's v0.2 is shippable (score.py), or a Phase H change request raised by an architect or Ali | **B:** saga compensation rules for each money movement (VRP refund windows, BNPL dunning steps, murabaha early settlement rebate, EV capture release timing). **C:** retention and erasure per data class with the data-architect's retention table; data lineage from event to dashboard; DEN topic versioning (`news.raw.ingested` to a `.v1` name). **D:** failover of Postgres/Kafka/Redis in Testcontainers (container kill), consumer lag and DLQ alarms, scaling of render and collection jobs. **G:** AsyncAPI checks for OPF and CBDC once the contracts exist; ADR conformance per repo (hexagonal rules) for every family; dashboard contract (t89u) per product. **H:** deprecation and sunset policy per contract, release toggles for every v0.3 capability. **A:** dashboard outcome scenarios per product and sub-product (t89u). |
| 3 | v0.4 | v0.3 shippable, or a new regulation or platform change (for example CBUAE tier values, AFIR price rules, a social platform API change) | **Preliminary:** autonomy guardrails for agents (reply agent, publishing agent, payment agent): human approval thresholds, kill switch drills. **E:** build-not-buy re-check for each sub-product with the measured cost and runtime (paid service only when the local trigger fails). **D:** sustained load and soak (for example 1 hour at target rate) and energy/time budget of the local media pipeline. **G:** release-readiness gate as a scenario (score >= 90%, P0 100%, gates.json true) per family. **H:** two-version compatibility (consumers on N-1 keep working), contract changelog from oasdiff published to ASP. |
| Any | any | A Phase H change request (contract change, new regulation, incident) | Re-enter the ADM at the phase the change touches; add or update scenarios there; re-score the affected versions. |

## 5. How to run

- Lint: `gherkin-lint -c .gherkin-lintrc $(find . -name '*.feature')` (the config now allows `@adm-<phase>`).
- Dry-run: `behave --dry-run -f json -o reports/dryrun-behave.json .` (behave collects `<family>/adm/` recursively).
- Stubs: `python tools/steplib.py --legacy <v1.0 copy> --gen`.
- Traceability: `python tools/gen_trace.py` (adds `adm_phase` and the phase x family matrix).
- Score: `python tools/score.py --by-phase reports/<results>.json` (adds the ADM-phase table; the shippability rule is unchanged).
