package com.amanahfi.cbdc.journeys.rtgs.acceptance;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsReadinessStatus;
import com.amanahfi.cbdc.journeys.rtgs.infrastructure.config.CbdcMontranRtgsProperties;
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

public class Elms103MontranRtgsSteps {

    @LocalServerPort
    private int localServerPort;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @Autowired
    private CbdcOutboxRepository outboxRepository;

    @Autowired
    private CbdcAuditDecisionRepository auditDecisionRepository;

    @Autowired
    private CbdcMontranRtgsProperties rtgsProperties;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final KeyPair dpopEcKeyPair = generateEcKeyPair();

    private String runSuffix;
    private String operatorSubject;
    private final Map<String, String> walletIds = new HashMap<>();
    private final Map<String, String> instructionIds = new HashMap<>();
    private final Map<String, Map<String, Object>> instructionPayloads = new HashMap<>();
    private HttpResponse<String> lastResponse;
    private JsonNode lastJson;

    @Given("the {string} journeys service is running with Montran RTGS readiness enabled in sandbox dry-run mode")
    public void theJourneysServiceIsRunningWithMontranRtgsEnabled(String family) throws Exception {
        assertThat(family).isEqualTo("CBDC");
        rtgsProperties.setEnabled(true);
        rtgsProperties.setDryRun(true);
        rtgsProperties.setReadinessStatus(CbdcRtgsReadinessStatus.SANDBOX_READINESS_ACTIVE);
        rtgsProperties.setRolloutPercent(100);
        this.runSuffix = UUID.randomUUID().toString().substring(0, 8);
        this.operatorSubject = "lfi-rtgs-operator-" + runSuffix;

        HttpRequest healthReq = HttpRequest.newBuilder(URI.create(baseUrl() + "/actuator/health"))
                .GET()
                .build();
        HttpResponse<String> healthRes = httpClient.send(healthReq, HttpResponse.BodyHandlers.ofString());
        assertThat(healthRes.statusCode()).isEqualTo(200);
    }

    @Given("active LFI wholesale CBDC wallet {string} has a balance of {bigdecimal} AED")
    public void activeLfiWholesaleWalletHasBalance(String alias, BigDecimal amountAed) {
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

    @Given("the Montran RTGS platform {string} readiness status is {string}")
    public void theMontranRtgsPlatformReadinessStatusIs(String platformCode, String readinessStatus) throws Exception {
        assertThat(platformCode).isEqualTo("CBUAE-MONTRAN-RTGS");
        rtgsProperties.setReadinessStatus(CbdcRtgsReadinessStatus.valueOf(readinessStatus));
        String token = issueJwt(operatorSubject, "cbdc:rtgs.montran.read", List.of("cbdc-operator"));
        HttpResponse<String> res = sendAuthenticated(
                "GET",
                "/api/v1/cbdc/digital-dirham/montran-rtgs/readiness",
                token,
                null,
                null
        );
        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode node = objectMapper.readTree(res.body());
        assertThat(node.path("platformCode").asText()).isEqualTo("CBUAE-MONTRAN-RTGS");
        assertThat(node.path("readinessStatus").asText()).isEqualTo(readinessStatus);
    }

    @Given("a {string} Montran RTGS instruction of {bigdecimal} AED for LFI BIC {string} wallet {string} reserve account {string} settled with key {string}")
    public void aMontranRtgsInstructionSettledWithKey(
            String operationType,
            BigDecimal amountAed,
            String lfiBic,
            String walletAlias,
            String reserveAccount,
            String keyAlias
    ) throws Exception {
        anOperatorSubmitsMontranRtgsInstruction(
                "cbdc:rtgs.montran.execute", operationType, amountAed, lfiBic, walletAlias, reserveAccount, keyAlias);
        assertThat(lastResponse.statusCode()).isEqualTo(201);
        assertThat(lastJson.path("controlState").asText()).isEqualTo("SETTLED");
    }

    @When("an operator with scope {string} submits a {string} instruction of {bigdecimal} AED for LFI BIC {string} wallet {string} reserve account {string} with key {string}")
    public void anOperatorSubmitsMontranRtgsInstruction(
            String scope,
            String operationType,
            BigDecimal amountAed,
            String lfiBic,
            String walletAlias,
            String reserveAccount,
            String keyAlias
    ) throws Exception {
        String actualKey = keyAlias + "-" + runSuffix;
        instructionIds.put(keyAlias, actualKey);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("platformCode", "CBUAE-MONTRAN-RTGS");
        body.put("operationType", operationType);
        body.put("lfiBicCode", lfiBic);
        body.put("cbdcWalletId", walletIds.get(walletAlias));
        body.put("rtgsReserveAccountRef", reserveAccount);
        body.put("amountMinor", toMinor(amountAed));
        body.put("currency", "AED");
        instructionPayloads.put(keyAlias, body);

        String token = issueJwt(operatorSubject, scope, List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/montran-rtgs/instructions",
                token,
                actualKey,
                objectMapper.writeValueAsString(body)
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @When("the identical Montran RTGS instruction is re-submitted with Idempotency-Key {string}")
    public void theIdenticalMontranRtgsInstructionIsResubmitted(String keyAlias) throws Exception {
        String actualKey = instructionIds.get(keyAlias);
        Map<String, Object> payload = instructionPayloads.get(keyAlias);
        String token = issueJwt(operatorSubject, "cbdc:rtgs.montran.execute", List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/montran-rtgs/instructions",
                token,
                actualKey,
                objectMapper.writeValueAsString(payload)
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @When("a conflicting {bigdecimal} AED Montran RTGS payload is submitted with the same Idempotency-Key {string}")
    public void aConflictingMontranRtgsPayloadIsSubmitted(BigDecimal newAmountAed, String keyAlias) throws Exception {
        String actualKey = instructionIds.get(keyAlias);
        Map<String, Object> mutated = new LinkedHashMap<>(instructionPayloads.get(keyAlias));
        mutated.put("amountMinor", toMinor(newAmountAed));
        String token = issueJwt(operatorSubject, "cbdc:rtgs.montran.execute", List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/montran-rtgs/instructions",
                token,
                actualKey,
                objectMapper.writeValueAsString(mutated)
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @When("the same initiating operator attempts to approve Montran RTGS dual-control review for {string}")
    public void theSameInitiatingOperatorAttemptsToApproveDualControl(String keyAlias) throws Exception {
        String actualId = instructionIds.get(keyAlias);
        String dualRoleToken = issueJwt(
                operatorSubject,
                "cbdc:rtgs.montran.execute",
                List.of("cbdc-operator", "cbdc-compliance-officer")
        );
        String body = objectMapper.writeValueAsString(Map.of("decision", "APPROVE", "reason", "SELF_APPROVE"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/montran-rtgs/instructions/" + actualId + "/review",
                dualRoleToken,
                null,
                body
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @When("a distinct compliance officer with role {string} approves Montran RTGS dual-control review for {string}")
    public void aDistinctComplianceOfficerApprovesDualControl(String role, String keyAlias) throws Exception {
        String actualId = instructionIds.get(keyAlias);
        String officerToken = issueJwt("compliance-officer-rtgs-" + runSuffix, "cbdc:rtgs.montran.read", List.of(role));
        String body = objectMapper.writeValueAsString(Map.of("decision", "APPROVE", "reason", "DUAL_CONTROL_VERIFIED"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/montran-rtgs/instructions/" + actualId + "/review",
                officerToken,
                null,
                body
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    @Then("the Montran RTGS instruction {string} has status {string} with ISO 20022 message {string}")
    public void theMontranRtgsInstructionHasStatusAndIso(String keyAlias, String expectedState, String expectedIso) {
        assertThat(lastResponse.statusCode()).isIn(200, 201);
        assertThat(lastJson.path("instructionId").asText()).isEqualTo(instructionIds.get(keyAlias));
        assertThat(lastJson.path("controlState").asText()).isEqualTo(expectedState);
        assertThat(lastJson.path("iso20022MessageType").asText()).isEqualTo(expectedIso);
        assertThat(lastJson.path("montranUetr").asText()).isNotBlank();
    }

    @Then("the Montran RTGS instruction {string} has status {string} and wallet {string} still has a balance of {bigdecimal} AED")
    public void theMontranRtgsInstructionHasStatusAndBalanceRemains(
            String keyAlias,
            String expectedState,
            String walletAlias,
            BigDecimal expectedAed
    ) {
        assertThat(lastResponse.statusCode()).isEqualTo(201);
        assertThat(lastJson.path("instructionId").asText()).isEqualTo(instructionIds.get(keyAlias));
        assertThat(lastJson.path("controlState").asText()).isEqualTo(expectedState);
        rtgsWalletHasBalance(walletAlias, expectedAed);
    }

    @Then("the Montran RTGS instruction {string} transitions to {string} and wallet {string} has a balance of {bigdecimal} AED")
    public void theMontranRtgsInstructionTransitionsAndWalletUpdates(
            String keyAlias,
            String expectedState,
            String walletAlias,
            BigDecimal expectedAed
    ) {
        assertThat(lastResponse.statusCode()).isEqualTo(200);
        assertThat(lastJson.path("instructionId").asText()).isEqualTo(instructionIds.get(keyAlias));
        assertThat(lastJson.path("controlState").asText()).isEqualTo(expectedState);
        rtgsWalletHasBalance(walletAlias, expectedAed);
    }

    @Then("RTGS wallet {string} has a balance of {bigdecimal} AED")
    public void rtgsWalletHasBalance(String walletAlias, BigDecimal expectedAed) {
        String actualWalletId = walletIds.get(walletAlias);
        CbdcLedgerWallet wallet = walletRepository.findById(actualWalletId).orElseThrow();
        assertThat(wallet.getBalanceMinor()).isEqualByComparingTo(toMinor(expectedAed));
    }

    @Then("RTGS wallet {string} still has a balance of {bigdecimal} AED")
    public void rtgsWalletStillHasBalance(String walletAlias, BigDecimal expectedAed) {
        rtgsWalletHasBalance(walletAlias, expectedAed);
    }

    @Then("RTGS outbox topic {string} contains a CloudEvents settlement event for {string}")
    public void rtgsOutboxTopicContainsEventFor(String expectedTopic, String keyAlias) {
        String actualId = instructionIds.get(keyAlias);
        List<CbdcOutboxEvent> matches = outboxRepository.findAll().stream()
                .filter(e -> expectedTopic.equals(e.topic()) && actualId.equals(e.mandateId()))
                .toList();
        assertThat(matches).hasSize(1);
        assertThat(matches.getFirst().ceType()).isEqualTo("CbdcMontranRtgsInstructionSettledEvent");
    }

    @Then("the Montran RTGS request is rejected fail-closed with HTTP status {int} and problem code {string}")
    public void theMontranRtgsRequestIsRejectedFailClosed(int expectedStatus, String expectedCode) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
        assertThat(lastJson.path("code").asText()).isEqualTo(expectedCode);
    }

    @Then("the Montran RTGS review is rejected fail-closed with HTTP status {int}")
    public void theMontranRtgsReviewIsRejectedFailClosed(int expectedStatus) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
    }

    @Then("an independent REQUIRES_NEW Montran RTGS audit decision {string} is persisted for wallet {string}")
    public void anIndependentAuditDecisionIsPersistedForWallet(String expectedDecision, String walletAlias) {
        String actualWalletId = walletIds.get(walletAlias);
        List<CbdcAuditDecision> matching = auditDecisionRepository.findAllOrdered().stream()
                .filter(a -> actualWalletId.equals(a.walletId()) && expectedDecision.equals(a.decision()))
                .toList();
        assertThat(matching).isNotEmpty();
    }

    @Then("the Montran RTGS retry returns HTTP status {int} with idempotentReplay true and wallet {string} balance remains {bigdecimal} AED")
    public void theMontranRtgsRetryReturnsIdempotentReplay(
            int expectedStatus,
            String walletAlias,
            BigDecimal expectedAed
    ) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
        assertThat(lastJson.path("idempotentReplay").asBoolean()).isTrue();
        rtgsWalletHasBalance(walletAlias, expectedAed);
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
                "kid", Elms103MontranRtgsCucumberSpringConfiguration.EPHEMERAL_KID
        ));
        Instant now = Instant.now();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", Elms103MontranRtgsCucumberSpringConfiguration.EPHEMERAL_ISSUER);
        claims.put("aud", Elms103MontranRtgsCucumberSpringConfiguration.EPHEMERAL_AUDIENCE);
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
        sig.initSign(Elms103MontranRtgsCucumberSpringConfiguration.ephemeralPrivateKey());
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
