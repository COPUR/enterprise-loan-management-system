# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc-journeys
# Card: ELMS-143 — CBDC settlement timeout sweep-back and reconciliation
# Traceability: UseCaseId=UC-CB-03 | FeatureSetId=ELMS-FS-23 | FeatureId=ELMS-F23
# WorkflowIdPattern: /cbdc/settlement-timeout/escrow-sweep-back/mvp-5/reconciliation/v01/sweep-back-and-reconcile
@ELMS-143 @timeout-sweep @cbdc @UC-CB-03
Feature: CBDC settlement timeout sweep-back and reconciliation
  As a Digital Dirham liquidity operations operator
  I want expired unsettled CBDC escrows to sweep back atomically to the source wallet or linked deposit and reconcile cleanly
  So that no Digital Dirham liquidity is stranded and every ledger and audit invariant holds

  Background:
    Given the "CBDC" journeys service is running with settlement timeout sweep-back enabled
    And active CBDC wallet "W-ESCROW-1" has a balance of 20000.00 AED with linked deposit account

  @happy @p0 @e2e
  Scenario: Timed-out booked CBDC escrow sweeps back atomically and reconciles balanced
    When an operator books a 5000.00 AED escrow settlement "ESC-TIMEOUT-1" from "W-ESCROW-1" with an already-expired deadline
    Then escrow settlement "ESC-TIMEOUT-1" has control state "BOOKED" and wallet "W-ESCROW-1" has a balance of 15000.00 AED
    When an operator executes timeout sweep-back for "ESC-TIMEOUT-1"
    Then escrow settlement "ESC-TIMEOUT-1" transitions to "REVERSED" with reconciled true
    And wallet "W-ESCROW-1" has a balance of 20000.00 AED
    And outbox topic "cbdc.escrow.swept-back.v1" contains a CloudEvents sweep-back event for "ESC-TIMEOUT-1"
    And the escrow reconciliation report shows zero expired unswept settlements and balanced true

  @negative @p0 @security
  Scenario: Sweeping back an unexpired escrow or finalizing an expired escrow fails closed with zero partial state
    When an operator books a 3000.00 AED escrow settlement "ESC-ACTIVE-1" from "W-ESCROW-1" with a 600 second deadline
    And an operator attempts timeout sweep-back for unexpired escrow "ESC-ACTIVE-1"
    Then the timeout sweep-back request is rejected fail-closed with HTTP status 409 and problem code "settlement_not_timed_out"
    And wallet "W-ESCROW-1" still has a balance of 17000.00 AED
    And an independent REQUIRES_NEW audit decision "DENIED" is persisted for escrow wallet "W-ESCROW-1"

  @idempotency @p0 @regression
  Scenario: Re-running timeout sweep-back on an already swept-back escrow does not double-credit the wallet
    Given a timed-out 4000.00 AED escrow settlement "ESC-IDEM-1" from "W-ESCROW-1" has already been swept back
    When an operator executes timeout sweep-back again for "ESC-IDEM-1"
    Then the sweep-back retry returns HTTP status 200 with idempotentReplay true and control state "REVERSED"
    And wallet "W-ESCROW-1" still has a balance of 20000.00 AED
