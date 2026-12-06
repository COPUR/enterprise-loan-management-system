# ADR-018: Digital Dirham Wallet Tier Placeholder Limits (Twelve-Factor Configuration)

- **Status:** Accepted (MVP-2 / `CB-J2-FUND`)
- **Date:** 2026-12-06
- **Context:** `COPUR/enterprise-loan-management-system` (`amanahfi-platform/cbdc-journeys`), Kaneo `[MVP2-CBDC]` (`ELMS-49`)

## Context & Problem Statement

CBUAE has **not** published final numeric retail Digital Dirham (`CB-02` / `CB-03`) wallet KYC tier limits in public regulatory specifications. Hardcoding tier caps in acceptance tests or domain logic blocks Twelve-Factor configurability and risks drifting when central-bank compliance limits are finalized.

## Decision

1. **Externalized Twelve-Factor Limits (`CbdcTierLimitsProperties`):**
   - Bind all KYC tier holding, per-transaction, daily, and offline limits under `amanahfi.cbdc.journeys.tier-limits.tiers.<TIER>` in `application.yml`, populated exclusively via `CBDC_JOURNEYS_TIER_<1..4>_*` environment variables (`docker-compose.cbdc-mvp.yml` / runtime env).
   - Expose read-only configured limits via authenticated `GET /api/v1/cbdc/journeys/config/tier-limits` so UI clients and acceptance suites assert behaviour dynamically against configured limits rather than hardcoded numbers.
2. **Clearly Labelled Placeholder Defaults (AED minor units / fils, `1 AED = 100 fils`):**
   - `TIER_1` (Basic e-KYC): `maxHoldingMinor=50000` (500 AED), `perTxCapMinor=10000` (100 AED), `dailyCapMinor=25000` (250 AED), `offlineCapMinor=5000` (50 AED).
   - `TIER_2` (Standard e-KYC): `maxHoldingMinor=250000` (2,500 AED), `perTxCapMinor=50000` (500 AED), `dailyCapMinor=150000` (1,500 AED), `offlineCapMinor=25000` (250 AED).
   - `TIER_3` (Enhanced KYC): `maxHoldingMinor=2500000`, `perTxCapMinor=500000`, `dailyCapMinor=1500000`, `offlineCapMinor=100000`.
   - `TIER_4` (Institutional / Commercial): `maxHoldingMinor=50000000`, `perTxCapMinor=10000000`, `dailyCapMinor=25000000`, `offlineCapMinor=500000`.
3. **Strict Holding-Limit Refusal on `CB-J2-FUND`:**
   - Direct funding (`POST /api/v1/cbdc/journeys/wallets/{walletId}/fund`) checks `balanceMinor + amountMinor <= tiers.<tier>.maxHoldingMinor` **before** debiting the linked deposit account or crediting the CBDC wallet, refusing excess funding with `HTTP 422` RFC 9457 `holding_limit_exceeded` and zero ledger movement.

## Consequences

- Acceptance tests and UI clients must read `GET /api/v1/cbdc/journeys/config/tier-limits` rather than hardcoding numeric caps.
- Before production CBUAE go-live, Risk & Compliance must override `CBDC_JOURNEYS_TIER_*` environment variables with final gazetted CBUAE limits.
