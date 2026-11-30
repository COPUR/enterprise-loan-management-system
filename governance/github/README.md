# GitHub Organization Governance

This directory is the declarative source for the private `fintechbankx` GitHub organization, its DDD-aligned repositories, and its portfolio and execution projects.

## Authorities

| File | Authority |
|---|---|
| [`organization-topology.yaml`](organization-topology.yaml) | Organization settings, teams, 34 repositories, ownership, data/event authority, extraction source, migration wave, and portfolio Project README |
| [`program-projects.json`](program-projects.json) | Four execution Projects, their README content, epic allocation, and evidence-based status overrides |
| [`open-finance-adm-backlog.json`](open-finance-adm-backlog.json) | ADM transition backlog items ST-043 through ST-054 |
| [`../../docs/GENERAL_BACKLOG.md`](../../docs/GENERAL_BACKLOG.md) | Canonical epic and story backlog |

The `fintechbankx/.github` organization profile and each governed repository README are generated from the topology. Do not edit generated remote README content as a separate authority; update the manifest or renderer and reconcile it.

## README Coverage

The reconciliation workflow maintains:

- the member-visible organization profile and repository catalogue;
- the portfolio README for `Open Finance DDD Microservices Transformation`;
- four execution Project READMEs;
- one responsibility, architecture, reliability, security, deployment, and cutover README in each of the 34 governed repositories.

All generated READMEs state that `COPUR/enterprise-loan-management-system` remains source authority and that production cutover is `Not Started` until evidence and human approvals are complete.

## Validate

```bash
bash tools/validation/validate-github-ddd-topology.sh
cd tools/validation-node && npm test
```

## Reconcile

GitHub writes require organization-owner authorization with `repo`, `read:org`, `admin:org`, `project`, and `workflow` scopes plus an exact organization confirmation.

```bash
node tools/validation-node/src/bin/github-ddd-topology.mjs govern \
  --org fintechbankx \
  --confirm-org fintechbankx

node tools/validation-node/src/bin/github-ddd-topology.mjs program-projects \
  --org fintechbankx \
  --confirm-org fintechbankx
```

The operation is idempotent. It compares canonical Git blob identities and updates managed files only when their generated content differs. Repository provisioning or reconciliation never advances a cutover or production gate.
