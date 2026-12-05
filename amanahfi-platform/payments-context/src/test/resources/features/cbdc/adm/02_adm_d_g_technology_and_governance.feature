# TOGAF ADM iteration 1: Phase D (technology NFRs) and Phase G (contract and architecture compliance).
# NFRs from business-choreography/cbdc.md: p95 < 300 ms for synchronous reads; outbox for every state change; OTel attributes agent.id, mandate.id, consent.id.
@mvp @cbdc @CB-J2
Feature: CBDC ADM technology objectives and contract compliance
  As the Digital Dirham technology architect
  I want non-functional objectives and contract compliance tested in CI
  So that the wallet stays fast, observable and true to a published contract

  Background:
    Given the "CBDC" acceptance stack is running
    And wallet "W-100" has a balance of 1000.00 AED

  @adm-d @p1 @regression @mvp-v0.2 @UC-CB-02
  Scenario: CBDC balance reads meet the 300 ms p95 objective
    # API: GET /api/v1/cbdc/digital-dirham/wallet/{walletId}/balance
    When the "wallet balance" operation is called 200 times
    Then the p95 response time is under 300 ms

  @adm-d @p1 @regression @mvp-v0.2 @UC-CB-04
  Scenario: The CBDC transfer journey is traceable and leaks no secrets
    When wallet "W-100" sends 150.00 AED to wallet "W-200" as transfer "T-D1"
    Then the trace of the journey carries the attributes "agent.id,mandate.id"
    And no secret value appears in logs, events or responses

  @adm-g @p1 @regression @mvp-v0.1 @UC-CB-04 @gap
  Scenario: The CBDC API has a published OpenAPI contract
    # GAP: CBDCController (/api/v1/cbdc) has no OpenAPI file in enterprise-loan-management-system api/openapi/
    Then repository "enterprise-loan-management-system" publishes an API contract for "/api/v1/cbdc"

  @adm-g @p1 @regression @mvp-v0.2
  Scenario: The CBDC domain layer is free of adapter and framework code
    # ADR conformance: ports and adapters; checked with an architecture test (for example ArchUnit)
    Then the domain layer of "amanahfi-platform/cbdc" depends on no adapter or framework code
