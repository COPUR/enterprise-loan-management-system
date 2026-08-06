# Documentation Current-State Audit

Audit date: 2026-08-03

Scope: All tracked Markdown and PlantUML files on `codex/ddd-repository-topology`

## Decision

The documentation set is governed as two classes:

1. **Current documents** describe the implemented repository baseline, active architecture, current delivery state and operational controls. They must pass strict local-reference and baseline validation.
2. **Historical documents** preserve dated migrations, experiments and transformation evidence. Older versions and completion claims remain historical facts, not current runtime or production-readiness assertions.

Executable configuration and machine-readable governance override narrative text when they conflict.

## Authoritative Baseline

| Concern | Current repository declaration | Authority |
|---|---|---|
| Java | 26 | `build.gradle`, convention plugins |
| Gradle | 9.6.1 | `gradle/wrapper/gradle-wrapper.properties` |
| Spring Boot | 4.1.0 | `gradle/libs.versions.toml`, `buildSrc/build.gradle` |
| Spring Cloud | 2025.1.2 | `gradle/libs.versions.toml` |
| Hibernate | 7.4.1.Final | `gradle/libs.versions.toml` |
| Spring Kafka | 4.1.0 | `gradle/libs.versions.toml` |
| Debezium Connect | 3.6.0.Final | Compose definitions and ADR-016 |
| Organization topology | 34 repositories, 11 teams | `governance/github/organization-topology.yaml` |
| Delivery portfolio | Five organization projects, 54 canonical execution stories | `governance/github/program-projects.json` |

The word “latest” in this audit means latest declared and implemented in this repository. It is not a claim that every dependency is the newest release available on the internet.

## Findings

The initial automated inventory found 343 tracked Markdown/PlantUML files and 150 missing local references. Root causes were:

- Obsolete indexes linked to planned documents that never existed.
- Current guides still described Java 21/23, Gradle 8/9.3 and Spring Boot 3.
- Broad production-ready/all-green claims conflicted with current cutover and organization-control gates.
- Generated-diagram links remained after the rendered assets were removed or moved.
- Relative links in nested guides were written as if the file lived at repository root.

## Remediation

- Rebuilt the root, documentation, enterprise architecture and diagram indexes from tracked files.
- Replaced the technology radar, architecture catalogue, project status and testing guide with evidence-backed current versions.
- Updated active module/service guides to Java 26, Gradle 9.6.1 and Spring Boot 4.1 where applicable.
- Reclassified Java 21/23/24 and Gradle 8 migration material as historical evidence.
- Removed unconditional repository-level production-readiness claims from current documents.
- Added a tested documentation audit for tracked Markdown/PlantUML links and current-document existence.
- Added `governance/documentation/current-baseline.json` as the machine-readable currency contract.

## Current Disposition

- Final automated inventory after the C4 refresh: 345 tracked Markdown/PlantUML files and zero broken local references.
- Strict current-document result: zero missing documents, stale forbidden baseline markers or broken local references.
- Technology-stack PlantUML and its rendered SVG were regenerated together for the Java 26/Boot 4.1/Gradle 9.6.1 baseline.
- The governed C4 model now includes explicit context, container, representative component, Kubernetes/OpenShift deployment, hexagonal DDD, and cross-platform ecosystem views with synchronized SVG renders.
- Architecture baseline: current and indexed.
- Build/runtime documentation: aligned to repository configuration.
- Delivery status: explicitly not production-ready as a whole.
- Target repository cutovers: `Not Started`.
- Historical migration/output documents: retained for auditability, not current authority.
- Current-document local links: enforced by the strict audit command.

## Validation

```bash
node tools/validation-node/src/bin/documentation-audit.mjs --strict
npm --prefix tools/validation-node test
npm --prefix tools/validation-node run topology:validate
```

The repository-wide report checks historical and current records, while strict failure additionally enforces the current-document currency contract. Any document promoted into `currentDocuments` must have zero broken local references and no forbidden stale baseline markers before merge.

## Maintenance Rules

1. Update the baseline manifest whenever Java, Gradle, Spring or organization authority changes.
2. Add active documents to `currentDocuments`; add genuinely dated evidence roots to `historicalDocumentRoots`.
3. Never “fix” a historical record by rewriting the version or status that was true on its recorded date.
4. Add a superseded/current-state notice when a historical document could be mistaken for active guidance.
5. Run the strict audit in CI for documentation changes.
6. Do not claim production readiness without current build, security, performance, recovery, reconciliation and human approval evidence.
