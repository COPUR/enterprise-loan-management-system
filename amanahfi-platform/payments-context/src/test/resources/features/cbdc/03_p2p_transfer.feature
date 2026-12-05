# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc
# API: POST /api/v1/cbdc/digital-dirham/transfer ; GET /api/v1/cbdc/digital-dirham/transfer/{transferId}/status
# Domain events: DigitalDirhamTransactionConfirmedEvent, DigitalDirhamReceivedEvent (Kafka topic GAP)
# Steps v1.1 (STEP-CHANGES-v1.1.md): "as transfer <ref>" = the Idempotency-Key header
@mvp @cbdc @CB-J2 @UC-CB-04
Feature: Person-to-person Digital Dirham transfer
  As a wallet holder
  I want to send Digital Dirham to another wallet instantly
  So that I can pay people without a bank transfer

  Background:
    Given the "CBDC" acceptance stack is running
    And wallet "W-100" has a balance of 1000.00 AED
    And wallet "W-200" is in state "active"

  @p0 @e2e @smoke @mvp-v0.1
  Scenario: Transfer settles and both balances update
    When wallet "W-100" sends 150.00 AED to wallet "W-200" as transfer "T-1"
    Then transfer "T-1" has status "CONFIRMED"
    And wallet "W-100" has a balance of 850.00 AED
    And wallet "W-200" has a balance of 150.00 AED

  @p0 @regression @mvp-v0.2
  Scenario Outline: Transfer rules are enforced
    Given wallet "W-200" is in state "<target_state>"
    When wallet "W-100" sends <amount> AED to wallet "W-200" as transfer "<key>"
    Then the request is <outcome>
    And wallet "W-100" has a balance of 1000.00 AED

    Examples:
      | target_state | amount  | key | outcome                |
      | active       | 5000.00 | T-2 | rejected               |
      | frozen       | 10.00   | T-3 | rejected as a conflict |

  @p0 @regression @mvp-v0.2
  Scenario: Replayed transfer does not move money twice
    Given wallet "W-100" has sent 150.00 AED to wallet "W-200" as transfer "T-4"
    When the same request is retried
    Then the retry returns the original outcome without a second side effect
    And wallet "W-100" has a balance of 850.00 AED
