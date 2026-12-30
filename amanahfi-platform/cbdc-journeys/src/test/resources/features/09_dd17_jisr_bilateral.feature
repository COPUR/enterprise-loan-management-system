# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc-journeys
# Card: ELMS-61 (DD-17) — Jisr bilateral cross-border CBDC settlement adapter
# Endpoints:
#   POST /api/v1/cbdc/digital-dirham/jisr/settlements (Idempotency-Key required)
#   POST /api/v1/cbdc/digital-dirham/jisr/settlements/{settlementId}/review (ROLE_cbdc-compliance-officer only)
#   GET  /api/v1/cbdc/digital-dirham/jisr/settlements (keyset paginated)
# Standards: ADR-021 (Accepted, Gate A conditions a-i resolved)
@dd17 @cbdc @jisr
Feature: Jisr bilateral cross-border CBDC settlement (DD-17)
  As an LFI treasury operator
  I want to settle bilateral central-bank corridor transfers via Jisr
  So that UAE-CN and UAE-AZ obligations settle atomically with strict compliance and idempotency controls

  Background:
    Given the "CBDC" journeys service is running with Jisr feature enabled and dry-run adapter enabled
    And active wallet "W-JISR-1" has a balance of 50000.00 AED

  @p0 @e2e
  Scenario: Bilateral Jisr atomic settlement records both legs once
    When an operator with scope "cbdc:jisr.settle" settles 5000.00 AED via Jisr corridor "UAE-CN" to "PBOC-01" as transfer "JISR-1"
    Then settlement "JISR-1" has status "SETTLED" with dryRun true
    And both "SOURCE_DEBIT" AED leg and "TARGET_CREDIT" CNY leg are recorded once on the bilateral ledger
    And wallet "W-JISR-1" has a balance of 45000.00 AED
    And domain event "CbdcJisrSettlementSettledEvent" is recorded in the outbox with CloudEvents and traceparent headers

  @p0 @e2e
  Scenario: Sanctions hit is held PENDING_HITL and compliance officer approval settles atomically
    When an operator with scope "cbdc:jisr.settle" settles 5000.00 AED via Jisr corridor "UAE-AZ" to sanctioned counterparty "CBAR-SANCTIONED-01" as transfer "JISR-2"
    Then settlement "JISR-2" has status "PENDING_HITL" with zero corridor dispatch
    And wallet "W-JISR-1" still has a balance of 50000.00 AED
    And domain event "CbdcJisrSettlementHeldEvent" is recorded in the outbox
    When a user with role "ROLE_cbdc-compliance-officer" approves HITL review for "JISR-2"
    Then settlement "JISR-2" transitions to "SETTLED" and both bilateral legs settle atomically
    And wallet "W-JISR-1" has a balance of 45000.00 AED

  @p0 @regression
  Scenario: HITL amount threshold hold can be rejected by compliance officer with zero debit
    When an operator with scope "cbdc:jisr.settle" settles 15000.00 AED via Jisr corridor "UAE-CN" to "PBOC-01" above threshold as transfer "JISR-3"
    Then settlement "JISR-3" is held with status "PENDING_HITL"
    When a user with role "ROLE_cbdc-compliance-officer" rejects HITL review for "JISR-3" with reason "AML_EDD_REJECTED"
    Then settlement "JISR-3" transitions to "REJECTED" with zero ledger legs posted
    And wallet "W-JISR-1" still has a balance of 50000.00 AED

  @p0 @security
  Scenario: Separation of duties prevents operator from approving or rejecting HITL holds
    Given settlement "JISR-4" is in status "PENDING_HITL"
    When an operator with role "ROLE_cbdc-operator" attempts to approve HITL review for "JISR-4"
    Then the request is rejected with status 403 and code "forbidden"
    And settlement "JISR-4" remains in status "PENDING_HITL"

  @p0 @regression
  Scenario: Idempotent retry returns original settlement and mismatched payload returns 409 conflict
    Given settlement "JISR-5" for 2000.00 AED via corridor "UAE-CN" to "PBOC-01" has settled
    When the same settlement request is retried with Idempotency-Key "JISR-5"
    Then the retry returns status 200 with "SETTLED" and idempotentReplay true and no second leg is booked
    When a different amount 2500.00 AED is submitted with the same Idempotency-Key "JISR-5"
    Then the request is rejected with status 409 and code "idempotency_conflict"

  @p0 @resilience
  Scenario: Live mode without mTLS/corridor config fails closed with 503
    Given Jisr dry-run mode is disabled and live corridor mTLS configuration is absent
    When an operator with scope "cbdc:jisr.settle" submits a Jisr settlement as transfer "JISR-6"
    Then the request is rejected with status 503 and code "jisr_corridor_unavailable"
    And wallet "W-JISR-1" still has a balance of 50000.00 AED

  @p0 @resilience
  Scenario: Disabled feature flag kill switch rejects Jisr settlements fail-closed with 503
    Given the feature flag "amanahfi.cbdc.journeys.jisr.enabled" is false
    When an operator with scope "cbdc:jisr.settle" submits a Jisr settlement as transfer "JISR-7"
    Then the request is rejected with status 503 and code "jisr_feature_disabled"
    And wallet "W-JISR-1" still has a balance of 50000.00 AED

  @p0 @security
  Scenario Outline: Unauthorized caller or unsupported corridor is rejected fail-closed
    When "<actor>" submits a Jisr settlement for corridor "<corridor>" as transfer "<key>"
    Then the request is rejected with status <http_status> and code "<error_code>"

    Examples:
      | actor         | corridor | key    | http_status | error_code                |
      | wallet-owner  | UAE-CN   | JISR-8 | 403         | forbidden                 |
      | cbdc-operator | UAE-XX   | JISR-9 | 422         | jisr_corridor_unsupported |
