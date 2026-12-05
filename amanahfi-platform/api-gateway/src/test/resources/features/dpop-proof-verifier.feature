Feature: Gateway DPoP Proof Verification (ST-004)
  As an API Security Gateway enforcing FAPI 2.0 and RFC 9449
  I want to cryptographically verify DPoP proof JWTs and token binding on protected routes
  So that stolen bearer tokens cannot be replayed without possession of the bound private key

  Background:
    Given the gateway has DPoP verification enabled from environment configuration
    And the gateway protects "/api/v1/**" routes while leaving "/actuator/health" public

  Scenario: Valid ES256 DPoP proof with Authorization DPoP scheme and matching cnf.jkt succeeds
    Given a client holds an EC P-256 DPoP key pair with RFC 7638 thumbprint jkt
    And an access token JWT bound to cnf.jkt
    And a signed ES256 DPoP proof for GET "/api/v1/payments/123" with matching ath
    When the client sends GET "/api/v1/payments/123" with Authorization "DPoP <token>" and header DPoP
    Then the gateway accepts the request with status 200
    And the downstream service receives X-DPoP-JKT equal to the verified thumbprint
    And any forged incoming X-DPoP-JKT header from the client is replaced

  Scenario: Forged DPoP proof signature is rejected with 401 and DPoP challenge
    Given a DPoP proof whose JWS signature was tampered or signed by another key
    When the client sends GET "/api/v1/payments/123"
    Then the gateway rejects the request with status 401
    And the response includes WWW-Authenticate starting with "DPoP"
    And the response includes a DPoP-Nonce header

  Scenario: Protected non-payment routes under /api/v1/** enforce DPoP verification
    Given a valid access token without a DPoP header
    When the client sends GET "/api/v1/accounts/ACC-001"
    Then the gateway rejects the request with status 401
    And the response includes WWW-Authenticate starting with "DPoP"

  Scenario: Access token cnf.jkt mismatch against proof JWK thumbprint is rejected
    Given an access token bound to key A
    And a valid DPoP proof signed by key B
    When the client sends GET "/api/v1/murabaha/contracts"
    Then the gateway rejects the request with status 401

  Scenario: Public health endpoint does not require DPoP proof
    When an unauthenticated client sends GET "/actuator/health" without DPoP
    Then the gateway allows the request with status 200

  Scenario: Replayed DPoP jti for the same key thumbprint is rejected with 401
    Given a valid ES256 DPoP proof has already been accepted once
    When the client replays the exact same DPoP proof within the proof age window
    Then the gateway rejects the replayed request with status 401 and error "invalid_dpop_proof"
    And the gateway publishes a DPOP_VALIDATION_FAILED audit event

  Scenario: High-value payment routes enforce SCOPE_high-value before general payment matching
    Given an access token without scope "high-value" and a valid DPoP proof
    When the client sends GET "/api/v1/payments/high-value/9001"
    Then the gateway rejects the request with status 403
