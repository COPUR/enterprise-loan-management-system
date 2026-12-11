package com.amanahfi.cbdc.journeys.p2p.acceptance;

import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

public class CbJ4P2pFreezeJourneySteps {

    private static final String HOLDER_SCOPES =
            "cbdc:mandate.write cbdc:mandate.read cbdc:journey.execute cbdc:journey.read cbdc:wallet.fund cbdc:wallet.read cbdc:wallet.credit cbdc:wallet.transfer";
    private static final String KYC_VERIFIER_SCOPES = "cbdc:kyc.write cbdc:kyc.read";
    private static final String COMPLIANCE_SCOPES = "cbdc:compliance.freeze cbdc:journey.read cbdc:wallet.read";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    @LocalServerPort
    private int localServerPort;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final KeyPair dpopEcKeyPair = generateEcKeyPair();

    private String runSuffix;
    private String citizenSubject;
    private String holderToken;
    private String kycVerifierToken;
    private String complianceToken;
    private String operatorToken;

    private final Map<String, String> walletIds = new HashMap<>();
    private final Map<String, String> walletStates = new HashMap<>();
    private final Map<String, String> transferIds = new HashMap<>();
    private final Map<String, String> transferIdempotencyKeys = new HashMap<>();

    private boolean assertionPhase = false;
    private String lastP2pRequestJson;
    private String lastP2pIdempotencyKey;
    private String lastConfirmedExecutionId;
    private String lastComplianceWalletAlias;
    private String lastComplianceReason;
    private HttpResponse<String> lastResponse;
    private JsonNode lastJson;

    public CbJ4P2pFreezeJourneySteps() {
    }

    @Given("the {string} acceptance stack is running")
    public void theAcceptanceStackIsRunning(String familyName) throws Exception {
        assertThat(familyName).isEqualTo("CBDC");
        HttpRequest healthReq = HttpRequest.newBuilder(URI.create(resolveBaseUrl() + "/actuator/health"))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> healthRes = httpClient.send(healthReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(healthRes.statusCode())
                .as("GET /actuator/health status; body=%s", healthRes.body())
                .isEqualTo(200);
        assertThat(objectMapper.readTree(healthRes.body()).path("status").asText()).isEqualTo("UP");

        this.assertionPhase = false;
        this.runSuffix = UUID.randomUUID().toString().substring(0, 8);
        this.citizenSubject = "citizen-j4-" + this.runSuffix;
        this.holderToken = issueRs256Jwt(this.citizenSubject, HOLDER_SCOPES);
        this.kycVerifierToken = issueRs256Jwt("kyc-verifier-j4-" + this.runSuffix, KYC_VERIFIER_SCOPES);
        this.complianceToken = issueRs256Jwt("compliance-officer-j4-" + this.runSuffix, COMPLIANCE_SCOPES);
        // ELMS #160 P1(b): outbox reads are operator-only (Keycloak realm role cbdc-operator)
        this.operatorToken = issueRs256Jwt("cbdc-operator-j4-" + this.runSuffix, "cbdc:journey.read", java.util.List.of("cbdc-operator"));

        provisionTrustedKyc(this.citizenSubject, "PASSED", "eid-j4-" + this.runSuffix);
    }

    @Given("wallet {string} has a balance of {bigdecimal} AED")
    public void walletHasABalanceOfAed(String walletAlias, BigDecimal amountAed) throws Exception {
        BigInteger targetMinor = toMinorFils(amountAed);
        if (this.assertionPhase) {
            String actualWalletId = walletIds.get(walletAlias);
            assertThat(actualWalletId)
                    .as("Wallet %s was not initialized before balance verification", walletAlias)
                    .isNotNull();
            assertThat(fetchWalletBalance(actualWalletId)).isEqualByComparingTo(targetMinor);
            return;
        }

        String actualWalletId = ensureWalletOpen(walletAlias);
        if (targetMinor.compareTo(BigInteger.ZERO) > 0) {
            String seedTransferId = "SEED-" + walletAlias + "-" + this.runSuffix;
            HttpResponse<String> seedRes = sendIncomingTransfer(
                    actualWalletId, seedTransferId, targetMinor, "idem-seed-" + seedTransferId, "SEED-INIT");
            assertThat(seedRes.statusCode())
                    .as("Seed incoming transfer for %s; body=%s", walletAlias, seedRes.body())
                    .isEqualTo(200);
        }
    }

    @Given("wallet {string} is in state {string}")
    public void walletIsInState(String walletAlias, String targetState) throws Exception {
        String actualWalletId = ensureWalletOpen(walletAlias);
        String currentState = walletStates.getOrDefault(walletAlias, "active");
        if ("frozen".equalsIgnoreCase(targetState) && !"frozen".equalsIgnoreCase(currentState)) {
            HttpResponse<String> res = sendFreezeEndpoint(actualWalletId, "freeze", "SCENARIO_TARGET_FROZEN");
            assertThat(res.statusCode())
                    .as("POST /digital-dirham/wallet/%s/freeze; body=%s", actualWalletId, res.body())
                    .isEqualTo(200);
            walletStates.put(walletAlias, "frozen");
        } else if ("active".equalsIgnoreCase(targetState) && "frozen".equalsIgnoreCase(currentState)) {
            HttpResponse<String> res = sendFreezeEndpoint(actualWalletId, "unfreeze", "SCENARIO_TARGET_ACTIVE");
            assertThat(res.statusCode())
                    .as("POST /digital-dirham/wallet/%s/unfreeze; body=%s", actualWalletId, res.body())
                    .isEqualTo(200);
            walletStates.put(walletAlias, "active");
        } else {
            walletStates.putIfAbsent(walletAlias, "active");
        }
    }

    @Given("wallet {string} has sent {bigdecimal} AED to wallet {string} as transfer {string}")
    public void walletHasSentAedToWalletAsTransfer(
            String sourceAlias,
            BigDecimal amountAed,
            String targetAlias,
            String transferAlias
    ) throws Exception {
        HttpResponse<String> res = executeP2pSend(sourceAlias, amountAed, targetAlias, transferAlias);
        assertThat(res.statusCode())
                .as("Initial P2P transfer %s status; body=%s", transferAlias, res.body())
                .isIn(200, 201);
        assertThat(this.lastJson.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(this.lastJson.path("idempotentReplay").asBoolean()).isFalse();
        this.lastConfirmedExecutionId = this.lastJson.path("executionId").asText();
    }

    @Given("the compliance officer has frozen wallet {string} for reason {string}")
    public void theComplianceOfficerHasFrozenWalletForReason(String walletAlias, String reason) throws Exception {
        String actualWalletId = ensureWalletOpen(walletAlias);
        this.lastComplianceWalletAlias = walletAlias;
        this.lastComplianceReason = reason;
        HttpResponse<String> res = sendFreezeEndpoint(actualWalletId, "freeze", reason);
        recordResponse(res);
        assertThat(res.statusCode())
                .as("POST /digital-dirham/wallet/%s/freeze; body=%s", actualWalletId, res.body())
                .isEqualTo(200);
        assertThat(this.lastJson.path("frozen").asBoolean()).isTrue();
        walletStates.put(walletAlias, "frozen");
    }

    @Given("the compliance officer has unfrozen wallet {string}")
    public void theComplianceOfficerHasUnfrozenWallet(String walletAlias) throws Exception {
        String actualWalletId = ensureWalletOpen(walletAlias);
        this.lastComplianceWalletAlias = walletAlias;
        this.lastComplianceReason = "CLEARED_REVIEW";
        HttpResponse<String> res = sendFreezeEndpoint(actualWalletId, "unfreeze", this.lastComplianceReason);
        recordResponse(res);
        assertThat(res.statusCode())
                .as("POST /digital-dirham/wallet/%s/unfreeze; body=%s", actualWalletId, res.body())
                .isEqualTo(200);
        assertThat(this.lastJson.path("frozen").asBoolean()).isFalse();
        walletStates.put(walletAlias, "active");
    }

    @When("wallet {string} sends {bigdecimal} AED to wallet {string} as transfer {string}")
    public void walletSendsAedToWalletAsTransfer(
            String sourceAlias,
            BigDecimal amountAed,
            String targetAlias,
            String transferAlias
    ) throws Exception {
        this.assertionPhase = true;
        HttpResponse<String> res = executeP2pSend(sourceAlias, amountAed, targetAlias, transferAlias);
        if (res.statusCode() == 200 || res.statusCode() == 201) {
            this.lastConfirmedExecutionId = this.lastJson.path("executionId").asText();
        }
    }

    @When("the same request is retried")
    public void theSameRequestIsRetried() throws Exception {
        this.assertionPhase = true;
        assertThat(this.lastP2pRequestJson).isNotNull();
        assertThat(this.lastP2pIdempotencyKey).isNotNull();
        HttpResponse<String> res = sendAuthenticatedPost(
                "/api/v1/cbdc/digital-dirham/transfer",
                this.lastP2pRequestJson,
                this.holderToken,
                this.lastP2pIdempotencyKey
        );
        recordResponse(res);
    }

    @Then("transfer {string} has status {string}")
    public void transferHasStatus(String transferAlias, String expectedStatus) throws Exception {
        assertThat(this.lastResponse.statusCode())
                .as("P2P transfer %s HTTP status; body=%s", transferAlias, this.lastResponse.body())
                .isIn(200, 201);
        assertThat(this.lastJson.path("status").asText()).isEqualTo(expectedStatus);

        String actualTransferId = transferIds.get(transferAlias);
        HttpResponse<String> statusRes = sendAuthenticatedGet(
                "/api/v1/cbdc/digital-dirham/transfer/" + actualTransferId + "/status",
                this.holderToken
        );
        assertThat(statusRes.statusCode())
                .as("GET /digital-dirham/transfer/%s/status; body=%s", actualTransferId, statusRes.body())
                .isEqualTo(200);
        JsonNode statusJson = objectMapper.readTree(statusRes.body());
        assertThat(statusJson.path("transferId").asText()).isEqualTo(actualTransferId);
        assertThat(statusJson.path("status").asText()).isEqualTo(expectedStatus);
    }

    @Then("domain event {string} is recorded for transfer {string}")
    public void domainEventIsRecordedForTransfer(String expectedEventName, String transferAlias) throws Exception {
        String actualTransferId = transferIds.get(transferAlias);
        HttpResponse<String> outboxRes = sendAuthenticatedGet(
                "/api/v1/cbdc/journeys/outbox?topic=cbdc.p2p.confirmed.v1&transferId=" + actualTransferId,
                this.operatorToken
        );
        assertThat(outboxRes.statusCode())
                .as("GET /outbox for transfer %s; body=%s", actualTransferId, outboxRes.body())
                .isEqualTo(200);
        JsonNode events = objectMapper.readTree(outboxRes.body());
        boolean matched = false;
        for (JsonNode evt : events) {
            JsonNode payload = evt.path("payload");
            if (expectedEventName.equals(payload.path("eventName").asText())
                    && actualTransferId.equals(payload.path("transferId").asText())) {
                matched = true;
                break;
            }
        }
        assertThat(matched)
                .as("Expected outbox event %s for transfer %s in %s", expectedEventName, actualTransferId, outboxRes.body())
                .isTrue();
    }

    @Then("the request is rejected")
    public void theRequestIsRejected() {
        assertThat(this.lastResponse.statusCode())
                .as("Expected 400 or 422 rejection; body=%s", this.lastResponse.body())
                .isIn(400, 422);
        String contentType = this.lastResponse.headers().firstValue("Content-Type").orElse("");
        assertThat(contentType).startsWith("application/problem+json");
    }

    @Then("the request is rejected as a conflict")
    public void theRequestIsRejectedAsAConflict() {
        assertThat(this.lastResponse.statusCode())
                .as("Expected 409 conflict rejection; body=%s", this.lastResponse.body())
                .isEqualTo(409);
        String contentType = this.lastResponse.headers().firstValue("Content-Type").orElse("");
        assertThat(contentType).startsWith("application/problem+json");
        assertThat(this.lastJson.path("code").asText()).isEqualTo("wallet_frozen");
    }

    @Then("the retry returns the original outcome without a second side effect")
    public void theRetryReturnsTheOriginalOutcomeWithoutASecondSideEffect() {
        assertThat(this.lastResponse.statusCode())
                .as("P2P retry HTTP status; body=%s", this.lastResponse.body())
                .isEqualTo(200);
        assertThat(this.lastJson.path("idempotentReplay").asBoolean()).isTrue();
        assertThat(this.lastJson.path("status").asText()).isEqualTo("CONFIRMED");
        if (this.lastConfirmedExecutionId != null && !this.lastConfirmedExecutionId.isBlank()) {
            assertThat(this.lastJson.path("executionId").asText()).isEqualTo(this.lastConfirmedExecutionId);
        }
    }

    @Then("an audit record is written for decision {string}")
    public void anAuditRecordIsWrittenForDecision(String expectedDecision) throws Exception {
        String actualWalletId = walletIds.get(this.lastComplianceWalletAlias);
        HttpResponse<String> auditRes = sendAuthenticatedGet("/api/v1/cbdc/journeys/audit", this.complianceToken);
        assertThat(auditRes.statusCode())
                .as("GET /audit status; body=%s", auditRes.body())
                .isEqualTo(200);
        JsonNode audits = objectMapper.readTree(auditRes.body());
        boolean matched = false;
        for (JsonNode entry : audits) {
            if (actualWalletId.equals(entry.path("walletId").asText())
                    && expectedDecision.equals(entry.path("decision").asText())
                    && entry.path("reason").asText("").contains(this.lastComplianceReason)
                    && entry.path("traceparent").asText("").matches("^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$")) {
                matched = true;
                break;
            }
        }
        assertThat(matched)
                .as("Expected audit record decision=%s reason=%s for wallet=%s in %s",
                        expectedDecision, this.lastComplianceReason, actualWalletId, auditRes.body())
                .isTrue();
    }

    private HttpResponse<String> executeP2pSend(
            String sourceAlias,
            BigDecimal amountAed,
            String targetAlias,
            String transferAlias
    ) throws Exception {
        String actualSourceId = ensureWalletOpen(sourceAlias);
        String actualTargetId = ensureWalletOpen(targetAlias);
        String actualTransferId = transferIds.computeIfAbsent(transferAlias, a -> a + "-" + this.runSuffix);
        String idemKey = transferIdempotencyKeys.computeIfAbsent(transferAlias, a -> actualTransferId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sourceWalletId", actualSourceId);
        body.put("targetWalletId", actualTargetId);
        body.put("amountMinor", toMinorFils(amountAed));
        body.put("currency", "AED");
        body.put("transferId", actualTransferId);
        this.lastP2pRequestJson = objectMapper.writeValueAsString(body);
        this.lastP2pIdempotencyKey = idemKey;

        HttpResponse<String> res = sendAuthenticatedPost(
                "/api/v1/cbdc/digital-dirham/transfer",
                this.lastP2pRequestJson,
                this.holderToken,
                this.lastP2pIdempotencyKey
        );
        recordResponse(res);
        return res;
    }

    private String ensureWalletOpen(String walletAlias) throws Exception {
        String existing = walletIds.get(walletAlias);
        if (existing != null) {
            return existing;
        }
        String actualWalletId = walletAlias + "-" + this.runSuffix;
        walletIds.put(walletAlias, actualWalletId);
        String mandateId = createMandate(actualWalletId);
        openWallet(mandateId, actualWalletId, null, "TIER_3");
        walletStates.put(walletAlias, "active");
        return actualWalletId;
    }

    private void provisionTrustedKyc(String subject, String status, String ref) throws Exception {
        Map<String, Object> body = Map.of("status", status, "verificationRef", ref);
        HttpResponse<String> res = sendAuthenticatedPut(
                "/api/v1/cbdc/journeys/kyc-records/" + subject,
                objectMapper.writeValueAsString(body),
                this.kycVerifierToken,
                "idem-j4-kyc-" + UUID.randomUUID()
        );
        assertThat(res.statusCode())
                .as("PUT /kyc-records/%s; body=%s", subject, res.body())
                .isEqualTo(200);
    }

    private String createMandate(String walletId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("agentId", this.citizenSubject);
        body.put("holderWalletId", walletId);
        body.put("currency", "AED");
        body.put("perTxCapMinor", 10_000_000L);
        body.put("dailyCapMinor", 50_000_000L);
        body.put("hitlThresholdMinor", 50_000_000L);
        body.put("allowedJourneys", Set.of("CB-J1", "CB-J2-FUND", "CB-J3-SWEEP"));
        body.put("allowedCounterparties", Set.of("LFI-FAB"));
        body.put("allowedCorridors", Set.of("DOMESTIC"));
        body.put("expiresAt", Instant.now().plusSeconds(3600).toString());

        HttpResponse<String> res = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/mandates",
                objectMapper.writeValueAsString(body),
                this.holderToken,
                "idem-j4-m-" + UUID.randomUUID()
        );
        assertThat(res.statusCode())
                .as("POST /mandates for %s; body=%s", walletId, res.body())
                .isEqualTo(201);
        return objectMapper.readTree(res.body()).path("mandateId").asText();
    }

    private void openWallet(String mandateId, String walletId, String linkedDepositAccountId, String tier) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mandateId", mandateId);
        body.put("walletId", walletId);
        body.put("lfiCode", "LFI-FAB");
        body.put("linkedDepositAccountId", linkedDepositAccountId);
        body.put("tier", tier);
        body.put("currency", "AED");
        HttpResponse<String> res = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/wallets",
                objectMapper.writeValueAsString(body),
                this.holderToken,
                "idem-j4-w-" + UUID.randomUUID()
        );
        assertThat(res.statusCode())
                .as("POST /wallets %s; body=%s", walletId, res.body())
                .isEqualTo(201);
    }

    private HttpResponse<String> sendIncomingTransfer(
            String walletId,
            String transferId,
            BigInteger amountMinor,
            String idempotencyKey,
            String senderRef
    ) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("transferId", transferId);
        body.put("amountMinor", amountMinor);
        body.put("currency", "AED");
        body.put("senderRef", senderRef);
        return sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/wallets/" + walletId + "/incoming-transfers",
                objectMapper.writeValueAsString(body),
                this.holderToken,
                idempotencyKey
        );
    }

    private HttpResponse<String> sendFreezeEndpoint(String walletId, String action, String reason) throws Exception {
        Map<String, Object> body = Map.of("reason", reason);
        return sendAuthenticatedPost(
                "/api/v1/cbdc/digital-dirham/wallet/" + walletId + "/" + action,
                objectMapper.writeValueAsString(body),
                this.complianceToken,
                "idem-j4-" + action + "-" + UUID.randomUUID()
        );
    }

    private BigInteger fetchWalletBalance(String walletId) throws Exception {
        HttpResponse<String> res = sendAuthenticatedGet("/api/v1/cbdc/journeys/wallets/" + walletId, this.holderToken);
        assertThat(res.statusCode())
                .as("GET /wallets/%s; body=%s", walletId, res.body())
                .isEqualTo(200);
        return objectMapper.readTree(res.body()).path("balanceMinor").bigIntegerValue();
    }

    private static BigInteger toMinorFils(BigDecimal amountAed) {
        return amountAed.movePointRight(2).toBigIntegerExact();
    }

    private HttpResponse<String> sendAuthenticatedGet(String path, String token) throws Exception {
        String url = resolveBaseUrl() + path;
        String dpopProof = buildDpopProof("GET", url, token);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Authorization", "DPoP " + token)
                .header("DPoP", dpopProof)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> sendAuthenticatedPost(String path, String jsonBody, String token, String idempotencyKey) throws Exception {
        String url = resolveBaseUrl() + path;
        String dpopProof = buildDpopProof("POST", url, token);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Authorization", "DPoP " + token)
                .header("DPoP", dpopProof)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .header("Idempotency-Key", idempotencyKey)
                .header("traceparent", generateTraceparent())
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> sendAuthenticatedPut(String path, String jsonBody, String token, String idempotencyKey) throws Exception {
        String url = resolveBaseUrl() + path;
        String dpopProof = buildDpopProof("PUT", url, token);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Authorization", "DPoP " + token)
                .header("DPoP", dpopProof)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .header("Idempotency-Key", idempotencyKey)
                .header("traceparent", generateTraceparent())
                .PUT(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private void recordResponse(HttpResponse<String> response) throws Exception {
        this.lastResponse = response;
        String body = response.body();
        this.lastJson = (body == null || body.isBlank()) ? objectMapper.createObjectNode() : objectMapper.readTree(body);
    }

    private String resolveBaseUrl() {
        String liveUrl = readConfig("CBDC_BASE_URL");
        if (liveUrl != null) {
            return liveUrl.replaceAll("/+$", "");
        }
        if (localServerPort <= 0) {
            throw new IllegalStateException("Embedded @LocalServerPort is unavailable and CBDC_BASE_URL is not set");
        }
        return "http://localhost:" + localServerPort;
    }

    private boolean isLiveMode() {
        return readConfig("CBDC_BASE_URL") != null;
    }

    private String issueRs256Jwt(String subject, String scope) throws Exception {
        return issueRs256Jwt(subject, scope, java.util.List.of());
    }

    private String issueRs256Jwt(String subject, String scope, java.util.List<String> realmRoles) throws Exception {
        String kid;
        String issuer;
        String audience;
        PrivateKey rsaPrivateKey;

        if (isLiveMode()) {
            kid = requireConfig("CBDC_JWT_KID");
            issuer = requireConfig("CBDC_JWT_ISSUER");
            audience = requireConfig("CBDC_JWT_AUDIENCE");
            rsaPrivateKey = parsePkcs8RsaPrivateKey(requireConfig("CBDC_JWT_PRIVATE_KEY_PKCS8_B64"));
        } else {
            kid = CbJ4P2pCucumberSpringConfiguration.EPHEMERAL_KID;
            issuer = CbJ4P2pCucumberSpringConfiguration.EPHEMERAL_ISSUER;
            audience = CbJ4P2pCucumberSpringConfiguration.EPHEMERAL_AUDIENCE;
            rsaPrivateKey = CbJ4P2pCucumberSpringConfiguration.ephemeralPrivateKey();
        }

        Map<String, Object> header = Map.of("alg", "RS256", "typ", "JWT", "kid", kid);
        Instant now = Instant.now();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", subject);
        claims.put("iss", issuer);
        claims.put("aud", audience);
        claims.put("exp", now.plusSeconds(600).getEpochSecond());
        claims.put("nbf", now.minusSeconds(5).getEpochSecond());
        claims.put("scope", scope);
        if (!realmRoles.isEmpty()) {
            claims.put("realm_access", Map.of("roles", realmRoles));
        }
        claims.put("cnf", Map.of("jkt", ecThumbprint(this.dpopEcKeyPair)));

        String encodedHeader = b64u(objectMapper.writeValueAsBytes(header));
        String encodedClaims = b64u(objectMapper.writeValueAsBytes(claims));
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(rsaPrivateKey);
        signature.update((encodedHeader + "." + encodedClaims).getBytes(StandardCharsets.US_ASCII));
        return encodedHeader + "." + encodedClaims + "." + b64u(signature.sign());
    }

    private String buildDpopProof(String htm, String htu, String token) throws Exception {
        Map<String, Object> jwk = ecPublicJwk(this.dpopEcKeyPair);
        Map<String, Object> header = Map.of("alg", "ES256", "typ", "dpop+jwt", "jwk", jwk);
        byte[] athHash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("jti", UUID.randomUUID().toString());
        claims.put("htm", htm);
        claims.put("htu", htu);
        claims.put("iat", Instant.now().getEpochSecond());
        claims.put("ath", b64u(athHash));

        String encodedHeader = b64u(objectMapper.writeValueAsBytes(header));
        String encodedClaims = b64u(objectMapper.writeValueAsBytes(claims));
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(this.dpopEcKeyPair.getPrivate());
        signature.update((encodedHeader + "." + encodedClaims).getBytes(StandardCharsets.US_ASCII));
        return encodedHeader + "." + encodedClaims + "." + b64u(signature.sign());
    }

    private String ecThumbprint(KeyPair ecKeyPair) {
        JsonNode jwkNode = objectMapper.valueToTree(ecPublicJwk(ecKeyPair));
        return CbdcFapi2JwtDpopVerifier.computeRfc7638Thumbprint(jwkNode);
    }

    private static Map<String, Object> ecPublicJwk(KeyPair ecKeyPair) {
        ECPublicKey pub = (ECPublicKey) ecKeyPair.getPublic();
        return Map.of(
                "kty", "EC",
                "crv", "P-256",
                "x", b64u(toFixed32(pub.getW().getAffineX())),
                "y", b64u(toFixed32(pub.getW().getAffineY()))
        );
    }

    private static byte[] toFixed32(BigInteger value) {
        byte[] raw = value.toByteArray();
        byte[] out = new byte[32];
        if (raw.length >= 32) {
            System.arraycopy(raw, raw.length - 32, out, 0, 32);
        } else {
            System.arraycopy(raw, 0, out, 32 - raw.length, raw.length);
        }
        return out;
    }

    private static PrivateKey parsePkcs8RsaPrivateKey(String pkcs8Base64OrPem) throws Exception {
        String cleaned = pkcs8Base64OrPem
                .replaceAll("-----[^-]+-----", "")
                .replaceAll("\\s+", "");
        byte[] der = Base64.getDecoder().decode(cleaned);
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private static KeyPair generateEcKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate EC P-256 DPoP keypair", ex);
        }
    }

    private static String generateTraceparent() {
        String traceId = UUID.randomUUID().toString().replace("-", "");
        String spanId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return "00-" + traceId + "-" + spanId + "-01";
    }

    private static String b64u(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String readConfig(String key) {
        String sys = System.getProperty(key);
        if (sys != null && !sys.isBlank()) {
            return sys.trim();
        }
        String env = System.getenv(key);
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        return null;
    }

    private static String requireConfig(String key) {
        String value = readConfig(key);
        if (value == null) {
            throw new IllegalStateException("Missing required live-mode configuration property/env var: " + key);
        }
        return value;
    }
}
