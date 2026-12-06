@mvp2 @cbdc @CB-J2-FUND @UC-CB-03
Feature: CB-J2-FUND Citizen Wallet 1:1 Funding from Deposit and Holding Limit Enforcement

  @p0 @e2e @mvp2 @CB-J2-FUND
  Scenario: Citizen with TIER_1 wallet and deposit balance funds 1:1 within configured holding limit and retries idempotently
    Given the CBDC funding service is healthy and returns configured tier limits
    And an authenticated citizen opens an empty "TIER_1" wallet at "LFI-FAB" with a funded linked deposit account
    When the citizen funds the "TIER_1" wallet from the linked deposit within the configured holding limit
    Then the direct funding succeeds 1:1 with status "COMPLETED"
    And the funded CBDC wallet balance increases 1:1 and the linked deposit is debited once
    And paired double-entry ledger entries "DEPOSIT_DEBIT" and "CBDC_WALLET_CREDIT" exist for the wallet
    When the citizen retries the exact same direct funding request with the same Idempotency-Key
    Then the retry returns idempotentReplay true with no additional wallet credit or deposit debit

  @p0 @regression @mvp2 @CB-J2-FUND
  Scenario: Funding a TIER_1 wallet beyond the configured holding limit is refused and nothing moves
    Given the CBDC funding service is healthy and returns configured tier limits
    And an authenticated citizen opens an empty "TIER_1" wallet at "LFI-FAB" with a funded linked deposit account
    And the citizen funds the "TIER_1" wallet from the linked deposit within the configured holding limit
    When the citizen attempts to fund the "TIER_1" wallet above the configured holding limit
    Then the direct funding is refused with HTTP 422 problem+json code "holding_limit_exceeded" and clear message
    And neither the CBDC wallet balance nor the linked deposit balance or debit count changed

  @p0 @security @mvp2 @CB-J2-FUND
  Scenario: Direct funding without fund scope and failed-KYC wallet onboarding are denied
    Given the CBDC funding service is healthy and returns configured tier limits
    And an authenticated citizen opens an empty "TIER_1" wallet at "LFI-FAB" with a funded linked deposit account
    When the citizen attempts to fund the wallet with a token lacking fund scope
    Then the direct funding is denied with HTTP 403 problem+json code "forbidden" and nothing moves
    When a citizen with failed KYC attempts to open a "TIER_1" wallet at "LFI-FAB"
    Then wallet onboarding is refused with HTTP 403 problem+json code "kyc_verification_failed" and no wallet exists

  @p0 @security @mvp2 @CB-J2-FUND
  Scenario: Untrusted request body kycStatus PASSED without a trusted KYC record is rejected
    Given the CBDC funding service is healthy and returns configured tier limits
    And an authenticated citizen opens an empty "TIER_1" wallet at "LFI-FAB" with a funded linked deposit account
    When an unverified citizen with no KYC record attempts to open a "TIER_1" wallet at "LFI-FAB" passing body kycStatus "PASSED"
    Then unverified wallet onboarding is refused with HTTP 403 problem+json code "kyc_verification_failed" and no wallet exists
