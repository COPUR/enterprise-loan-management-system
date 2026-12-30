package com.amanahfi.cbdc.journeys.jisrkz.acceptance;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrLeadGovernanceStatus;
import com.amanahfi.cbdc.journeys.jisrkz.infrastructure.config.CbdcJisrKazakhstanProperties;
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

public class Elms101JisrKazakhstanSteps {

    @LocalServerPort
    private int localServerPort;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @Autowired
    private CbdcOutboxRepository outboxRepository;

    @Autowired
    private CbdcAuditDecisionRepository auditDecisionRepository;

    @Autowired
    private CbdcJisrKazakhstanProperties jisrKzProperties;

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
    private HttpResponse<String> lastResponse;
    private JsonNode lastJson;

    @Given("the {string} journeys service is running with Jisr Kazakhstan corridor enabled and dry-run adapter active")
    public void theJourneysServiceIsRunningWithJisrKazakhstanEnabled(String family) throws Exception {
        assertThat(family).isEqualTo("CBDC");
        jisrKzProperties.setEnabled(true);
        jisrKzProperties.setDryRun(true);
        jisrKzProperties.setGovernanceStatus(CbdcJisrLeadGovernanceStatus.SANDBOX_RATIFIED_ACTIVE);
        jisrKzProperties.setRolloutPercent(100);
        this.runSuffix = UUID.randomUUID().toString().substring(0, 8);
        this.operatorSubject = "lfi-operator-" + runSuffix;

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

    @Given("the NBK lead-participant corridor {string} is active in the Jisr corridor registry")
    public void theNbkLeadParticipantCorridorIsActive(String corridorId) throws Exception {
        assertThat(corridorId).isEqualTo("UAE-KZ");
        jisrKzProperties.setGovernanceStatus(CbdcJisrLeadGovernanceStatus.SANDBOX_RATIFIED_ACTIVE);
        String token = issueJwt(operatorSubject, "cbdc:jisr.kz.read", List.of("cbdc-operator"));
        HttpResponse<String> res = sendAuthenticated("GET", "/api/v1/cbdc/digital-dirham/jisr-kz/corridor", token, null, null);
        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode node = objectMapper.readTree(res.body());
        assertThat(node.path("corridorId").asText()).isEqualTo("UAE-KZ");
        assertThat(node.path("leadParticipantCbCode").asText()).isEqualTo("NBK");
        assertThat(node.path("settlementPermitted").asBoolean()).isTrue();
    }

    @Given("the NBK lead-participant corridor {string} governance state is {string}")
    public void theNbkLeadParticipantCorridorGovernanceStateIs(String corridorId, String govState) {
        assertThat(corridorId).isEqualTo("UAE-KZ");
        jisrKzProperties.setGovernanceStatus(CbdcJisrLeadGovernanceStatus.valueOf(govState));
    }

    @Given("a {bigdecimal} AED Jisr Kazakhstan settlement from {string} to NBK bank {string} wallet {string} settled with key {string}")
    public void aJisrKazakhstanSettlementSettledWithKey(
            BigDecimal amountAed,
            String walletAlias,
            String bankCode,
            String counterpartyWallet,
            String keyAlias
    ) throws Exception {
        anOperatorInitiatesAJisrKazakhstanSettlement(
                "cbdc:jisr.kz.settle", amountAed, walletAlias, bankCode, counterpartyWallet, keyAlias);
        assertThat(lastResponse.statusCode()).isEqualTo(201);
        assertThat(lastJson.path("controlState").asText()).isEqualTo("SETTLED");
    }

    @When("an operator with scope {string} initiates a {bigdecimal} AED Jisr Kazakhstan settlement from {string} to NBK bank {string} wallet {string} with key {string}")
    public void anOperatorInitiatesAJisrKazakhstanSettlement(
            String scope,
            BigDecimal amountAed,
            String walletAlias,
            String bankCode,
            String counterpartyWallet,
            String keyAlias
    ) throws Exception {
        submitSettlement(scope, amountAed, walletAlias, bankCode, counterpartyWallet, keyAlias);
    }

    @When("an operator with scope {string} initiates a {bigdecimal} AED Jisr Kazakhstan settlement from {string} to unapproved bank {string} wallet {string} with key {string}")
    public void anOperatorInitiatesSettlementToUnapprovedBank(
            String scope,
            BigDecimal amountAed,
            String walletAlias,
            String bankCode,
            String counterpartyWallet,
            String keyAlias
    ) throws Exception {
        submitSettlement(scope, amountAed, walletAlias, bankCode, counterpartyWallet, keyAlias);
    }

    @When("the identical Jisr Kazakhstan settlement is re-submitted with Idempotency-Key {string}")
    public void theIdenticalJisrKazakhstanSettlementIsResubmitted(String keyAlias) throws Exception {
        String actualKey = settlementIds.get(keyAlias);
        Map<String, Object> payload = settlementPayloads.get(keyAlias);
        String token = issueJwt(operatorSubject, "cbdc:jisr.kz.settle", List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/jisr-kz/settlements",
                token,
                actualKey,
                objectMapper.writeValueAsString(payload)
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @When("a conflicting {bigdecimal} AED payload is submitted with the same Idempotency-Key {string}")
    public void aConflictingPayloadIsSubmittedWithSameKey(BigDecimal newAmountAed, String keyAlias) throws Exception {
        String actualKey = settlementIds.get(keyAlias);
        Map<String, Object> mutated = new LinkedHashMap<>(settlementPayloads.get(keyAlias));
        mutated.put("sourceAmountMinor", toMinor(newAmountAed));
        String token = issueJwt(operatorSubject, "cbdc:jisr.kz.settle", List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/jisr-kz/settlements",
                token,
                actualKey,
                objectMapper.writeValueAsString(mutated)
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @When("the same initiating operator attempts to approve compliance review for {string}")
    public void theSameInitiatingOperatorAttemptsToApproveReview(String keyAlias) throws Exception {
        String actualId = settlementIds.get(keyAlias);
        // Even if given cbdc-compliance-officer role, same subject as initiatedBy must be rejected 403 (maker-checker SoD)
        String dualRoleToken = issueJwt(
                operatorSubject,
                "cbdc:jisr.kz.settle",
                List.of("cbdc-operator", "cbdc-compliance-officer")
        );
        String body = objectMapper.writeValueAsString(Map.of("decision", "APPROVE", "reason", "SELF_APPROVE"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/jisr-kz/settlements/" + actualId + "/review",
                dualRoleToken,
                null,
                body
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @When("a distinct compliance officer with role {string} approves compliance review for {string}")
    public void aDistinctComplianceOfficerApprovesReview(String role, String keyAlias) throws Exception {
        String actualId = settlementIds.get(keyAlias);
        String officerToken = issueJwt("compliance-officer-" + runSuffix, "cbdc:jisr.kz.read", List.of(role));
        String body = objectMapper.writeValueAsString(Map.of("decision", "APPROVE", "reason", "EDD_VERIFIED_NBK"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/jisr-kz/settlements/" + actualId + "/review",
                officerToken,
                null,
                body
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @Then("the Jisr Kazakhstan settlement {string} has status {string} with lead participant {string} and target currency {string}")
    public void theSettlementHasStatusWithLeadAndCurrency(
            String keyAlias,
            String expectedState,
            String expectedLead,
            String expectedTargetCurrency
    ) {
        assertThat(lastResponse.statusCode()).isIn(200, 201);
        assertThat(lastJson.path("settlementId").asText()).isEqualTo(settlementIds.get(keyAlias));
        assertThat(lastJson.path("controlState").asText()).isEqualTo(expectedState);
        assertThat(lastJson.path("leadParticipantCbCode").asText()).isEqualTo(expectedLead);
        assertThat(lastJson.path("targetCurrency").asText()).isEqualTo(expectedTargetCurrency);
        assertThat(lastJson.path("targetAmountMinor").bigIntegerValue()).isGreaterThan(BigInteger.ZERO);
    }

    @Then("the Jisr Kazakhstan settlement {string} has status {string} and wallet {string} still has a balance of {bigdecimal} AED")
    public void theSettlementHasStatusAndWalletBalanceRemains(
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

    @Then("the Jisr Kazakhstan settlement {string} transitions to {string} and wallet {string} has a balance of {bigdecimal} AED")
    public void theSettlementTransitionsAndWalletBalanceUpdates(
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
        assertThat(matches.getFirst().ceType()).isEqualTo("CbdcJisrKazakhstanSettlementSettledEvent");
    }

    @Then("the request is rejected fail-closed with HTTP status {int} and problem code {string}")
    public void theRequestIsRejectedFailClosedWithStatusAndCode(int expectedStatus, String expectedCode) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
        assertThat(lastJson.path("code").asText()).isEqualTo(expectedCode);
    }

    @Then("the review is rejected fail-closed with HTTP status {int}")
    public void theReviewIsRejectedFailClosedWithStatus(int expectedStatus) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
    }

    @Then("an independent REQUIRES_NEW audit decision {string} is persisted for wallet {string}")
    public void anIndependentAuditDecisionIsPersistedForWallet(String expectedDecision, String walletAlias) {
        String actualWalletId = walletIds.get(walletAlias);
        List<CbdcAuditDecision> matching = auditDecisionRepository.findAllOrdered().stream()
                .filter(a -> actualWalletId.equals(a.walletId()) && expectedDecision.equals(a.decision()))
                .toList();
        assertThat(matching).isNotEmpty();
    }

    @Then("the retry returns HTTP status {int} with idempotentReplay true and wallet {string} balance remains {bigdecimal} AED")
    public void theRetryReturnsWithIdempotentReplayAndBalanceRemains(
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
            String keyAlias
    ) throws Exception {
        String actualKey = keyAlias + "-" + runSuffix;
        settlementIds.put(keyAlias, actualKey);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("corridorId", "UAE-KZ");
        body.put("leadParticipantCbCode", "NBK");
        body.put("participantBankCode", bankCode);
        body.put("sourceWalletId", walletIds.get(walletAlias));
        body.put("counterpartyWalletRef", counterpartyWallet);
        body.put("sourceAmountMinor", toMinor(amountAed));
        body.put("sourceCurrency", "AED");
        body.put("targetCurrency", "KZT");
        settlementPayloads.put(keyAlias, body);

        String token = issueJwt(operatorSubject, scope, List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/jisr-kz/settlements",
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
                "kid", Elms101JisrKazakhstanCucumberSpringConfiguration.EPHEMERAL_KID
        ));
        Instant now = Instant.now();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", Elms101JisrKazakhstanCucumberSpringConfiguration.EPHEMERAL_ISSUER);
        claims.put("aud", Elms101JisrKazakhstanCucumberSpringConfiguration.EPHEMERAL_AUDIENCE);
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
        sig.initSign(Elms101JisrKazakhstanCucumberSpringConfiguration.ephemeralPrivateKey());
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
