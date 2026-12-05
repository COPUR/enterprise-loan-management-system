# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc (CBDCController, base /api/v1/cbdc)
# Domain events: DigitalDirhamCreatedEvent, CbdcWalletCreatedEvent. Kafka topic for wallet events not found -> GAP
# Kaneo: ELMS-35 (CB-J epic), ELMS-23 (KYC tiers, limits, waterfall; in progress), ELMS-18 (AmanahFi tests)
# Steps v1.1 (STEP-CHANGES-v1.1.md)
@mvp @cbdc @CB-J1 @UC-CB-02
Feature: Digital Dirham wallet onboarding with KYC tiers
  As a retail user of a licensed LFI
  I want a Digital Dirham wallet whose limits follow my KYC level
  So that I can hold and spend central-bank money safely

  Background:
    Given the "CBDC" acceptance stack is running
    And LFI "lfi-demo" is an authorised Digital Dirham distributor

  @p0 @e2e @smoke @mvp-v0.1
  Scenario: User opens a wallet and sees a zero balance
    # API: POST /api/v1/cbdc/digital-dirham/create-wallet ; GET /api/v1/cbdc/digital-dirham/wallet/{walletId}/balance
    Given customer "u-100" has passed KYC at tier "standard"
    When customer "u-100" opens Digital Dirham wallet "W-100"
    Then the request is accepted
    And wallet "W-100" has a balance of 0.00 AED
    And domain event "DigitalDirhamCreatedEvent" is recorded for wallet "W-100"

  @p0 @regression @mvp-v0.2
  Scenario Outline: Tier sets holding and per-transaction limits
    # GAP: tiers and limits not implemented (WalletType by holder type only); ELMS-23. CBUAE has not published tier values; values are test fixtures.
    Given customer "<user>" has passed KYC at tier "<tier>"
    When customer "<user>" opens Digital Dirham wallet "<wallet>"
    Then wallet "<wallet>" has a holding limit of <holding> AED and a per-transaction limit of <per_tx> AED

    Examples:
      | user  | tier     | wallet | holding | per_tx |
      | u-101 | basic    | W-101  | 5000    | 1000   |
      | u-102 | standard | W-102  | 50000   | 10000  |

  @p0 @regression @mvp-v0.2
  Scenario: Failed KYC blocks wallet opening
    Given customer "u-103" has failed KYC
    When customer "u-103" opens Digital Dirham wallet "W-103"
    Then the request is forbidden
    And wallet "W-103" does not exist

  @p1 @regression @mvp-v0.3
  Scenario: Wallet opening is idempotent on retry
    # Idempotency-Key = wallet reference ("W-100")
    Given customer "u-100" has opened Digital Dirham wallet "W-100"
    When the same request is retried
    Then the retry returns the original outcome without a second side effect
