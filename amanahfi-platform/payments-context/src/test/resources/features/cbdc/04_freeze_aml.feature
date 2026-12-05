# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc
# API: POST /api/v1/cbdc/digital-dirham/wallet/{walletId}/freeze ; POST .../unfreeze
# Domain event: DigitalDirhamFrozenEvent. AML screening trigger: GAP (no screening hook in cbdc module)
# Steps v1.1 (STEP-CHANGES-v1.1.md)
@mvp @cbdc @CB-J4 @UC-CB-12
Feature: Freeze and unfreeze a wallet on an AML alert
  As a compliance officer
  I want to freeze a wallet when screening raises an alert
  So that suspicious funds cannot move while we investigate

  Background:
    Given the "CBDC" acceptance stack is running
    And wallet "W-300" has a balance of 500.00 AED

  @p0 @e2e @mvp-v0.1
  Scenario: Frozen wallet cannot send money
    When the compliance officer freezes wallet "W-300" for reason "AML_ALERT"
    Then domain event "DigitalDirhamFrozenEvent" is recorded for wallet "W-300"
    And wallet "W-300" cannot send money

  @p0 @regression @mvp-v0.2
  Scenario: Unfrozen wallet can send money again
    Given the compliance officer has frozen wallet "W-300" for reason "AML_ALERT"
    When the compliance officer unfreezes wallet "W-300"
    Then wallet "W-300" can send 10.00 AED

  @p1 @regression @mvp-v0.3
  Scenario: Every freeze decision is audited
    When the compliance officer freezes wallet "W-300" for reason "SANCTIONS_HIT"
    Then an audit record is written for decision "FREEZE"

  @p1 @regression @mvp-v0.3 @UC-CB-01
  Scenario: Central bank mints and burns against an LFI reserve
    # API: POST /api/v1/cbdc/digital-dirham/mint ; POST /api/v1/cbdc/digital-dirham/burn
    Given the central bank has minted 1000000.00 AED to LFI "lfi-demo"
    When the central bank burns 250000.00 AED from LFI "lfi-demo"
    Then LFI "lfi-demo" holds 750000.00 AED in Digital Dirham
