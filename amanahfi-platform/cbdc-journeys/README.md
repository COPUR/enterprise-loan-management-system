# AmanahFi Digital Dirham Agent Journeys (`amanahfi-platform/cbdc-journeys`)

Bounded-context implementation of Digital Dirham autonomous agent journeys **`CB-J1..J4`** (`ELMS-35`) inside the **Digital Currency (`CBDC`)** family (`amanahfi-platform`). Zero cross-family runtime dependencies (`LEND`, `OPF`, `EVPNC`, `DEN`, `MSF`).

## 1. Point of View and Value Pitch

- **Who it serves:** AmanahFi LFI CBDC operators, enterprise/government treasury agents, and Digital Business Person workflows executing bounded CBDC journeys under explicit mandate caps and HITL controls.
- **Journeys delivered:**
  1. **`CB-J1` Wallet Onboarding & Funding (`CB-02`, `CB-03`):** Opens tiered Digital Dirham wallets (`TIER_1`..`TIER_4`), funds from linked LFI deposit accounts, and automatically sweeps over-limit amounts back via reverse waterfall.
  2. **`CB-J2` Pay & Get Paid (`CB-04`, `CB-05`, `CB-06`):** Executes merchant QR payments (`QR_MERCHANT`), P2P transfers (`P2P`), and offline fallback sync (`OFFLINE_SYNC`) strictly within per-tx, daily, and offline minor-unit caps.
  3. **`CB-J3` Programmable Disbursement (`CB-07`, `CB-08`):** Executes both agent-mandated HITL-gated conditional disbursements (`/cb-j3/disbursements`) and direct FAPI 2.0 `DPoP` Digital Dirham programmable escrow/voucher contracts (`/programmable/escrows/**`) and atomic G2P/payroll batches (`/g2p/disburse`).
  4. **`CB-J4` Cross-Border mBridge PvP (`CB-09`, `CB-12`):** Executes time-bounded FX quotes (`/mbridge/fx-quotes`) and atomic multi-currency PvP settlement (`/mbridge/pvp/settle`) via dry-run or participant mBridge gateway with Digital Dirham "do no harm" domestic `AED`-leg enforcement, real-time sanctions screening (fail-closed wallet freeze + `cbdc.wallet.freeze.audited.v1`), and `cbdc.crossborder.settled.v1` emission.
  5. **Tokenised Deposits & Asset DvP (`CB-10`, `CB-11`):** Supports bidirectional `CBDC <-> tokenised deposit` interoperability (`/tokenised-deposits/convert`, `cbdc.tokenised.deposit.{minted,redeemed}.v1`) and atomic Delivery-versus-Payment settlement for tokenised funds/MMFs (`/dvp/settle`, Ensemble custody gateway + fail-closed rollback + `cbdc.dvp.settled.v1`).
  6. **Non-Resident Tourist Wallet & Controlled Privacy (`CB-13`, `CB-14`):** Onboards non-resident visitors via Passport KYC into lower-tier `TIER_1` wallets with border expiry (`/tourist-wallets`, `/tourist-wallets/{walletId}/defund-exit`, `cbdc.wallet.tourist.{created,defunded}.v1`) and enforces small-value controlled pseudonymity (`CBDC_JOURNEYS_PRIVACY_SMALL_VALUE_THRESHOLD_MINOR`) alongside regulator-only threshold traceability (`/privacy/pseudonymous-pay`, `/privacy/audit/{transferId}`, `cbdc.privacy.payment.settled.v1`).
  7. **24/7 CeBM Interbank Settlement & CBUAE Supervisory Observer (`CB-16`, `CB-17`):** Settles 24/7 out-of-hours interbank obligations in tokenised central bank money across distinct LFI wallets (`/interbank/settle`, `cbdc.interbank.settled.v1`) and captures real-time CBUAE observer metrics covering circulation, frozen wallets, and near-limit thresholds (`CBDC_JOURNEYS_SUPERVISORY_NEAR_LIMIT_RATIO_BPS`, `/supervisory/observer-report`, `/supervisory/summary`, `cbdc.supervisory.reported.v1`).
  8. **Sharia-Compliant CBDC Screening (`CB-15`):** Enforces riba-free Sharia board rules (`CBDC_JOURNEYS_SHARIA_BOARD_RULE_ID`, `CBDC_JOURNEYS_SHARIA_PROHIBITED_MCCS`, `CBDC_JOURNEYS_SHARIA_PROHIBITED_PURPOSES`) before settling CBDC transfers (`/sharia/screen-transfer`, `cbdc.sharia.settled.v1`).

## 2. Exposed Services and Contracts

| Service | Interface | Version | Exposure | Spec | ASP Catalog |
|---|---|---|---|---|---|
| `cbdc-journeys-api` | REST (FAPI 2.0 `DPoP` + `@PreAuthorize`) | `1.0.0` | Internal / LFI Partner | [`contracts/cbdc-journeys-openapi.yaml`](contracts/cbdc-journeys-openapi.yaml) (`OpenAPI 3.1.0`) | Tracked in [`api-manifest.yaml`](api-manifest.yaml) |
| `cbdc-journeys-events` | Kafka CloudEvents `1.0` | `1.0.0` | Family-local (`cbdc.*.v1`) | [`contracts/cbdc-journeys-asyncapi.yaml`](contracts/cbdc-journeys-asyncapi.yaml) (`AsyncAPI 3.0.0`) | Tracked in [`api-manifest.yaml`](api-manifest.yaml) |

## 3. ASP Registration (`Api-Souq-Plus`)

- **Manifest:** [`api-manifest.yaml`](api-manifest.yaml) (`serviceId: amanahfi-cbdc-journeys`, `card: ELMS-35`, `family: CBDC`, `registeredExternally: false`, zero external push).

## 4. Architecture Vision (BDAT)

- **4.1 Business (`business-architect`):** Autonomous agent execution strictly constrained by family-local mandates, LFI tier holding limits, do-no-harm `AED` leg policy, dual-control HITL approvals, and `< 5 s` mandate revocation.
- **4.2 Data (`data-architect`):** Spring Data JPA entities (`cbdc_journey_mandates`, `cbdc_ledger_wallets`, `cbdc_deposit_accounts`, `cbdc_merchant_qr_codes`, `cbdc_merchant_qr_payments`, `cbdc_offline_devices`, `cbdc_offline_vouchers`, `cbdc_programmable_escrows`, `cbdc_g2p_disbursements`, `cbdc_mbridge_fx_quotes`, `cbdc_mbridge_pvp_settlements`, `cbdc_tokenised_deposit_accounts`, `cbdc_tokenised_deposit_transfers`, `cbdc_tokenised_asset_dvp`, `cbdc_tourist_wallets`, `cbdc_privacy_payments`, `cbdc_interbank_settlements`, `cbdc_supervisory_reports`, `cbdc_sharia_screenings`, `cbdc_hitl_approvals`, `cbdc_journey_audits`, `cbdc_journey_idempotency`, `cbdc_journey_outbox`) using `@Version` optimistic locking, `@Lock(LockModeType.PESSIMISTIC_WRITE)`, `NUMERIC(38,0)` minor units (`BigInteger`), `@Transactional(noRollbackFor = CbdcJourneyDeniedException.class)` pre-throw denial/freeze persistence, and synchronous Kafka broker ACK outbox relay (`ce_specversion`, `ce_id`, `ce_type`, `ce_source`, `ce_time`, `SecureRandom` non-zero `traceparent`, `mandateid`).
- **4.3 Application (`application-architect`):** Hexagonal separation (`domain/model`, `domain/port/out`, `application/CbdcJourneyService`, `infrastructure/{security,adapter}`), typed Java record DTOs (`@JsonIgnoreProperties(ignoreUnknown = false)`), and RFC 9457 `ProblemDetails`.
- **4.4 Technology (`technology-architect`):** Java 26 + Spring Boot `4.2.0`, fail-closed asymmetric `ES256`/`RS256`/`PS256` JWT + RFC 9449 DPoP (`typ=dpop+jwt`, public-only JWK, `cnf.jkt`, `ath`, bounded `jti` replay cache, `SecurityContextHolder.clearContext()`), `@EnableMethodSecurity` `@PreAuthorize`, and JaCoCo `>= 85%` line coverage verification.

## 5. Domain Position, Rules, and Verification

```bash
./gradlew --no-daemon --no-build-cache :amanahfi-platform:cbdc-journeys:clean :amanahfi-platform:cbdc-journeys:check
```
