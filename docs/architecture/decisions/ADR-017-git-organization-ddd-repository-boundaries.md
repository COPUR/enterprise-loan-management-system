# ADR-017: Git Organization and DDD Repository Boundaries

## Status

Accepted - 2026-08-03

## Context

The current monorepo contains core banking, Open Finance, integration, platform, and Islamic finance modules with different package namespaces and maturity levels. Historical transformation documents proposed repositories but do not match current GitHub state. Splitting repositories by technical layer would create distributed coupling, while retaining all deployables in one repository prevents independent ownership, scaling, release, and regulatory evidence.

## Decision

1. Use one GitHub organization, default login `fintechbankx`, with private repositories and a portfolio-level GitHub Project.
2. Create one service repository per independently deployable bounded context. Keep domain, application, and infrastructure layers together.
3. Use `com.fintechbankx.<domain>.<context>` as the target Java namespace. Preserve external API and event contracts during package migration.
4. Provision the 18 Open Finance services identified by the decomposition architecture, plus three core-banking services and separately owned platform, plugin, contract, shared-library, and governance repositories.
5. Give each service exclusive data authority, deployment artifacts, service identity, event namespaces, SLOs, runbooks, and release lifecycle.
6. Permit shared code only for stable technical primitives. Domain policy is duplicated deliberately or exposed through contracts instead of being centralized.
7. Make `governance/github/organization-topology.yaml` the machine-readable source of truth and validate it with tests before remote provisioning.
8. Provision repositories idempotently and in waves. Repository creation does not transfer production authority; cutover requires shadow traffic, reconciliation, rollback, and regulatory evidence.

## Consequences

Positive:

- Repository ownership matches business ownership and deployment boundaries.
- Teams can release, scale, secure, and audit services independently.
- Data and event ownership become explicit and machine-validated.
- Platform and contract repositories evolve independently without leaking domain frameworks into aggregates.

Costs:

- Cross-repository changes require contract-first sequencing and consumer compatibility windows.
- Build conventions, dependency updates, and security controls require organization-wide automation.
- Package migration and history extraction must be performed in controlled waves.
- An organization owner must establish billing, identity, teams, rulesets, and GitHub authentication before provisioning can run.

## Rejected Alternatives

- One repository per hexagonal layer.
- One repository per aggregate or Kafka topic.
- A permanent monorepo containing every independently deployed service.
- Shared databases or a shared domain-model library between bounded contexts.
- Creating repositories under a personal namespace and treating that as organization governance.

## Verification

- `npm --prefix tools/validation-node test`
- `npm --prefix tools/validation-node run topology:validate`
- `npm --prefix tools/validation-node run topology:plan`
- `bash tools/validation/validate-github-ddd-topology.sh`
- Remote organization, team, repository, Project, ruleset, and security-control audits after provisioning
