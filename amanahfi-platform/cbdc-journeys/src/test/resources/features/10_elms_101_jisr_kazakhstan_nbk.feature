# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc-journeys
# Card: ELMS-101 — [DDH] Jisr Kazakhstan corridor (NBK lead participant): multi-CBDC cross-border settlement & governance
# Traceability: UseCaseId=UC-CBDC-BACKLOG | FeatureSetId=CBDC-FS-BACKLOG | FeatureId=CBDC-F-101
# WorkflowIdPattern: /cbdc/jisr-kazakhstan-corridor/multi-cbdc-settlement-governance/mvp-5/nbk-lead-participant/v01/settle-jisr-nbk-corridor
@ELMS-101 @jisr-kz @cbdc
Feature: Jisr Kazakhstan corridor (NBK lead participant) multi-CBDC cross-border settlement and governance
  As a UAE LFI treasury operator
  I want to settle cross-border Digital Dirham payments to NBK-onboarded Kazakhstan commercial banks under Jisr unified multi-lead governance
  So that UAE-KZ AED-to-KZT obligations settle atomically with strict governance readiness, compliance holds, and idempotency

  Background:
    Given the "CBDC" journeys service is running with Jisr Kazakhstan corridor enabled and dry-run adapter active
    And active UAE LFI wallet "W-UAE-KZ-1" has a balance of 50000.00 AED

  @happy @p0 @e2e
  Scenario: UAE LFI settles cross-border AED-to-KZT payment to NBK-onboarded Kazakhstan commercial bank via Jisr
    Given the NBK lead-participant corridor "UAE-KZ" is active in the Jisr corridor registry
    When an operator with scope "cbdc:jisr.kz.settle" initiates a 4000.00 AED Jisr Kazakhstan settlement from "W-UAE-KZ-1" to NBK bank "KZ-HALYK-01" wallet "KZT-WAL-01" with key "JISR-KZ-1"
    Then the Jisr Kazakhstan settlement "JISR-KZ-1" has status "SETTLED" with lead participant "NBK" and target currency "KZT"
    And wallet "W-UAE-KZ-1" has a balance of 46000.00 AED
    And outbox topic "cbdc.jisr.kz.settled.v1" contains a CloudEvents settlement event for "JISR-KZ-1"

  @negative @p0 @security
  Scenario: Invalid governance state, unapproved participant bank, or sanctioned counterparty fails closed with zero partial state
    When an operator with scope "cbdc:jisr.kz.settle" initiates a 4000.00 AED Jisr Kazakhstan settlement from "W-UAE-KZ-1" to unapproved bank "KZ-UNREGISTERED-99" wallet "KZT-WAL-99" with key "JISR-KZ-NEG-1"
    Then the request is rejected fail-closed with HTTP status 422 and problem code "jisr_kz_participant_not_onboarded"
    And wallet "W-UAE-KZ-1" still has a balance of 50000.00 AED
    And an independent REQUIRES_NEW audit decision "DENIED" is persisted for wallet "W-UAE-KZ-1"

  @negative @p0 @governance
  Scenario: Upcoming NBK corridor with technical API specification unratified fails closed with 503 and zero debit
    Given the NBK lead-participant corridor "UAE-KZ" governance state is "AGREEMENT_SIGNED_SPEC_PENDING"
    When an operator with scope "cbdc:jisr.kz.settle" initiates a 2000.00 AED Jisr Kazakhstan settlement from "W-UAE-KZ-1" to NBK bank "KZ-HALYK-01" wallet "KZT-WAL-01" with key "JISR-KZ-UPCOMING-1"
    Then the request is rejected fail-closed with HTTP status 503 and problem code "jisr_kz_governance_spec_pending"
    And wallet "W-UAE-KZ-1" still has a balance of 50000.00 AED

  @idempotency @p0 @regression
  Scenario: Re-running the same Jisr Kazakhstan settlement returns the original record without duplicate debit or events
    Given the NBK lead-participant corridor "UAE-KZ" is active in the Jisr corridor registry
    And a 3000.00 AED Jisr Kazakhstan settlement from "W-UAE-KZ-1" to NBK bank "KZ-KASPI-01" wallet "KZT-WAL-02" settled with key "JISR-KZ-IDEM-1"
    When the identical Jisr Kazakhstan settlement is re-submitted with Idempotency-Key "JISR-KZ-IDEM-1"
    Then the retry returns HTTP status 200 with idempotentReplay true and wallet "W-UAE-KZ-1" balance remains 47000.00 AED
    When a conflicting 3500.00 AED payload is submitted with the same Idempotency-Key "JISR-KZ-IDEM-1"
    Then the request is rejected fail-closed with HTTP status 409 and problem code "idempotency_conflict"

  @hitl @p0 @security
  Scenario: Sanctions or threshold hold requires maker-checker compliance officer review before booking and settlement
    Given the NBK lead-participant corridor "UAE-KZ" is active in the Jisr corridor registry
    When an operator with scope "cbdc:jisr.kz.settle" initiates a 15000.00 AED Jisr Kazakhstan settlement from "W-UAE-KZ-1" to NBK bank "KZ-HALYK-01" wallet "KZT-WAL-01" with key "JISR-KZ-HITL-1"
    Then the Jisr Kazakhstan settlement "JISR-KZ-HITL-1" has status "INITIATED" and wallet "W-UAE-KZ-1" still has a balance of 50000.00 AED
    When the same initiating operator attempts to approve compliance review for "JISR-KZ-HITL-1"
    Then the review is rejected fail-closed with HTTP status 403
    When a distinct compliance officer with role "cbdc-compliance-officer" approves compliance review for "JISR-KZ-HITL-1"
    Then the Jisr Kazakhstan settlement "JISR-KZ-HITL-1" transitions to "SETTLED" and wallet "W-UAE-KZ-1" has a balance of 35000.00 AED
