# Repo: COPUR/enterprise-loan-management-system amanahfi-platform/cbdc-journeys (/api/v1/cbdc/journeys) and amanahfi-platform/cbdc
# MVP-3 CB-J3-SWEEP (v0.3): incoming transfer above the tier holding limit is swept back to the linked deposit; freeze decisions audited
# API: POST /api/v1/cbdc/journeys/... fund + P2P transfer (existing from CB-J1/CB-J2-FUND), freeze/unfreeze (existing), sweep + audit (NEW)
# Builds on (must stay green): @mvp CB-J1 (3/3) and @mvp2 CB-J2-FUND (4/4), embedded 17/17
# Kaneo: ELMS-22 (CBDC epic), ELMS-35, epic [MVP3-CBDC]
# LOCKED by the Engineering Lead (chmod 444 + orders/mvp3-CBDC.eval.sha256). Never edit; any diff = instant revert.
@mvp @mvp3 @CB-J3-SWEEP @cbdc @UC-CB-03 @UC-CB-12
Feature: Holding-limit sweep on incoming transfers and audited compliance freezes
  As a wallet holder and a compliance officer
  I want money above my tier holding limit swept back to my bank account and every freeze decision audited
  So that my wallet never breaches its cap and compliance actions are provable

  Background:
    Given the "CBDC" acceptance stack is running
    And wallet "W-102" is linked to deposit account "DEP-1" with a holding limit configured for its KYC tier

  @p0 @e2e @mvp-v0.3
  Scenario: Incoming transfer above the holding limit is swept back
    Given wallet "W-102" has a balance of 49500.00 AED
    When wallet "W-102" receives a transfer of 1000.00 AED
    Then the balance of wallet "W-102" is 50000.00 AED
    And deposit account "DEP-1" is credited 500.00 AED
    And the total of wallet and deposit balances is conserved

  @p0 @regression @mvp-v0.3
  Scenario: Replaying the same incoming transfer does not sweep twice
    Given wallet "W-102" has a balance of 49500.00 AED
    And wallet "W-102" has received transfer "T-J3-1" of 1000.00 AED
    When the same transfer "T-J3-1" is replayed
    Then the replay returns the original outcome without a second side effect
    And deposit account "DEP-1" is credited 500.00 AED in total

  @p0 @regression @mvp-v0.3
  Scenario: Wallet without a linked deposit refuses the part above the limit
    Given wallet "W-103" has no linked deposit account and a balance of 49500.00 AED
    When wallet "W-103" receives a transfer of 1000.00 AED
    Then the request is rejected
    And the balance of wallet "W-103" is 49500.00 AED

  @p1 @regression @mvp-v0.3 @UC-CB-12
  Scenario Outline: Every freeze decision is audited
    Given wallet "W-300" has a balance of 500.00 AED
    When the compliance officer applies decision "<decision>" to wallet "W-300" for reason "<reason>"
    Then an audit record is written for decision "<decision>"

    Examples:
      | decision | reason         |
      | FREEZE   | SANCTIONS_HIT  |
      | UNFREEZE | CLEARED_REVIEW |
