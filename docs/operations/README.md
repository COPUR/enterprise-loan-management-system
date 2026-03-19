# Operations Documentation

## Purpose

This directory contains production-operational runbooks, drill procedures, and evidence templates for resilience execution.

## ST-039 Cell Pilot Artifacts

- `ST-039_DRILL_A_IDENTITY_DEGRADATION_RUNBOOK.md`
- `ST-039_DRILL_B_EVENT_LAG_RUNBOOK.md`
- `ST-039_DRILL_C_AZ_DISRUPTION_RUNBOOK.md`
- `ST-039_DRILL_EVIDENCE_TEMPLATE.md`
- `evidence/st039/README.md`
- `ST-039_LOCAL_EXECUTION_LOG_2026-03-19.md`

## Automation Scripts

- `scripts/operations/st039/run-drill-a-identity-degradation.sh`
- `scripts/operations/st039/run-drill-b-event-lag.sh`
- `scripts/operations/st039/run-drill-c-az-disruption.sh`
- `scripts/operations/st039/run-all-st039-drills-local.sh`

## Usage Rule

1. Execute each drill in a controlled change window.
2. Capture evidence using the shared template.
3. Store signed evidence links in the ST-039 execution tracker.
