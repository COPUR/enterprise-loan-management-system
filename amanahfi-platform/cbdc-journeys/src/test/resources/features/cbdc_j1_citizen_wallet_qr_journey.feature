@mvp @cbdc @CB-J1
Feature: CB-J1 Citizen Tiered KYC Wallet Onboarding, Reverse Waterfall Funding, and Merchant QR Payment

  @p0 @smoke
  Scenario: Citizen opens TIER_2 wallet, funds with reverse waterfall sweep, pays merchant via QR, and verifies balance and audit receipt
    Given the CBDC journeys service is healthy
    And an authenticated citizen has an active "TIER_2" mandate with per-tx cap 50000 and daily cap 150000 allowing "LFI-FAB" and "MERCH-CARREFOUR-01"
    When the citizen opens a "TIER_2" wallet at "LFI-FAB" linked to deposit "DEP-AE-001" and funds 300000 "AED" minor units
    Then 250000 "AED" minor units are settled in the CBDC wallet and 50000 minor units are swept back via reverse waterfall
    When the citizen pays merchant "MERCH-CARREFOUR-01" via "QR_MERCHANT" for 15000 "AED" minor units
    Then the payment succeeds with status "COMPLETED"
    And the CBDC wallet balance is 235000 "AED" minor units and swept deposit total is 50000
    And the CBDC audit trail contains approved receipts for journeys "CB-J1" and "CB-J2"

  @p0 @security
  Scenario: Unauthenticated citizen request without JWT and DPoP proof is rejected with HTTP 401 problem+json
    Given the CBDC journeys service is healthy
    When an unauthenticated citizen requests the CBDC audit trail without JWT or DPoP proof
    Then the request is rejected with HTTP 401 and RFC 9457 "application/problem+json"

  @p0 @limits
  Scenario: Merchant QR payment exceeding TIER_2 per-transaction cap is rejected with HTTP 422 and leaves wallet balance unchanged
    Given the CBDC journeys service is healthy
    And an authenticated citizen has an active "TIER_2" mandate with per-tx cap 50000 and daily cap 150000 allowing "LFI-FAB" and "MERCH-CARREFOUR-01"
    And the citizen opens a "TIER_2" wallet at "LFI-FAB" linked to deposit "DEP-AE-002" and funds 300000 "AED" minor units
    When the citizen pays merchant "MERCH-CARREFOUR-01" via "QR_MERCHANT" for 60000 "AED" minor units
    Then the payment is rejected with HTTP 422 and RFC 9457 "application/problem+json"
    And the CBDC wallet balance remains 250000 "AED" minor units
