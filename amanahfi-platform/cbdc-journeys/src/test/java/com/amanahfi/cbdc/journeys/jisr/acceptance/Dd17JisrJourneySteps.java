package com.amanahfi.cbdc.journeys.jisr.acceptance;

import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJisrSettlementRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcJisrProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.And;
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

public class Dd17JisrJourneySteps {

    private static final String SETTLE_PATH = "/api/v1/cbdc/digital-dirham/jisr/settlements";
    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    @LocalServerPort
    private int localServerPort;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @Autowired
    private CbdcOutboxRepository outboxRepository;

    @Autowired
    private CbdcJisrSettlementRepository settlementRepository;

    @Autowired
    private CbdcJisrProperties jisrProperties;

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final KeyPair dpopKeyPair = generateEcKeyPair();

    private String runSuffix;
    private final Map<String, String> walletIds = new HashMap<>();
    private final Map<String, String> settlementIds = new HashMap<>();
    private final Map<String, String> lastPayloads = new HashMap<>();
    private final Map<String, String> lastIdempotencyKeys = new HashMap<>();
    private final Map<String, String> lastCorridors = new HashMap<>();
    private final Map<String, String> lastCounterparties = new HashMap<>();
    private HttpResponse<String> lastResponse;
    private JsonNode lastJson;

    @Before
    public void resetScenarioState() {
        runSuffix = UUID.randomUUID().toString().substring(0, 8);
        walletIds.clear();
        settlementIds.clear();
        lastPayloads.clear();
        lastIdempotencyKeys.clear();
        lastCorridors.clear();
        lastCounterparties.clear();
        lastResponse = null;
        lastJson = null;
        restoreJisrDefaults();
    }

    @After
    public void restoreJisrDefaults() {
        jisrProperties.setEnabled(true);
        jisrProperties.setDryRun(true);
        jisrProperties.setHitlAmountThresholdMinor(1_000_000L);
        jisrProperties.setCorridorBaseUrl("");
        jisrProperties.setMtlsEnabled(false);
        jisrProperties.setSanctionedParticipants(List.of("CBAR-SANCTIONED-01"));
        jisrProperties.setRolloutPercent(100);
    }

    @Given("the {string} journeys service is running with Jisr feature enabled and dry-run adapter enabled")
    public void theJourneysServiceIsRunningWithJisrEnabled(String family) throws Exception {
        assertThat(family).isEqualTo("CBDC");
        jisrProperties.setEnabled(true);
        jisrProperties.setDryRun(true);
        HttpRequest healthReq = HttpRequest.newBuilder(URI.create(baseUrl() + "/actuator/health"))
                .timeout(TIMEOUT)
                .GET()
                .build();
        HttpResponse<String> res = httpClient.send(healthReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(res.statusCode()).isEqualTo(200);
    }

    @Given("active wallet {string} has a balance of {bigdecimal} AED")
    public void activeWalletHasBalance(String alias, BigDecimal amountAed) {
        String actualWalletId = "w-bdd-" + alias.toLowerCase() + "-" + runSuffix;
        BigInteger minor = toMinor(amountAed);
        walletRepository.save(new CbdcLedgerWallet(
                actualWalletId,
                "LFI-FAB",
                "dep-bdd-" + runSuffix,
                CbdcWalletTier.TIER_4,
                "AED",
                minor,
                BigInteger.ZERO,
                BigInteger.ZERO,
                BigInteger.valueOf(500_000L),
                false,
                null,
                null
        ));
        walletIds.put(alias, actualWalletId);
    }

    @When("an operator with scope {string} settles {bigdecimal} AED via Jisr corridor {string} to {string} as transfer {string}")
    public void operatorWithScopeSettles(
            String scope,
            BigDecimal amountAed,
            String corridorId,
            String counterparty,
            String alias
    ) throws Exception {
        submitSettlement("bdd-op-" + runSuffix, scope, List.of("cbdc-operator"),
                corridorId, "W-JISR-1", counterparty, amountAed, alias);
    }

    @When("an operator with scope {string} settles {bigdecimal} AED via Jisr corridor {string} to sanctioned counterparty {string} as transfer {string}")
    public void operatorWithScopeSettlesToSanctioned(
            String scope,
            BigDecimal amountAed,
            String corridorId,
            String counterparty,
            String alias
    ) throws Exception {
        submitSettlement("bdd-op-" + runSuffix, scope, List.of("cbdc-operator"),
                corridorId, "W-JISR-1", counterparty, amountAed, alias);
    }

    @When("an operator with scope {string} settles {bigdecimal} AED via Jisr corridor {string} to {string} above threshold as transfer {string}")
    public void operatorWithScopeSettlesAboveThreshold(
            String scope,
            BigDecimal amountAed,
            String corridorId,
            String counterparty,
            String alias
    ) throws Exception {
        submitSettlement("bdd-op-" + runSuffix, scope, List.of("cbdc-operator"),
                corridorId, "W-JISR-1", counterparty, amountAed, alias);
    }

    @When("an operator with scope {string} submits a Jisr settlement as transfer {string}")
    public void operatorSubmitsGenericSettlement(String scope, String alias) throws Exception {
        submitSettlement("bdd-op-" + runSuffix, scope, List.of("cbdc-operator"),
                "UAE-CN", "W-JISR-1", "PBOC-01", BigDecimal.valueOf(500.00), alias);
    }

    @When("{string} submits a Jisr settlement for corridor {string} as transfer {string}")
    public void actorSubmitsSettlementForCorridor(String actor, String corridorId, String alias) throws Exception {
        String scopes = "wallet-owner".equals(actor)
                ? "cbdc:wallet.transfer cbdc:journey.execute"
                : "cbdc:jisr.settle";
        submitSettlement("bdd-" + actor + "-" + runSuffix, scopes, List.of(actor),
                corridorId, "W-JISR-1", "PBOC-01", BigDecimal.valueOf(500.00), alias);
    }

    @Given("settlement {string} is in status {string}")
    public void settlementIsInStatus(String alias, String expectedStatus) throws Exception {
        submitSettlement("bdd-op-" + runSuffix, "cbdc:jisr.settle", List.of("cbdc-operator"),
                "UAE-AZ", "W-JISR-1", "CBAR-SANCTIONED-01", BigDecimal.valueOf(500.00), alias);
        assertThat(lastResponse.statusCode()).isEqualTo(201);
        assertThat(lastJson.path("status").asText()).isEqualTo(expectedStatus);
    }

    @Given("settlement {string} for {bigdecimal} AED via corridor {string} to {string} has settled")
    public void settlementHasSettled(String alias, BigDecimal amountAed, String corridorId, String counterparty) throws Exception {
        submitSettlement("bdd-op-" + runSuffix, "cbdc:jisr.settle", List.of("cbdc-operator"),
                corridorId, "W-JISR-1", counterparty, amountAed, alias);
        assertThat(lastResponse.statusCode()).isEqualTo(201);
        assertThat(lastJson.path("status").asText()).isEqualTo("SETTLED");
    }

    @When("a user with role {string} approves HITL review for {string}")
    public void userWithRoleApprovesHitl(String role, String alias) throws Exception {
        submitReview("bdd-comp-" + runSuffix, List.of(stripRolePrefix(role)), alias, "APPROVE", "EDD verified");
    }

    @When("a user with role {string} rejects HITL review for {string} with reason {string}")
    public void userWithRoleRejectsHitl(String role, String alias, String reason) throws Exception {
        submitReview("bdd-comp-" + runSuffix, List.of(stripRolePrefix(role)), alias, "REJECT", reason);
    }

    @When("an operator with role {string} attempts to approve HITL review for {string}")
    public void operatorAttemptsToApproveHitl(String role, String alias) throws Exception {
        submitReview("bdd-op-" + runSuffix, List.of(stripRolePrefix(role)), alias, "APPROVE", "unauthorized self-approval");
    }

    @When("the same settlement request is retried with Idempotency-Key {string}")
    public void sameSettlementRequestIsRetried(String alias) throws Exception {
        String payload = lastPayloads.get(alias);
        String idemKey = lastIdempotencyKeys.get(alias);
        String token = issueJwt("bdd-op-" + runSuffix, "cbdc:jisr.settle cbdc:jisr.read", List.of("cbdc-operator"));
        sendPost(SETTLE_PATH, token, idemKey, payload);
    }

    @When("a different amount {bigdecimal} AED is submitted with the same Idempotency-Key {string}")
    public void differentAmountSubmittedWithSameIdempotencyKey(BigDecimal amountAed, String alias) throws Exception {
        String corridor = lastCorridors.get(alias);
        String counterparty = lastCounterparties.get(alias);
        String walletId = walletIds.get("W-JISR-1");
        String idemKey = lastIdempotencyKeys.get(alias);
        String targetCcy = "UAE-AZ".equals(corridor) ? "AZN" : "CNY";
        String body = objectMapper.writeValueAsString(Map.of(
                "corridorId", corridor,
                "sourceWalletId", walletId,
                "counterpartyCbCode", counterparty,
                "counterpartyWalletRef", "acct-" + counterparty.toLowerCase(),
                "sourceAmountMinor", toMinor(amountAed),
                "sourceCurrency", "AED",
                "targetCurrency", targetCcy
        ));
        String token = issueJwt("bdd-op-" + runSuffix, "cbdc:jisr.settle cbdc:jisr.read", List.of("cbdc-operator"));
        sendPost(SETTLE_PATH, token, idemKey, body);
    }

    @Given("Jisr dry-run mode is disabled and live corridor mTLS configuration is absent")
    public void jisrDryRunDisabledAndLiveConfigAbsent() {
        jisrProperties.setDryRun(false);
        jisrProperties.setCorridorBaseUrl("");
        jisrProperties.setMtlsEnabled(false);
    }

    @Given("the feature flag {string} is false")
    public void featureFlagIsFalse(String flagName) {
        assertThat(flagName).isEqualTo("amanahfi.cbdc.journeys.jisr.enabled");
        jisrProperties.setEnabled(false);
    }

    @Then("settlement {string} has status {string} with dryRun true")
    public void settlementHasStatusWithDryRunTrue(String alias, String status) {
        assertThat(lastResponse.statusCode()).isIn(200, 201);
        assertThat(lastJson.path("status").asText()).isEqualTo(status);
        assertThat(lastJson.path("dryRun").asBoolean()).isTrue();
        settlementIds.put(alias, lastJson.path("settlementId").asText());
    }

    @Then("settlement {string} has status {string} with zero corridor dispatch")
    public void settlementHasStatusWithZeroCorridorDispatch(String alias, String status) {
        assertThat(lastResponse.statusCode()).isEqualTo(201);
        assertThat(lastJson.path("status").asText()).isEqualTo(status);
        assertThat(lastJson.path("jisrTxRef").isNull() || lastJson.path("jisrTxRef").asText().isBlank()).isTrue();
        settlementIds.put(alias, lastJson.path("settlementId").asText());
    }

    @Then("settlement {string} is held with status {string}")
    public void settlementIsHeldWithStatus(String alias, String status) {
        assertThat(lastResponse.statusCode()).isEqualTo(201);
        assertThat(lastJson.path("status").asText()).isEqualTo(status);
        settlementIds.put(alias, lastJson.path("settlementId").asText());
    }

    @Then("settlement {string} transitions to {string} and both bilateral legs settle atomically")
    public void settlementTransitionsToAndBothLegsSettle(String alias, String status) {
        assertThat(lastResponse.statusCode()).isEqualTo(200);
        assertThat(lastJson.path("status").asText()).isEqualTo(status);
        assertThat(lastJson.path("legs")).hasSize(2);
        assertThat(lastJson.path("legs").get(0).path("legStatus").asText()).isEqualTo("POSTED");
        assertThat(lastJson.path("legs").get(1).path("legStatus").asText()).isEqualTo("POSTED");
    }

    @Then("settlement {string} transitions to {string} with zero ledger legs posted")
    public void settlementTransitionsToWithZeroLegsPosted(String alias, String status) {
        assertThat(lastResponse.statusCode()).isEqualTo(200);
        assertThat(lastJson.path("status").asText()).isEqualTo(status);
        for (JsonNode leg : lastJson.path("legs")) {
            assertThat(leg.path("legStatus").asText()).isNotEqualTo("POSTED");
        }
    }

    @Then("settlement {string} remains in status {string}")
    public void settlementRemainsInStatus(String alias, String status) {
        String id = settlementIds.get(alias);
        var found = settlementRepository.findByCorridorKeyset("UAE-AZ", null, null, 20).stream()
                .filter(s -> s.settlementId().equals(id))
                .findFirst()
                .orElseThrow();
        assertThat(found.status().name()).isEqualTo(status);
    }

    @And("both {string} AED leg and {string} {word} leg are recorded once on the bilateral ledger")
    public void bothLegsRecordedOnce(String side1, String side2, String targetCcy) {
        JsonNode legs = lastJson.path("legs");
        assertThat(legs).hasSize(2);
        List<String> sides = List.of(legs.get(0).path("legSide").asText(), legs.get(1).path("legSide").asText());
        assertThat(sides).containsExactlyInAnyOrder(side1, side2);
        assertThat(legs.get(0).path("legStatus").asText()).isEqualTo("POSTED");
        assertThat(legs.get(1).path("legStatus").asText()).isEqualTo("POSTED");
        assertThat(legs.get(1).path("currency").asText()).isEqualTo(targetCcy);
    }

    @And("wallet {string} has a balance of {bigdecimal} AED")
    public void walletHasBalance(String alias, BigDecimal expectedAed) {
        String walletId = walletIds.get(alias);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(toMinor(expectedAed));
    }

    @And("wallet {string} still has a balance of {bigdecimal} AED")
    public void walletStillHasBalance(String alias, BigDecimal expectedAed) {
        walletHasBalance(alias, expectedAed);
    }

    @And("domain event {string} is recorded in the outbox with CloudEvents and traceparent headers")
    public void domainEventRecordedWithHeaders(String ceType) {
        String settlementId = lastJson.path("settlementId").asText();
        List<CbdcOutboxEvent> matches = outboxRepository.findAll().stream()
                .filter(e -> e.ceType().equals(ceType) && e.payloadJson().contains(settlementId))
                .toList();
        assertThat(matches).hasSize(1);
        CbdcOutboxEvent evt = matches.getFirst();
        assertThat(evt.ceSpecversion()).isEqualTo("1.0");
        assertThat(evt.traceparent()).startsWith("00-");
    }

    @And("domain event {string} is recorded in the outbox")
    public void domainEventRecordedInOutbox(String ceType) {
        domainEventRecordedWithHeaders(ceType);
    }

    @Then("the retry returns status {int} with {string} and idempotentReplay true and no second leg is booked")
    public void retryReturnsStatusWithIdempotentReplay(int expectedStatus, String expectedState) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
        assertThat(lastJson.path("status").asText()).isEqualTo(expectedState);
        assertThat(lastJson.path("idempotentReplay").asBoolean()).isTrue();
        assertThat(lastJson.path("legs")).hasSize(2);
    }

    @Then("the request is rejected with status {int} and code {string}")
    public void requestRejectedWithStatusAndCode(int expectedStatus, String expectedCode) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
        assertThat(lastJson.path("code").asText()).isEqualTo(expectedCode);
    }

    private void submitSettlement(
            String subject,
            String scopes,
            List<String> roles,
            String corridorId,
            String walletAlias,
            String counterparty,
            BigDecimal amountAed,
            String alias
    ) throws Exception {
        String walletId = walletIds.get(walletAlias);
        String targetCcy = "UAE-AZ".equals(corridorId) ? "AZN" : "CNY";
        String idemKey = "bdd-" + alias + "-" + runSuffix;
        String payload = objectMapper.writeValueAsString(Map.of(
                "corridorId", corridorId,
                "sourceWalletId", walletId,
                "counterpartyCbCode", counterparty,
                "counterpartyWalletRef", "acct-" + counterparty.toLowerCase(),
                "sourceAmountMinor", toMinor(amountAed),
                "sourceCurrency", "AED",
                "targetCurrency", targetCcy
        ));
        lastPayloads.put(alias, payload);
        lastIdempotencyKeys.put(alias, idemKey);
        lastCorridors.put(alias, corridorId);
        lastCounterparties.put(alias, counterparty);

        String token = issueJwt(subject, scopes, roles);
        sendPost(SETTLE_PATH, token, idemKey, payload);
        if (lastJson != null && lastJson.hasNonNull("settlementId")) {
            settlementIds.put(alias, lastJson.path("settlementId").asText());
        }
    }

    private void submitReview(
            String subject,
            List<String> roles,
            String alias,
            String decision,
            String reason
    ) throws Exception {
        String settlementId = settlementIds.get(alias);
        String path = SETTLE_PATH + "/" + settlementId + "/review";
        String payload = objectMapper.writeValueAsString(Map.of("decision", decision, "reason", reason));
        String token = issueJwt(subject, "cbdc:jisr.read", roles);
        sendPost(path, token, null, payload);
    }

    private void sendPost(String path, String jwt, String idempotencyKey, String body) throws Exception {
        String uri = baseUrl() + path;
        String fapiId = UUID.randomUUID().toString();
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(uri))
                .timeout(TIMEOUT)
                .header("Authorization", "DPoP " + jwt)
                .header("DPoP", signDpop("POST", uri, jwt))
                .header("X-FAPI-Interaction-ID", fapiId)
                .header("Content-Type", "application/json");
        if (idempotencyKey != null) {
            req.header("Idempotency-Key", idempotencyKey);
        }
        lastResponse = httpClient.send(
                req.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        lastResponse.headers().firstValue("X-FAPI-Interaction-ID")
                .ifPresent(echoed -> assertThat(echoed).isEqualTo(fapiId));
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    private String issueJwt(String subject, String scopes, List<String> roles) throws Exception {
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", "RS256");
        header.put("typ", "JWT");
        header.put("kid", Dd17JisrCucumberSpringConfiguration.EPHEMERAL_KID);

        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", Dd17JisrCucumberSpringConfiguration.EPHEMERAL_ISSUER);
        claims.put("aud", Dd17JisrCucumberSpringConfiguration.EPHEMERAL_AUDIENCE);
        claims.put("sub", subject);
        claims.put("scope", scopes);
        claims.put("realm_access", Map.of("roles", roles));
        claims.put("jti", UUID.randomUUID().toString());
        claims.put("iat", Instant.now().getEpochSecond());
        claims.put("exp", Instant.now().plusSeconds(600).getEpochSecond());
        claims.put("cnf", Map.of("jkt", jwkThumbprint((ECPublicKey) dpopKeyPair.getPublic())));

        String signingInput = b64Url(objectMapper.writeValueAsBytes(header)) + "."
                + b64Url(objectMapper.writeValueAsBytes(claims));
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(Dd17JisrCucumberSpringConfiguration.ephemeralPrivateKey());
        sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
        return signingInput + "." + b64Url(sig.sign());
    }

    private String signDpop(String method, String uri, String jwt) throws Exception {
        ECPublicKey pub = (ECPublicKey) dpopKeyPair.getPublic();
        Map<String, Object> jwk = new LinkedHashMap<>();
        jwk.put("crv", "P-256");
        jwk.put("kty", "EC");
        jwk.put("x", b64Url(toUnsigned32Bytes(pub.getW().getAffineX())));
        jwk.put("y", b64Url(toUnsigned32Bytes(pub.getW().getAffineY())));

        Map<String, Object> header = new LinkedHashMap<>();
        header.put("typ", "dpop+jwt");
        header.put("alg", "ES256");
        header.put("jwk", jwk);

        String ath = b64Url(MessageDigest.getInstance("SHA-256").digest(jwt.getBytes(StandardCharsets.US_ASCII)));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("jti", UUID.randomUUID().toString());
        payload.put("htm", method);
        payload.put("htu", uri);
        payload.put("iat", Instant.now().getEpochSecond());
        payload.put("ath", ath);

        String signingInput = b64Url(objectMapper.writeValueAsBytes(header)) + "."
                + b64Url(objectMapper.writeValueAsBytes(payload));
        Signature sig = Signature.getInstance("SHA256withECDSAinP1363Format");
        sig.initSign(dpopKeyPair.getPrivate());
        sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
        return signingInput + "." + b64Url(sig.sign());
    }

    private String baseUrl() {
        return "http://localhost:" + localServerPort;
    }

    private static BigInteger toMinor(BigDecimal aed) {
        return aed.movePointRight(2).toBigIntegerExact();
    }

    private static String stripRolePrefix(String role) {
        return role.startsWith("ROLE_") ? role.substring("ROLE_".length()) : role;
    }

    private static String jwkThumbprint(ECPublicKey pub) throws Exception {
        String canonical = "{\"crv\":\"P-256\",\"kty\":\"EC\",\"x\":\""
                + b64Url(toUnsigned32Bytes(pub.getW().getAffineX()))
                + "\",\"y\":\"" + b64Url(toUnsigned32Bytes(pub.getW().getAffineY())) + "\"}";
        return b64Url(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] toUnsigned32Bytes(BigInteger value) {
        byte[] raw = value.toByteArray();
        if (raw.length == 32) {
            return raw;
        }
        byte[] out = new byte[32];
        if (raw.length > 32) {
            System.arraycopy(raw, raw.length - 32, out, 0, 32);
        } else {
            System.arraycopy(raw, 0, out, 32 - raw.length, raw.length);
        }
        return out;
    }

    private static String b64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static KeyPair generateEcKeyPair() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
            gen.initialize(new ECGenParameterSpec("secp256r1"));
            return gen.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate EC keypair", ex);
        }
    }
}
