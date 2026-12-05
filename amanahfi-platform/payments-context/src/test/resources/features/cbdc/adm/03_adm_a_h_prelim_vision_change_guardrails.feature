# TOGAF ADM: Preliminary (principles), Phase H (change management) for the Digital Dirham family.
# Principle: bounded journeys per family (Ali t65u). Release toggles: none found in repo (GAP).
@mvp @cbdc @CB-J1
Feature: CBDC ADM guardrails and change rules
  As the Digital Dirham business architect
  I want principles and change rules tested as scenarios
  So that every increment stays inside the agreed architecture

  Background:
    Given the "CBDC" acceptance stack is running
    And wallet "W-102" is linked to deposit account "DEP-1" with a holding limit of 50000.00 AED

  @adm-prelim @p0 @regression @mvp-v0.2 @UC-CB-03
  Scenario: Digital Dirham journeys stay inside the product family
    When customer "u-102" funds wallet "W-102" with 100.00 AED from deposit account "DEP-1"
    Then no call leaves the "CBDC" product family

  @adm-h @p2 @regression @mvp-v0.3 @UC-CB-03 @gap
  Scenario: Wallet funding stays dark until its release toggle is on
    # GAP: no release-toggle mechanism; CB-03 itself is missing (ELMS-23)
    Given the release toggle for use case "UC-CB-03" is off
    When customer "u-102" funds wallet "W-102" with 100.00 AED from deposit account "DEP-1"
    Then the request is forbidden
