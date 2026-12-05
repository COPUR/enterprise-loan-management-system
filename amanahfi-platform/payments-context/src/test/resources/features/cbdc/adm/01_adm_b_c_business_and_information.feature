# TOGAF ADM iteration 1: Phase B (business rules, roles) and Phase C (data and application) for the Digital Dirham MVP.
# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc (CBDCController, base /api/v1/cbdc)
# Domain events: DigitalDirhamCreatedEvent, DigitalDirhamTransactionConfirmedEvent, DigitalDirhamFrozenEvent. Kafka topic: GAP (none found).
@mvp @cbdc @CB-J2
Feature: CBDC ADM layer rules for wallets, transfers and freezes
  As the Digital Dirham product owner
  I want tier rules, roles and the data and event contracts behind the MVP tested
  So that the wallet is shippable without rule or privacy breaches

  Background:
    Given the "CBDC" acceptance stack is running
    And wallet "W-200" is in state "active"

  @adm-b @p0 @regression @mvp-v0.2 @UC-CB-04 @gap
  Scenario: A transfer above the tier per-transaction limit is refused
    # GAP: tiers and limits not implemented (ELMS-23); tier values are test fixtures
    Given customer "u-101" has passed KYC at tier "basic"
    And customer "u-101" has opened Digital Dirham wallet "W-101"
    And wallet "W-101" has a balance of 3000.00 AED
    When wallet "W-101" sends 1500.00 AED to wallet "W-200" as transfer "T-L1"
    Then the request is rejected
    And wallet "W-101" has a balance of 3000.00 AED

  @adm-b @p0 @regression @mvp-v0.2 @UC-CB-12
  Scenario: Only a compliance officer can freeze a wallet
    # API: POST /api/v1/cbdc/digital-dirham/wallet/{walletId}/freeze
    Given wallet "W-300" has a balance of 500.00 AED
    When customer "u-100" tries to freeze wallet "W-300"
    Then the request is forbidden
    And wallet "W-300" can send 10.00 AED

  @adm-b @p1 @e2e @mvp-v0.2 @UC-CB-02 @UC-CB-04
  Scenario: A newly onboarded holder can receive and then spend Digital Dirham
    # Value stream: onboard -> receive -> spend (bounded to the CBDC family)
    Given customer "u-110" has passed KYC at tier "standard"
    And customer "u-110" has opened Digital Dirham wallet "W-110"
    And wallet "W-200" has a balance of 1000.00 AED
    And wallet "W-200" has sent 200.00 AED to wallet "W-110" as transfer "T-A1"
    When wallet "W-110" sends 50.00 AED to wallet "W-200" as transfer "T-A2"
    Then transfer "T-A2" has status "CONFIRMED"
    And wallet "W-110" has a balance of 150.00 AED

  @adm-c @p0 @regression @mvp-v0.2 @UC-CB-04 @gap
  Scenario: Transfer facts use the CloudEvents envelope
    # GAP: no Kafka topic for cbdc events; domain events are only recorded in-process
    Given wallet "W-100" has a balance of 1000.00 AED
    When wallet "W-100" sends 150.00 AED to wallet "W-200" as transfer "T-C1"
    Then domain event "DigitalDirhamTransactionConfirmedEvent" is recorded for wallet "W-100"
    And every emitted event carries the CloudEvents attributes "ce_id,ce_type,traceparent"

  @adm-c @p1 @regression @mvp-v0.3 @UC-CB-14 @gap
  Scenario: Holder identity is pseudonymous in CBDC transfer records
    # GAP: CB-14 privacy (pseudonymous ids) not implemented (business-choreography/cbdc.md)
    Given wallet "W-100" has a balance of 1000.00 AED
    When wallet "W-100" sends 150.00 AED to wallet "W-200" as transfer "T-P1"
    Then personal data "customer name,national id" is masked in logs and events
