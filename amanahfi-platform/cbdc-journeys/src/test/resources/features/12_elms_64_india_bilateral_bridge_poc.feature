# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc-journeys
# Card: ELMS-64 — [DDH] Bilateral CBDC bridge proof of concept with India (roadmap)
# Traceability: UseCaseId=UC-CBDC-BACKLOG | FeatureSetId=CBDC-FS-BACKLOG | FeatureId=CBDC-F-64
# WorkflowIdPattern: /cbdc/india-bilateral-bridge-poc/cross-border-cbdc-settlement/mvp-5/uae-india-rbi-corridor/v01/simulate-india-bridge-transfer
@ELMS-64 @india-bridge @cbdc
Feature: Bilateral CBDC bridge proof of concept with India (UAE Digital Dirham to RBI Digital Rupee)
  As a UAE LFI cross-border treasury operator
  I want to simulate cross-border UAE-India CBDC transfers with FX quoting, compliance screening, and PvP settlement on a simulated ledger
  So that the UAE-India bilateral CBDC bridge PoC exercises end-to-end FX, compliance, idempotency, and fail-closed controls

  Background:
    Given the "CBDC" journeys service is running with the UAE-India bilateral CBDC bridge PoC active in simulation mode
    And active UAE LFI wallet "W-UAE-IN-1" has a balance of 50000.00 AED

  @happy @p0 @e2e
  Scenario: Simulated UAE-India cross-border transfer exercises FX quote, compliance screening, and settlement end to end
    Given the UAE-India corridor "UAE-IN" with partner central bank "RBI" is active for PoC simulation
    When an operator with scope "cbdc:india.bridge.settle" requests an AED-to-INR FX quote for 2000.00 AED on corridor "UAE-IN"
    And the operator submits a 2000.00 AED UAE-India bridge transfer from "W-UAE-IN-1" to RBI participant bank "IN-SBI-01" wallet "EINR-WAL-01" using that FX quote and key "INDIA-POC-1"
    Then the UAE-India bridge settlement "INDIA-POC-1" has status "SETTLED" with compliance status "CLEARED" and target currency "INR"
    And wallet "W-UAE-IN-1" has a balance of 48000.00 AED
    And outbox topic "cbdc.india.bridge.settled.v1" contains a CloudEvents settlement event for "INDIA-POC-1"

  @negative @p0 @security
  Scenario: Unonboarded India bank, expired quote, or unratified PoC status fails closed with zero partial state
    When an operator with scope "cbdc:india.bridge.settle" submits a 2000.00 AED UAE-India bridge transfer from "W-UAE-IN-1" to unapproved bank "IN-UNREGISTERED-99" wallet "EINR-WAL-99" with key "INDIA-POC-NEG-1"
    Then the UAE-India request is rejected fail-closed with HTTP status 422 and problem code "india_bridge_participant_not_onboarded"
    And wallet "W-UAE-IN-1" still has a balance of 50000.00 AED
    And an independent REQUIRES_NEW India bridge audit decision "DENIED" is persisted for wallet "W-UAE-IN-1"

  @negative @p0 @governance
  Scenario: Announced PoC corridor before simulation activation fails closed with 503 and zero debit
    Given the UAE-India corridor "UAE-IN" PoC status is "ANNOUNCED_POC_SPEC_PENDING"
    When an operator with scope "cbdc:india.bridge.settle" submits a 1500.00 AED UAE-India bridge transfer from "W-UAE-IN-1" to RBI participant bank "IN-SBI-01" wallet "EINR-WAL-01" with key "INDIA-POC-ANNOUNCED-1"
    Then the UAE-India request is rejected fail-closed with HTTP status 503 and problem code "india_bridge_poc_not_active"
    And wallet "W-UAE-IN-1" still has a balance of 50000.00 AED

  @idempotency @p0 @regression
  Scenario: Re-running the same UAE-India bilateral bridge transfer returns the original record without duplicate debit or events
    Given the UAE-India corridor "UAE-IN" with partner central bank "RBI" is active for PoC simulation
    And a 3000.00 AED UAE-India bridge transfer from "W-UAE-IN-1" to RBI participant bank "IN-HDFC-01" wallet "EINR-WAL-02" settled with key "INDIA-POC-IDEM-1"
    When the identical UAE-India bridge transfer is re-submitted with Idempotency-Key "INDIA-POC-IDEM-1"
    Then the UAE-India retry returns HTTP status 200 with idempotentReplay true and wallet "W-UAE-IN-1" balance remains 47000.00 AED
    When a conflicting 3500.00 AED UAE-India payload is submitted with the same Idempotency-Key "INDIA-POC-IDEM-1"
    Then the UAE-India request is rejected fail-closed with HTTP status 409 and problem code "idempotency_conflict"

  @hitl @p0 @security
  Scenario: Watchlist or threshold hold requires maker-checker compliance officer review before booking and settlement
    Given the UAE-India corridor "UAE-IN" with partner central bank "RBI" is active for PoC simulation
    When an operator with scope "cbdc:india.bridge.settle" submits a 15000.00 AED UAE-India bridge transfer from "W-UAE-IN-1" to RBI participant bank "IN-SBI-01" wallet "EINR-WAL-01" with key "INDIA-POC-HITL-1"
    Then the UAE-India bridge settlement "INDIA-POC-HITL-1" has status "INITIATED" and wallet "W-UAE-IN-1" still has a balance of 50000.00 AED
    When the same initiating operator attempts to approve India bridge compliance review for "INDIA-POC-HITL-1"
    Then the UAE-India review is rejected fail-closed with HTTP status 403
    When a distinct compliance officer with role "cbdc-compliance-officer" approves India bridge compliance review for "INDIA-POC-HITL-1"
    Then the UAE-India bridge settlement "INDIA-POC-HITL-1" transitions to "SETTLED" and wallet "W-UAE-IN-1" has a balance of 35000.00 AED
