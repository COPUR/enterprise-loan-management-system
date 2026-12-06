package com.amanahfi.cbdc.journeys.acceptance;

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

public class CbJ3SweepAuditJourneySteps {

    private static final String HOLDER_SCOPES =
            "cbdc:mandate.write cbdc:mandate.read cbdc:journey.execute cbdc:journey.read cbdc:wallet.fund cbdc:wallet.read cbdc:wallet.credit";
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

    private final Map<String, String> walletIds = new HashMap<>();
    private final Map<String, String> depositIds = new HashMap<>();
    private final Map<String, String> linkedDepositAliases = new HashMap<>();
    private final Map<String, String> transferIds = new HashMap<>();
    private final Map<String, String> transferIdempotencyKeys = new HashMap<>();
    private final Map<String, BigInteger> transferAmounts = new HashMap<>();

    private BigInteger conservedBaselineTotalMinor = BigInteger.ZERO;
    private BigInteger lastIncomingTransferMinor = BigInteger.ZERO;
    private String lastTransferExecutionId;
    private String lastTransferWalletAlias;
    private String lastComplianceWalletAlias;
    private String lastComplianceReason;
    private HttpResponse<String> lastResponse;
    private JsonNode lastJson;

    public CbJ3SweepAuditJourneySteps() {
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

        this.runSuffix = UUID.randomUUID().toString().substring(0, 8);
        this.citizenSubject = "citizen-j3-" + this.runSuffix;
        this.holderToken = issueRs256Jwt(this.citizenSubject, HOLDER_SCOPES);
        this.kycVerifierToken = issueRs256Jwt("kyc-verifier-j3-" + this.runSuffix, KYC_VERIFIER_SCOPES);
        this.complianceToken = issueRs256Jwt("compliance-officer-j3-" + this.runSuffix, COMPLIANCE_SCOPES);

        provisionTrustedKyc(this.citizenSubject, "PASSED", "eid-j3-" + this.runSuffix);

        HttpResponse<String> limitsRes = sendAuthenticatedGet("/api/v1/cbdc/journeys/config/tier-limits", this.holderToken);
        assertThat(limitsRes.statusCode())
                .as("GET /config/tier-limits status; body=%s", limitsRes.body())
                .isEqualTo(200);
        BigInteger tier3Max = objectMapper.readTree(limitsRes.body())
                .path("tiers").path("TIER_3").path("maxHoldingMinor").bigIntegerValue();
        assertThat(tier3Max).isEqualByComparingTo(BigInteger.valueOf(5_000_000L));
    }

    @Given("wallet {string} is linked to deposit account {string} with a holding limit configured for its KYC tier")
    public void walletIsLinkedToDepositAccountWithHoldingLimit(String walletAlias, String depositAlias) throws Exception {
        String actualDepositId = depositIds.computeIfAbsent(depositAlias, a -> a + "-" + this.runSuffix);
        String actualWalletId = walletIds.computeIfAbsent(walletAlias, a -> a + "-" + this.runSuffix);
        linkedDepositAliases.put(walletAlias, depositAlias);

        registerDeposit(actualDepositId, BigInteger.ZERO);
        String mandateId = createMandate(actualWalletId);
        openWallet(mandateId, actualWalletId, actualDepositId, "TIER_3");
    }

    @Given("wallet {string} has a balance of {bigdecimal} AED")
    public void walletHasABalanceOfAed(String walletAlias, BigDecimal amountAed) throws Exception {
        String actualWalletId = walletIds.get(walletAlias);
        if (actualWalletId == null) {
            actualWalletId = walletAlias + "-" + this.runSuffix;
            walletIds.put(walletAlias, actualWalletId);
            String mandateId = createMandate(actualWalletId);
            openWallet(mandateId, actualWalletId, null, "TIER_3");
        }
        BigInteger amountMinor = toMinorFils(amountAed);
        if (amountMinor.compareTo(BigInteger.ZERO) > 0) {
            String seedTransferId = "SEED-" + walletAlias + "-" + this.runSuffix;
            HttpResponse<String> seedRes = sendIncomingTransfer(
                    actualWalletId, seedTransferId, amountMinor, "idem-seed-" + seedTransferId, "SEED-INIT");
            assertThat(seedRes.statusCode())
                    .as("Seed incoming transfer for %s; body=%s", walletAlias, seedRes.body())
                    .isEqualTo(200);
        }
        String depAlias = linkedDepositAliases.get(walletAlias);
        BigInteger depositBal = depAlias != null ? fetchDepositBalance(depositIds.get(depAlias)) : BigInteger.ZERO;
        this.conservedBaselineTotalMinor = fetchWalletBalance(actualWalletId).add(depositBal);
    }

    @Given("wallet {string} has no linked deposit account and a balance of {bigdecimal} AED")
    public void walletHasNoLinkedDepositAccountAndBalance(String walletAlias, BigDecimal amountAed) throws Exception {
        String actualWalletId = walletIds.computeIfAbsent(walletAlias, a -> a + "-" + this.runSuffix);
        String mandateId = createMandate(actualWalletId);
        openWallet(mandateId, actualWalletId, null, "TIER_3");
        BigInteger amountMinor = toMinorFils(amountAed);
        if (amountMinor.compareTo(BigInteger.ZERO) > 0) {
            String seedTransferId = "SEED-" + walletAlias + "-" + this.runSuffix;
            HttpResponse<String> seedRes = sendIncomingTransfer(
                    actualWalletId, seedTransferId, amountMinor, "idem-seed-" + seedTransferId, "SEED-INIT");
            assertThat(seedRes.statusCode())
                    .as("Seed incoming transfer for unlinked %s; body=%s", walletAlias, seedRes.body())
                    .isEqualTo(200);
        }
    }

    @Given("wallet {string} has received transfer {string} of {bigdecimal} AED")
    public void walletHasReceivedTransferOfAed(String walletAlias, String transferAlias, BigDecimal amountAed) throws Exception {
        String actualWalletId = walletIds.get(walletAlias);
        String actualTransferId = transferIds.computeIfAbsent(transferAlias, a -> a + "-" + this.runSuffix);
        String idemKey = transferIdempotencyKeys.computeIfAbsent(transferAlias, a -> "idem-xfer-" + actualTransferId);
        BigInteger amountMinor = toMinorFils(amountAed);
        transferAmounts.put(transferAlias, amountMinor);

        HttpResponse<String> res = sendIncomingTransfer(actualWalletId, actualTransferId, amountMinor, idemKey, "P2P-INCOMING");
        recordResponse(res);
        assertThat(res.statusCode())
                .as("Initial incoming transfer %s status; body=%s", transferAlias, res.body())
                .isEqualTo(200);
        assertThat(this.lastJson.path("idempotentReplay").asBoolean()).isFalse();
        this.lastTransferExecutionId = this.lastJson.path("executionId").asText();
        this.lastTransferWalletAlias = walletAlias;
        this.lastIncomingTransferMinor = amountMinor;
    }

    @When("wallet {string} receives a transfer of {bigdecimal} AED")
    public void walletReceivesATransferOfAed(String walletAlias, BigDecimal amountAed) throws Exception {
        String actualWalletId = walletIds.get(walletAlias);
        String actualTransferId = "XFER-" + walletAlias + "-" + UUID.randomUUID().toString().substring(0, 8);
        BigInteger amountMinor = toMinorFils(amountAed);
        this.lastIncomingTransferMinor = amountMinor;
        this.lastTransferWalletAlias = walletAlias;
        HttpResponse<String> res = sendIncomingTransfer(
                actualWalletId, actualTransferId, amountMinor, "idem-xfer-" + actualTransferId, "P2P-INCOMING");
        recordResponse(res);
        if (res.statusCode() == 200) {
            this.lastTransferExecutionId = this.lastJson.path("executionId").asText();
        }
    }

    @When("the same transfer {string} is replayed")
    public void theSameTransferIsReplayed(String transferAlias) throws Exception {
        String actualWalletId = walletIds.get(this.lastTransferWalletAlias);
        String actualTransferId = transferIds.get(transferAlias);
        String idemKey = transferIdempotencyKeys.get(transferAlias);
        BigInteger amountMinor = transferAmounts.get(transferAlias);
        HttpResponse<String> res = sendIncomingTransfer(actualWalletId, actualTransferId, amountMinor, idemKey, "P2P-INCOMING");
        recordResponse(res);
    }

    @Then("the balance of wallet {string} is {bigdecimal} AED")
    public void walletHasBalanceOfAed(String walletAlias, BigDecimal expectedAed) throws Exception {
        String actualWalletId = walletIds.get(walletAlias);
        assertThat(fetchWalletBalance(actualWalletId)).isEqualByComparingTo(toMinorFils(expectedAed));
    }

    @Then("deposit account {string} is credited {bigdecimal} AED")
    public void depositAccountIsCreditedAed(String depositAlias, BigDecimal expectedAed) throws Exception {
        BigInteger expectedMinor = toMinorFils(expectedAed);
        String actualDepositId = depositIds.get(depositAlias);
        assertThat(fetchDepositBalance(actualDepositId)).isEqualByComparingTo(expectedMinor);

        if (this.lastTransferWalletAlias != null && this.lastTransferExecutionId != null) {
            String actualWalletId = walletIds.get(this.lastTransferWalletAlias);
            HttpResponse<String> ledgerRes = sendAuthenticatedGet(
                    "/api/v1/cbdc/journeys/wallets/" + actualWalletId + "/sweep-ledger", this.holderToken);
            assertThat(ledgerRes.statusCode())
                    .as("GET /wallets/%s/sweep-ledger; body=%s", actualWalletId, ledgerRes.body())
                    .isEqualTo(200);
            JsonNode entries = objectMapper.readTree(ledgerRes.body());
            boolean hasSweepCredit = false;
            for (JsonNode e : entries) {
                if (this.lastTransferExecutionId.equals(e.path("executionId").asText())
                        && "SWEEP_DEPOSIT_CREDIT".equals(e.path("entryType").asText())
                        && expectedMinor.equals(e.path("amountMinor").bigIntegerValue())) {
                    hasSweepCredit = true;
                }
            }
            assertThat(hasSweepCredit)
                    .as("Expected SWEEP_DEPOSIT_CREDIT of %s for execution %s in %s",
                            expectedMinor, this.lastTransferExecutionId, ledgerRes.body())
                    .isTrue();
        }
    }

    @Then("deposit account {string} is credited {bigdecimal} AED in total")
    public void depositAccountIsCreditedAedInTotal(String depositAlias, BigDecimal expectedAed) throws Exception {
        String actualDepositId = depositIds.get(depositAlias);
        assertThat(fetchDepositBalance(actualDepositId)).isEqualByComparingTo(toMinorFils(expectedAed));
    }

    @Then("the total of wallet and deposit balances is conserved")
    public void theTotalOfWalletAndDepositBalancesIsConserved() throws Exception {
        String actualWalletId = walletIds.get(this.lastTransferWalletAlias);
        String depositAlias = linkedDepositAliases.get(this.lastTransferWalletAlias);
        String actualDepositId = depositIds.get(depositAlias);
        BigInteger currentTotal = fetchWalletBalance(actualWalletId).add(fetchDepositBalance(actualDepositId));
        BigInteger expectedTotal = this.conservedBaselineTotalMinor.add(this.lastIncomingTransferMinor);
        assertThat(currentTotal).isEqualByComparingTo(expectedTotal);
    }

    @Then("the replay returns the original outcome without a second side effect")
    public void theReplayReturnsOriginalOutcomeWithoutSecondSideEffect() {
        assertThat(this.lastResponse.statusCode())
                .as("Replay HTTP status; body=%s", this.lastResponse.body())
                .isEqualTo(200);
        assertThat(this.lastJson.path("idempotentReplay").asBoolean()).isTrue();
        assertThat(this.lastJson.path("executionId").asText()).isEqualTo(this.lastTransferExecutionId);
    }

    @Then("the request is rejected")
    public void theRequestIsRejected() {
        assertThat(this.lastResponse.statusCode())
                .as("Expected 422 rejection; body=%s", this.lastResponse.body())
                .isEqualTo(422);
        String contentType = this.lastResponse.headers().firstValue("Content-Type").orElse("");
        assertThat(contentType).startsWith("application/problem+json");
        assertThat(this.lastJson.path("code").asText()).isEqualTo("no_linked_deposit_account");
    }

    @When("the compliance officer applies decision {string} to wallet {string} for reason {string}")
    public void theComplianceOfficerAppliesDecisionToWalletForReason(
            String decision,
            String walletAlias,
            String reason
    ) throws Exception {
        String actualWalletId = walletIds.get(walletAlias);
        this.lastComplianceWalletAlias = walletAlias;
        this.lastComplianceReason = reason;
        if ("UNFREEZE".equalsIgnoreCase(decision)) {
            HttpResponse<String> preFreeze = sendFreezeDecision(actualWalletId, "FREEZE", "PRE_UNFREEZE_SETUP");
            assertThat(preFreeze.statusCode())
                    .as("Pre-unfreeze FREEZE setup; body=%s", preFreeze.body())
                    .isEqualTo(200);
        }
        HttpResponse<String> res = sendFreezeDecision(actualWalletId, decision, reason);
        recordResponse(res);
        assertThat(res.statusCode())
                .as("POST /wallets/%s/freeze-decisions (%s); body=%s", actualWalletId, decision, res.body())
                .isEqualTo(200);
        assertThat(this.lastJson.path("decision").asText()).isEqualTo(decision);
        assertThat(this.lastJson.path("frozen").asBoolean()).isEqualTo("FREEZE".equalsIgnoreCase(decision));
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

    private void provisionTrustedKyc(String subject, String status, String ref) throws Exception {
        Map<String, Object> body = Map.of("status", status, "verificationRef", ref);
        HttpResponse<String> res = sendAuthenticatedPut(
                "/api/v1/cbdc/journeys/kyc-records/" + subject,
                objectMapper.writeValueAsString(body),
                this.kycVerifierToken,
                "idem-j3-kyc-" + UUID.randomUUID()
        );
        assertThat(res.statusCode())
                .as("PUT /kyc-records/%s; body=%s", subject, res.body())
                .isEqualTo(200);
    }

    private void registerDeposit(String depositAccountId, BigInteger initialBalanceMinor) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("depositAccountId", depositAccountId);
        body.put("lfiCode", "LFI-FAB");
        body.put("currency", "AED");
        body.put("initialBalanceMinor", initialBalanceMinor);
        HttpResponse<String> res = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/deposits",
                objectMapper.writeValueAsString(body),
                this.holderToken,
                "idem-j3-dep-" + UUID.randomUUID()
        );
        assertThat(res.statusCode())
                .as("POST /deposits %s; body=%s", depositAccountId, res.body())
                .isEqualTo(201);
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
                "idem-j3-m-" + UUID.randomUUID()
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
                "idem-j3-w-" + UUID.randomUUID()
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

    private HttpResponse<String> sendFreezeDecision(String walletId, String decision, String reason) throws Exception {
        Map<String, Object> body = Map.of("decision", decision, "reason", reason);
        return sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/wallets/" + walletId + "/freeze-decisions",
                objectMapper.writeValueAsString(body),
                this.complianceToken,
                "idem-j3-freeze-" + UUID.randomUUID()
        );
    }

    private BigInteger fetchWalletBalance(String walletId) throws Exception {
        HttpResponse<String> res = sendAuthenticatedGet("/api/v1/cbdc/journeys/wallets/" + walletId, this.holderToken);
        assertThat(res.statusCode())
                .as("GET /wallets/%s; body=%s", walletId, res.body())
                .isEqualTo(200);
        return objectMapper.readTree(res.body()).path("balanceMinor").bigIntegerValue();
    }

    private BigInteger fetchDepositBalance(String depositId) throws Exception {
        HttpResponse<String> res = sendAuthenticatedGet("/api/v1/cbdc/journeys/deposits/" + depositId, this.holderToken);
        assertThat(res.statusCode())
                .as("GET /deposits/%s; body=%s", depositId, res.body())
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
            kid = CbJ1CucumberSpringConfiguration.EPHEMERAL_KID;
            issuer = CbJ1CucumberSpringConfiguration.EPHEMERAL_ISSUER;
            audience = CbJ1CucumberSpringConfiguration.EPHEMERAL_AUDIENCE;
            rsaPrivateKey = CbJ1CucumberSpringConfiguration.ephemeralPrivateKey();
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
