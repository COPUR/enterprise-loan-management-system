# Deprecated Root: bank-wide-services

This root is deprecated and frozen for new feature development.

Use canonical module locations instead:

1. Domain code: `*-context/`
2. Deployable runtime services: `services/`
3. Shared foundations (canonical target for `bank-wide-services/`): `common/`, `shared-infrastructure/`, `shared-kernel/`

Canonical ownership & resolution record (`ST-017` / `ELMS-10`): owned by **Platform Engineering** (supporting: **Architecture Board**); see `docs/architecture/MODULE_OWNERSHIP_MAP.md` and `governance/folder-ownership-mapping.yaml`.

Any change under `bank-wide-services/` requires explicit architecture approval and migration rationale in the PR.
