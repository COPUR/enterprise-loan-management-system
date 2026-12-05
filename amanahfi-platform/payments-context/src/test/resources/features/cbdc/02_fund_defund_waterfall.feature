# GAP: no fund/defund API in any repo (CB-03 missing); ELMS-23 in progress. Steps describe the target behaviour only.
# Steps v1.1 (STEP-CHANGES-v1.1.md)
@mvp @cbdc @CB-J1 @UC-CB-03 @gap
Feature: Fund from deposit and sweep back over the holding limit
  As a wallet holder
  I want to top up from my bank account and have excess swept back automatically
  So that my wallet never breaches its holding limit

  Background:
    Given the "CBDC" acceptance stack is running
    And wallet "W-102" is linked to deposit account "DEP-1" with a holding limit of 50000.00 AED

  @p0 @e2e @mvp-v0.2
  Scenario: Funding from deposit credits the wallet 1:1
    When customer "u-102" funds wallet "W-102" with 2000.00 AED from deposit account "DEP-1"
    Then wallet "W-102" has a balance of 2000.00 AED
    And deposit account "DEP-1" is debited 2000.00 AED

  @p0 @e2e @mvp-v0.3
  Scenario: Incoming transfer above the holding limit is swept back
    Given wallet "W-102" has a balance of 49500.00 AED
    When wallet "W-102" receives a transfer of 1000.00 AED
    Then wallet "W-102" has a balance of 50000.00 AED
    And deposit account "DEP-1" is credited 500.00 AED

  @p0 @regression @mvp-v0.2
  Scenario: Funding beyond the holding limit is refused
    Given wallet "W-102" has a balance of 49000.00 AED
    When customer "u-102" funds wallet "W-102" with 2000.00 AED from deposit account "DEP-1"
    Then the request is rejected
    And deposit account "DEP-1" is not debited
