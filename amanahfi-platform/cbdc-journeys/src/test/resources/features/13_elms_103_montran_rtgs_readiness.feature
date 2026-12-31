# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc-journeys
# Card: ELMS-103 — [DDH] Next-generation RTGS integration (Montran): high-value settlement & CBDC mint/burn readiness (upcoming)
# Traceability: UseCaseId=UC-CBDC-BACKLOG | FeatureSetId=CBDC-FS-BACKLOG | FeatureId=CBDC-F-103
# WorkflowIdPattern: /cbdc/montran-rtgs-readiness/dd01-mint-burn-settlement/mvp-5/cbuae-montran-rtgs/v01/execute-rtgs-mint-burn
@ELMS-103 @montran-rtgs @cbdc
Feature: Next-generation RTGS integration (Montran) high-value settlement and CBDC mint/burn readiness
  As a CBUAE Digital Dirham LFI treasury operator
  I want to execute simulated DD-01 mint issuance and burn redemption instructions over the Montran RTGS readiness adapter
  So that high-value wholesale liquidity, 1:1 mint/burn accounting, upcoming-spec fail-closed gates, and dual-control approvals are verified before live cutover

  Background:
    Given the "CBDC" journeys service is running with Montran RTGS readiness enabled in sandbox dry-run mode
    And active LFI wholesale CBDC wallet "W-LFI-RTGS-1" has a balance of 100000.00 AED

  @happy @p0 @e2e
  Scenario: LFI executes DD-01 Digital Dirham mint issuance and burn redemption via Montran RTGS sandbox readiness adapter
    Given the Montran RTGS platform "CBUAE-MONTRAN-RTGS" readiness status is "SANDBOX_READINESS_ACTIVE"
    When an operator with scope "cbdc:rtgs.montran.execute" submits a "MINT_ISSUANCE" instruction of 25000.00 AED for LFI BIC "NBADAEAAXXX" wallet "W-LFI-RTGS-1" reserve account "RTGS-RES-FAB-01" with key "RTGS-MINT-1"
    Then the Montran RTGS instruction "RTGS-MINT-1" has status "SETTLED" with ISO 20022 message "pacs.009.001.10"
    And RTGS wallet "W-LFI-RTGS-1" has a balance of 125000.00 AED
    And RTGS outbox topic "cbdc.rtgs.montran.settled.v1" contains a CloudEvents settlement event for "RTGS-MINT-1"
    When an operator with scope "cbdc:rtgs.montran.execute" submits a "BURN_REDEMPTION" instruction of 15000.00 AED for LFI BIC "NBADAEAAXXX" wallet "W-LFI-RTGS-1" reserve account "RTGS-RES-FAB-01" with key "RTGS-BURN-1"
    Then the Montran RTGS instruction "RTGS-BURN-1" has status "SETTLED" with ISO 20022 message "pacs.009.001.10"
    And RTGS wallet "W-LFI-RTGS-1" has a balance of 110000.00 AED

  @negative @p0 @governance
  Scenario: Upcoming Montran RTGS platform with unratified technical specification fails closed with 503 and zero balance change
    Given the Montran RTGS platform "CBUAE-MONTRAN-RTGS" readiness status is "AGREEMENT_SIGNED_SPEC_PENDING"
    When an operator with scope "cbdc:rtgs.montran.execute" submits a "MINT_ISSUANCE" instruction of 10000.00 AED for LFI BIC "NBADAEAAXXX" wallet "W-LFI-RTGS-1" reserve account "RTGS-RES-FAB-01" with key "RTGS-SPEC-PEND-1"
    Then the Montran RTGS request is rejected fail-closed with HTTP status 503 and problem code "rtgs_montran_spec_pending"
    And RTGS wallet "W-LFI-RTGS-1" still has a balance of 100000.00 AED
    And an independent REQUIRES_NEW Montran RTGS audit decision "DENIED" is persisted for wallet "W-LFI-RTGS-1"

  @negative @p0 @security
  Scenario: Unonboarded LFI BIC fails closed with 422 and leaves wallet balance unchanged
    Given the Montran RTGS platform "CBUAE-MONTRAN-RTGS" readiness status is "SANDBOX_READINESS_ACTIVE"
    When an operator with scope "cbdc:rtgs.montran.execute" submits a "BURN_REDEMPTION" instruction of 10000.00 AED for LFI BIC "UNREGISTERED99" wallet "W-LFI-RTGS-1" reserve account "RTGS-RES-UNK-99" with key "RTGS-BAD-BIC-1"
    Then the Montran RTGS request is rejected fail-closed with HTTP status 422 and problem code "rtgs_lfi_not_onboarded"
    And RTGS wallet "W-LFI-RTGS-1" still has a balance of 100000.00 AED

  @idempotency @p0 @regression
  Scenario: Re-running the same Montran RTGS mint instruction returns the original record without double-minting
    Given the Montran RTGS platform "CBUAE-MONTRAN-RTGS" readiness status is "SANDBOX_READINESS_ACTIVE"
    And a "MINT_ISSUANCE" Montran RTGS instruction of 20000.00 AED for LFI BIC "EBILAEADXXX" wallet "W-LFI-RTGS-1" reserve account "RTGS-RES-ENBD-01" settled with key "RTGS-IDEM-1"
    When the identical Montran RTGS instruction is re-submitted with Idempotency-Key "RTGS-IDEM-1"
    Then the Montran RTGS retry returns HTTP status 200 with idempotentReplay true and wallet "W-LFI-RTGS-1" balance remains 120000.00 AED
    When a conflicting 25000.00 AED Montran RTGS payload is submitted with the same Idempotency-Key "RTGS-IDEM-1"
    Then the Montran RTGS request is rejected fail-closed with HTTP status 409 and problem code "idempotency_conflict"

  @hitl @p0 @security
  Scenario: High-value RTGS instruction above dual-control threshold requires distinct compliance officer approval before settlement
    Given the Montran RTGS platform "CBUAE-MONTRAN-RTGS" readiness status is "SANDBOX_READINESS_ACTIVE"
    When an operator with scope "cbdc:rtgs.montran.execute" submits a "MINT_ISSUANCE" instruction of 6000000.00 AED for LFI BIC "NBADAEAAXXX" wallet "W-LFI-RTGS-1" reserve account "RTGS-RES-FAB-01" with key "RTGS-HITL-1"
    Then the Montran RTGS instruction "RTGS-HITL-1" has status "INITIATED" and wallet "W-LFI-RTGS-1" still has a balance of 100000.00 AED
    When the same initiating operator attempts to approve Montran RTGS dual-control review for "RTGS-HITL-1"
    Then the Montran RTGS review is rejected fail-closed with HTTP status 403
    When a distinct compliance officer with role "cbdc-compliance-officer" approves Montran RTGS dual-control review for "RTGS-HITL-1"
    Then the Montran RTGS instruction "RTGS-HITL-1" transitions to "SETTLED" and wallet "W-LFI-RTGS-1" has a balance of 6100000.00 AED
