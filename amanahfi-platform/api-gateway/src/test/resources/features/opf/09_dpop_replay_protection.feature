@OF-03 @OF-FS-03 @OF-F03-02 @ELMS-7 @ST-005 @mvp-1
Feature: DPoP Replay Cache and Replay Rejection Semantics (ELMS-7 / ST-005)
  As an API Security Gateway enforcing FAPI 2.0 and RFC 9449 DPoP
  I want to cache seen DPoP proof jti values for their validity window and reject replayed proofs
  So that captured DPoP proofs cannot be replayed against protected Open Finance endpoints

  # WorkflowIdPattern: /opf/fapi2-dpop-security/dpop-enforcement/mvp-1/dpop-replay-cache/v01/reject-replayed-dpop-proof

  Background:
    Given the gateway has DPoP verification and replay protection enabled
    And the gateway protects "/api/v1/**" routes

  Scenario: Valid DPoP proof with unique jti is accepted and cached for its TTL window
    Given a client holds an EC P-256 DPoP key pair with RFC 7638 thumbprint jkt
    And an access token JWT bound to cnf.jkt
    And a signed ES256 DPoP proof with a unique jti for GET "/api/v1/payments/replay-unique"
    When the client sends GET "/api/v1/payments/replay-unique" with Authorization "DPoP <token>" and header DPoP
    Then the gateway accepts the request with status 200
    And the (jkt, jti) pair is recorded in the replay cache for maxProofAge + clockSkew

  Scenario: Replayed DPoP proof jti within TTL window is rejected with 401 and emits structured security audit event
    Given a valid ES256 DPoP proof with jti "jti-replay-001" has already been accepted once
    When the client replays the exact same DPoP proof within the TTL window
    Then the gateway rejects the replayed request with status 401 and error "invalid_dpop_proof"
    And the response includes WWW-Authenticate starting with "DPoP" and a DPoP-Nonce header
    And the gateway publishes a structured "DPOP_REPLAY_DETECTED" security audit event containing jti, jkt, method, path, error, and reason
    And the gateway increments the "gateway.dpop.replay.detections" Micrometer counter

  Scenario: Concurrent replay race with identical (jkt, jti) allows exactly one request
    Given a valid ES256 DPoP proof with a single jti
    When 5 concurrent requests are sent with the exact same DPoP proof
    Then exactly 1 request succeeds with status 200
    And the remaining 4 requests are rejected with status 401
    And 4 "DPOP_REPLAY_DETECTED" security audit events are emitted

  Scenario: Same jti used by a different key thumbprint jkt is isolated and accepted
    Given client key A has already used jti "shared-jti-001"
    When client key B sends a valid DPoP proof with the same jti "shared-jti-001"
    Then the gateway accepts client key B's request with status 200

  Scenario: Replay cache entry expires after its TTL window elapses
    Given a (jkt, jti) entry was recorded in the replay cache with a TTL window
    When the TTL window elapses
    Then the replay cache no longer treats that (jkt, jti) as an active replay
