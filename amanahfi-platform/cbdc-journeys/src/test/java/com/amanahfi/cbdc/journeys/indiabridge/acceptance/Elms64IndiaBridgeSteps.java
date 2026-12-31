package com.amanahfi.cbdc.journeys.indiabridge.acceptance;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgePocStatus;
import com.amanahfi.cbdc.journeys.indiabridge.infrastructure.config.CbdcIndiaBridgeProperties;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

public class Elms64IndiaBridgeSteps {

    @LocalServerPort
    private int localServerPort;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @Autowired
    private CbdcOutboxRepository outboxRepository;

    @Autowired
    private CbdcAuditDecisionRepository auditDecisionRepository;

    @Autowired
    private CbdcIndiaBridgeProperties indiaBridgeProperties;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final KeyPair dpopEcKeyPair = generateEcKeyPair();

    private String runSuffix;
    private String operatorSubject;
    private final Map<String, String> walletIds = new HashMap<>();
    private final Map<String, String> settlementIds = new HashMap<>();
    private final Map<String, Map<String, Object>> settlementPayloads = new HashMap<>();
    private JsonNode lastQuoteJson;
    private HttpResponse<String> lastResponse;
    private JsonNode lastJson;

    @Given("the {string} journeys service is running with the UAE-India bilateral CBDC bridge PoC active in simulation mode")
    public void theJourneysServiceIsRunningWithIndiaBridgePocActive(String family) throws Exception {
        assertThat(family).isEqualTo("CBDC");
        indiaBridgeProperties.setEnabled(true);
        indiaBridgeProperties.setDryRun(true);
        indiaBridgeProperties.setPocStatus(CbdcIndiaBridgePocStatus.POC_SIMULATION_ACTIVE);
        indiaBridgeProperties.setRolloutPercent(100);
        this.runSuffix = UUID.randomUUID().toString().substring(0, 8);
        this.operatorSubject = "lfi-india-operator-" + runSuffix;
        this.lastQuoteJson = null;

        HttpRequest healthReq = HttpRequest.newBuilder(URI.create(baseUrl() + "/actuator/health"))
                .GET()
                .build();
        HttpResponse<String> healthRes = httpClient.send(healthReq, HttpResponse.BodyHandlers.ofString());
        assertThat(healthRes.statusCode()).isEqualTo(200);
    }

    @Given("active UAE LFI wallet {string} has a balance of {bigdecimal} AED")
    public void activeUaeLfiWalletHasABalanceOfAed(String alias, BigDecimal amountAed) {
        String actualId = alias + "-" + runSuffix;
        walletIds.put(alias, actualId);
        BigInteger balanceMinor = toMinor(amountAed);
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of(operatorSubject),
                actualId,
                "LFI-FAB",
                "DEP-" + actualId,
                CbdcWalletTier.TIER_4,
                "AED",
                CbdcWalletTier.TIER_4.offlineCapMinor()
        );
        wallet.fundWithReverseWaterfall(balanceMinor, balanceMinor.add(BigInteger.valueOf(100_000_00L)));
        walletRepository.save(wallet);
    }

    @Given("the UAE-India corridor {string} with partner central bank {string} is active for PoC simulation")
    public void theUaeIndiaCorridorIsActiveForPocSimulation(String corridorId, String partnerCb) throws Exception {
        assertThat(corridorId).isEqualTo("UAE-IN");
        assertThat(partnerCb).isEqualTo("RBI");
        indiaBridgeProperties.setPocStatus(CbdcIndiaBridgePocStatus.POC_SIMULATION_ACTIVE);
        String token = issueJwt(operatorSubject, "cbdc:india.bridge.read", List.of("cbdc-operator"));
        HttpResponse<String> res = sendAuthenticated("GET", "/api/v1/cbdc/digital-dirham/india-bridge/corridor", token, null, null);
        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode node = objectMapper.readTree(res.body());
        assertThat(node.path("corridorId").asText()).isEqualTo("UAE-IN");
        assertThat(node.path("partnerCentralBankCode").asText()).isEqualTo("RBI");
        assertThat(node.path("simulationPermitted").asBoolean()).isTrue();
    }

    @Given("the UAE-India corridor {string} PoC status is {string}")
    public void theUaeIndiaCorridorPocStatusIs(String corridorId, String pocStatus) {
        assertThat(corridorId).isEqualTo("UAE-IN");
        indiaBridgeProperties.setPocStatus(CbdcIndiaBridgePocStatus.valueOf(pocStatus));
    }

    @When("an operator with scope {string} requests an AED-to-INR FX quote for {bigdecimal} AED on corridor {string}")
    public void anOperatorRequestsAnAedToInrFxQuote(String scope, BigDecimal amountAed, String corridorId) throws Exception {
        String token = issueJwt(operatorSubject, scope, List.of("cbdc-operator"));
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("corridorId", corridorId);
        req.put("sourceAmountMinor", toMinor(amountAed));
        req.put("sourceCurrency", "AED");
        req.put("targetCurrency", "INR");
        HttpResponse<String> res = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/india-bridge/quotes",
                token,
                null,
                objectMapper.writeValueAsString(req)
        );
        assertThat(res.statusCode()).isEqualTo(201);
        lastQuoteJson = objectMapper.readTree(res.body());
        assertThat(lastQuoteJson.path("quoteId").asText()).isNotBlank();
        assertThat(lastQuoteJson.path("targetCurrency").asText()).isEqualTo("INR");
        assertThat(lastQuoteJson.path("targetAmountMinor").bigIntegerValue()).isGreaterThan(BigInteger.ZERO);
    }

    @When("the operator submits a {bigdecimal} AED UAE-India bridge transfer from {string} to RBI participant bank {string} wallet {string} using that FX quote and key {string}")
    public void theOperatorSubmitsTransferUsingQuote(
            BigDecimal amountAed,
            String walletAlias,
            String bankCode,
            String counterpartyWallet,
            String keyAlias
    ) throws Exception {
        submitSettlement("cbdc:india.bridge.settle", amountAed, walletAlias, bankCode, counterpartyWallet, keyAlias, lastQuoteJson);
    }

    @Given("a {bigdecimal} AED UAE-India bridge transfer from {string} to RBI participant bank {string} wallet {string} settled with key {string}")
    public void aUaeIndiaBridgeTransferSettledWithKey(
            BigDecimal amountAed,
            String walletAlias,
            String bankCode,
            String counterpartyWallet,
            String keyAlias
    ) throws Exception {
        submitSettlement("cbdc:india.bridge.settle", amountAed, walletAlias, bankCode, counterpartyWallet, keyAlias, null);
        assertThat(lastResponse.statusCode()).isEqualTo(201);
        assertThat(lastJson.path("controlState").asText()).isEqualTo("SETTLED");
    }

    @When("an operator with scope {string} submits a {bigdecimal} AED UAE-India bridge transfer from {string} to RBI participant bank {string} wallet {string} with key {string}")
    public void anOperatorSubmitsUaeIndiaTransfer(
            String scope,
            BigDecimal amountAed,
            String walletAlias,
            String bankCode,
            String counterpartyWallet,
            String keyAlias
    ) throws Exception {
        submitSettlement(scope, amountAed, walletAlias, bankCode, counterpartyWallet, keyAlias, null);
    }

    @When("an operator with scope {string} submits a {bigdecimal} AED UAE-India bridge transfer from {string} to unapproved bank {string} wallet {string} with key {string}")
    public void anOperatorSubmitsTransferToUnapprovedBank(
            String scope,
            BigDecimal amountAed,
            String walletAlias,
            String bankCode,
            String counterpartyWallet,
            String keyAlias
    ) throws Exception {
        submitSettlement(scope, amountAed, walletAlias, bankCode, counterpartyWallet, keyAlias, null);
    }

    @When("the identical UAE-India bridge transfer is re-submitted with Idempotency-Key {string}")
    public void theIdenticalUaeIndiaBridgeTransferIsResubmitted(String keyAlias) throws Exception {
        String actualKey = settlementIds.get(keyAlias);
        Map<String, Object> payload = settlementPayloads.get(keyAlias);
        String token = issueJwt(operatorSubject, "cbdc:india.bridge.settle", List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/india-bridge/settlements",
                token,
                actualKey,
                objectMapper.writeValueAsString(payload)
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @When("a conflicting {bigdecimal} AED UAE-India payload is submitted with the same Idempotency-Key {string}")
    public void aConflictingUaeIndiaPayloadIsSubmitted(BigDecimal newAmountAed, String keyAlias) throws Exception {
        String actualKey = settlementIds.get(keyAlias);
        Map<String, Object> mutated = new LinkedHashMap<>(settlementPayloads.get(keyAlias));
        mutated.put("sourceAmountMinor", toMinor(newAmountAed));
        String token = issueJwt(operatorSubject, "cbdc:india.bridge.settle", List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/india-bridge/settlements",
                token,
                actualKey,
                objectMapper.writeValueAsString(mutated)
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @When("the same initiating operator attempts to approve India bridge compliance review for {string}")
    public void theSameInitiatingOperatorAttemptsToApproveReview(String keyAlias) throws Exception {
        String actualId = settlementIds.get(keyAlias);
        String dualRoleToken = issueJwt(
                operatorSubject,
                "cbdc:india.bridge.settle",
                List.of("cbdc-operator", "cbdc-compliance-officer")
        );
        String body = objectMapper.writeValueAsString(Map.of("decision", "APPROVE", "reason", "SELF_APPROVE"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/india-bridge/settlements/" + actualId + "/review",
                dualRoleToken,
                null,
                body
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @When("a distinct compliance officer with role {string} approves India bridge compliance review for {string}")
    public void aDistinctComplianceOfficerApprovesReview(String role, String keyAlias) throws Exception {
        String actualId = settlementIds.get(keyAlias);
        String officerToken = issueJwt("compliance-officer-in-" + runSuffix, "cbdc:india.bridge.read", List.of(role));
        String body = objectMapper.writeValueAsString(Map.of("decision", "APPROVE", "reason", "EDD_VERIFIED_RBI"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/india-bridge/settlements/" + actualId + "/review",
                officerToken,
                null,
                body
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @Then("the UAE-India bridge settlement {string} has status {string} with compliance status {string} and target currency {string}")
    public void theIndiaBridgeSettlementHasStatusComplianceAndCurrency(
            String keyAlias,
            String expectedState,
            String expectedCompliance,
            String expectedTargetCurrency
    ) {
        assertThat(lastResponse.statusCode()).isIn(200, 201);
        assertThat(lastJson.path("settlementId").asText()).isEqualTo(settlementIds.get(keyAlias));
        assertThat(lastJson.path("controlState").asText()).isEqualTo(expectedState);
        assertThat(lastJson.path("complianceScreeningStatus").asText()).isEqualTo(expectedCompliance);
        assertThat(lastJson.path("partnerCentralBankCode").asText()).isEqualTo("RBI");
        assertThat(lastJson.path("targetCurrency").asText()).isEqualTo(expectedTargetCurrency);
        assertThat(lastJson.path("targetAmountMinor").bigIntegerValue()).isGreaterThan(BigInteger.ZERO);
    }

    @Then("the UAE-India bridge settlement {string} has status {string} and wallet {string} still has a balance of {bigdecimal} AED")
    public void theIndiaBridgeSettlementHasStatusAndBalanceRemains(
            String keyAlias,
            String expectedState,
            String walletAlias,
            BigDecimal expectedAed
    ) {
        assertThat(lastResponse.statusCode()).isEqualTo(201);
        assertThat(lastJson.path("settlementId").asText()).isEqualTo(settlementIds.get(keyAlias));
        assertThat(lastJson.path("controlState").asText()).isEqualTo(expectedState);
        walletHasABalanceOfAed(walletAlias, expectedAed);
    }

    @Then("the UAE-India bridge settlement {string} transitions to {string} and wallet {string} has a balance of {bigdecimal} AED")
    public void theIndiaBridgeSettlementTransitionsAndWalletUpdates(
            String keyAlias,
            String expectedState,
            String walletAlias,
            BigDecimal expectedAed
    ) {
        assertThat(lastResponse.statusCode()).isEqualTo(200);
        assertThat(lastJson.path("settlementId").asText()).isEqualTo(settlementIds.get(keyAlias));
        assertThat(lastJson.path("controlState").asText()).isEqualTo(expectedState);
        walletHasABalanceOfAed(walletAlias, expectedAed);
    }

    @Then("wallet {string} has a balance of {bigdecimal} AED")
    public void walletHasABalanceOfAed(String walletAlias, BigDecimal expectedAed) {
        String actualWalletId = walletIds.get(walletAlias);
        CbdcLedgerWallet wallet = walletRepository.findById(actualWalletId).orElseThrow();
        assertThat(wallet.getBalanceMinor()).isEqualByComparingTo(toMinor(expectedAed));
    }

    @Then("wallet {string} still has a balance of {bigdecimal} AED")
    public void walletStillHasABalanceOfAed(String walletAlias, BigDecimal expectedAed) {
        walletHasABalanceOfAed(walletAlias, expectedAed);
    }

    @Then("outbox topic {string} contains a CloudEvents settlement event for {string}")
    public void outboxTopicContainsEventFor(String expectedTopic, String keyAlias) {
        String actualSettlementId = settlementIds.get(keyAlias);
        List<CbdcOutboxEvent> matches = outboxRepository.findAll().stream()
                .filter(e -> expectedTopic.equals(e.topic()) && actualSettlementId.equals(e.mandateId()))
                .toList();
        assertThat(matches).hasSize(1);
        assertThat(matches.getFirst().ceType()).isEqualTo("CbdcIndiaBridgeSettlementSettledEvent");
    }

    @Then("the UAE-India request is rejected fail-closed with HTTP status {int} and problem code {string}")
    public void theUaeIndiaRequestIsRejectedFailClosed(int expectedStatus, String expectedCode) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
        assertThat(lastJson.path("code").asText()).isEqualTo(expectedCode);
    }

    @Then("the UAE-India review is rejected fail-closed with HTTP status {int}")
    public void theUaeIndiaReviewIsRejectedFailClosed(int expectedStatus) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
    }

    @Then("an independent REQUIRES_NEW India bridge audit decision {string} is persisted for wallet {string}")
    public void anIndependentAuditDecisionIsPersistedForWallet(String expectedDecision, String walletAlias) {
        String actualWalletId = walletIds.get(walletAlias);
        List<CbdcAuditDecision> matching = auditDecisionRepository.findAllOrdered().stream()
                .filter(a -> actualWalletId.equals(a.walletId()) && expectedDecision.equals(a.decision()))
                .toList();
        assertThat(matching).isNotEmpty();
    }

    @Then("the UAE-India retry returns HTTP status {int} with idempotentReplay true and wallet {string} balance remains {bigdecimal} AED")
    public void theUaeIndiaRetryReturnsIdempotentReplay(
            int expectedStatus,
            String walletAlias,
            BigDecimal expectedAed
    ) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
        assertThat(lastJson.path("idempotentReplay").asBoolean()).isTrue();
        walletHasABalanceOfAed(walletAlias, expectedAed);
    }

    private void submitSettlement(
            String scope,
            BigDecimal amountAed,
            String walletAlias,
            String bankCode,
            String counterpartyWallet,
            String keyAlias,
            JsonNode quoteNode
    ) throws Exception {
        String actualKey = keyAlias + "-" + runSuffix;
        settlementIds.put(keyAlias, actualKey);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("corridorId", "UAE-IN");
        body.put("partnerCentralBankCode", "RBI");
        body.put("participantBankCode", bankCode);
        body.put("sourceWalletId", walletIds.get(walletAlias));
        body.put("counterpartyDigitalRupeeRef", counterpartyWallet);
        body.put("sourceAmountMinor", toMinor(amountAed));
        body.put("sourceCurrency", "AED");
        body.put("targetCurrency", "INR");
        if (quoteNode != null) {
            body.put("quoteId", quoteNode.path("quoteId").asText());
            body.put("quotedFxRateBps", quoteNode.path("fxRateBps").asLong());
            body.put("quoteExpiresAt", quoteNode.path("expiresAt").asText());
        }
        settlementPayloads.put(keyAlias, body);

        String token = issueJwt(operatorSubject, scope, List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/india-bridge/settlements",
                token,
                actualKey,
                objectMapper.writeValueAsString(body)
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    private String baseUrl() {
        return "http://localhost:" + localServerPort;
    }

    private static BigInteger toMinor(BigDecimal amount) {
        return amount.movePointRight(2).toBigIntegerExact();
    }

    private HttpResponse<String> sendAuthenticated(
            String method,
            String path,
            String jwt,
            String idempotencyKey,
            String jsonBody
    ) throws Exception {
        String url = baseUrl() + path;
        String dpop = createDpopProof(method, url, jwt);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "DPoP " + jwt)
                .header("DPoP", dpop)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .header("Accept", "application/json");
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        if ("POST".equals(method)) {
            builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody == null ? "{}" : jsonBody, StandardCharsets.UTF_8));
        } else {
            builder.GET();
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String issueJwt(String subject, String scope, List<String> roles) throws Exception {
        Map<String, Object> jwk = ecPublicJwk();
        String jkt = CbdcFapi2JwtDpopVerifier.computeRfc7638Thumbprint(objectMapper.valueToTree(jwk));
        String headerJson = objectMapper.writeValueAsString(Map.of(
                "alg", "RS256",
                "typ", "JWT",
                "kid", Elms64IndiaBridgeCucumberSpringConfiguration.EPHEMERAL_KID
        ));
        Instant now = Instant.now();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", Elms64IndiaBridgeCucumberSpringConfiguration.EPHEMERAL_ISSUER);
        claims.put("aud", Elms64IndiaBridgeCucumberSpringConfiguration.EPHEMERAL_AUDIENCE);
        claims.put("sub", subject);
        claims.put("iat", now.getEpochSecond());
        claims.put("exp", now.plusSeconds(600).getEpochSecond());
        claims.put("scope", scope);
        claims.put("realm_access", Map.of("roles", roles));
        claims.put("cnf", Map.of("jkt", jkt));

        String encodedHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(objectMapper.writeValueAsBytes(claims));
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(Elms64IndiaBridgeCucumberSpringConfiguration.ephemeralPrivateKey());
        sig.update((encodedHeader + "." + encodedPayload).getBytes(StandardCharsets.US_ASCII));
        String encodedSig = Base64.getUrlEncoder().withoutPadding().encodeToString(sig.sign());
        return encodedHeader + "." + encodedPayload + "." + encodedSig;
    }

    private String createDpopProof(String method, String htu, String jwt) throws Exception {
        Map<String, Object> jwk = ecPublicJwk();
        String encodedHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(objectMapper.writeValueAsBytes(Map.of(
                        "alg", "ES256",
                        "typ", "dpop+jwt",
                        "jwk", jwk
                )));
        byte[] ath = MessageDigest.getInstance("SHA-256").digest(jwt.getBytes(StandardCharsets.US_ASCII));
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(objectMapper.writeValueAsBytes(Map.of(
                        "jti", UUID.randomUUID().toString(),
                        "htm", method,
                        "htu", htu,
                        "iat", Instant.now().getEpochSecond(),
                        "ath", Base64.getUrlEncoder().withoutPadding().encodeToString(ath)
                )));
        Signature sig = Signature.getInstance("SHA256withECDSAinP1363Format");
        sig.initSign(dpopEcKeyPair.getPrivate());
        sig.update((encodedHeader + "." + encodedPayload).getBytes(StandardCharsets.US_ASCII));
        String encodedSig = Base64.getUrlEncoder().withoutPadding().encodeToString(sig.sign());
        return encodedHeader + "." + encodedPayload + "." + encodedSig;
    }

    private Map<String, Object> ecPublicJwk() {
        ECPublicKey pub = (ECPublicKey) dpopEcKeyPair.getPublic();
        byte[] xBytes = pub.getW().getAffineX().toByteArray();
        byte[] yBytes = pub.getW().getAffineY().toByteArray();
        byte[] x32 = new byte[32];
        byte[] y32 = new byte[32];
        System.arraycopy(xBytes, Math.max(0, xBytes.length - 32), x32, Math.max(0, 32 - xBytes.length), Math.min(32, xBytes.length));
        System.arraycopy(yBytes, Math.max(0, yBytes.length - 32), y32, Math.max(0, 32 - yBytes.length), Math.min(32, yBytes.length));
        return Map.of(
                "kty", "EC",
                "crv", "P-256",
                "x", Base64.getUrlEncoder().withoutPadding().encodeToString(x32),
                "y", Base64.getUrlEncoder().withoutPadding().encodeToString(y32)
        );
    }

    private static KeyPair generateEcKeyPair() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
            gen.initialize(new ECGenParameterSpec("secp256r1"));
            return gen.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("EC keypair generation failed", ex);
        }
    }
}
