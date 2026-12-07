# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc and amanahfi-platform/cbdc-journeys
# API: POST /api/v1/cbdc/digital-dirham/transfer (Idempotency-Key header) ; GET .../transfer/{transferId}/status ; POST .../wallet/{walletId}/freeze and /unfreeze
# Domain events: DigitalDirhamTransactionConfirmedEvent, DigitalDirhamReceivedEvent (Kafka topic was GAP: BDAT decides outbox or topic), DigitalDirhamFrozenEvent
# MVP-4 CB-J4-P2P (v0.4): person-to-person transfer end to end with rules, idempotent replay and freeze enforcement on the sender
# Builds on (must stay green): @mvp CB-J1 (3/3 live), @mvp2 CB-J2-FUND (4/4), @mvp3 CB-J3-SWEEP (merged 5811d262), regression manifests MVP-2 and MVP-3
# Kaneo: ELMS-35, epic [MVP4-CBDC]
# Steps v1.1 (STEP-CHANGES-v1.1.md): "as transfer <ref>" = the Idempotency-Key header
# LOCKED by the Engineering Lead (chmod 444 + orders/mvp4-CBDC.eval.sha256). Never edit; any diff = instant revert.
@mvp @mvp4 @CB-J4-P2P @cbdc @UC-CB-04 @UC-CB-12
Feature: Person-to-person Digital Dirham transfer with rules, replay safety and freeze enforcement
  As a wallet holder
  I want to send Digital Dirham to another wallet instantly and safely
  So that I can pay people without a bank transfer and frozen wallets cannot move money

  Background:
    Given the "CBDC" acceptance stack is running
    And wallet "W-100" has a balance of 1000.00 AED
    And wallet "W-200" is in state "active"

  @p0 @e2e @mvp-v0.4
  Scenario: Transfer settles, both balances update and the confirmation is recorded
    When wallet "W-100" sends 150.00 AED to wallet "W-200" as transfer "T-1"
    Then transfer "T-1" has status "CONFIRMED"
    And wallet "W-100" has a balance of 850.00 AED
    And wallet "W-200" has a balance of 150.00 AED
    And domain event "DigitalDirhamTransactionConfirmedEvent" is recorded for transfer "T-1"

  @p0 @regression @mvp-v0.4
  Scenario Outline: Transfer rules are enforced
    Given wallet "W-200" is in state "<target_state>"
    When wallet "W-100" sends <amount> AED to wallet "W-200" as transfer "<key>"
    Then the request is <outcome>
    And wallet "W-100" has a balance of 1000.00 AED

    Examples:
      | target_state | amount  | key | outcome                |
      | active       | 5000.00 | T-2 | rejected               |
      | frozen       | 10.00   | T-3 | rejected as a conflict |
      | active       | 0.00    | T-5 | rejected               |

  @p0 @regression @mvp-v0.4
  Scenario: Replayed transfer does not move money twice
    Given wallet "W-100" has sent 150.00 AED to wallet "W-200" as transfer "T-4"
    When the same request is retried
    Then the retry returns the original outcome without a second side effect
    And wallet "W-100" has a balance of 850.00 AED

  @p0 @e2e @mvp-v0.4
  Scenario: A frozen sender cannot send and the freeze is audited
    Given the compliance officer has frozen wallet "W-100" for reason "AML_ALERT"
    When wallet "W-100" sends 10.00 AED to wallet "W-200" as transfer "T-6"
    Then the request is rejected as a conflict
    And wallet "W-100" has a balance of 1000.00 AED
    And an audit record is written for decision "FREEZE"

  @p0 @regression @mvp-v0.4
  Scenario: An unfrozen sender can send again
    Given the compliance officer has frozen wallet "W-100" for reason "AML_ALERT"
    And the compliance officer has unfrozen wallet "W-100"
    When wallet "W-100" sends 10.00 AED to wallet "W-200" as transfer "T-7"
    Then transfer "T-7" has status "CONFIRMED"
    And wallet "W-200" has a balance of 10.00 AED
