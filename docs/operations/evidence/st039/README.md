# ST-039 Evidence Store

This folder stores generated evidence logs for ST-039 resilience drills.

## Expected Artifacts

- `ST039-DRILL-A-<timestamp>.md`
- `ST039-DRILL-B-<timestamp>.md`
- `ST039-DRILL-C-<timestamp>.md`

## Generation

Run:

```bash
scripts/operations/st039/run-all-st039-drills-local.sh
```

or execute each drill script separately.

## Scope Note

Artifacts in this folder are local/staging execution evidence and must not include credentials, personal identifiers, or machine-specific file system paths.
