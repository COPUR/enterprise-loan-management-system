package com.amanahfi.cbdc.journeys.timeout.acceptance;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcDepositAccountRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.amanahfi.cbdc.journeys.timeout.infrastructure.config.CbdcTimeoutSweepProperties;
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

public class Elms143SettlementTimeoutSteps {

    @LocalServerPort
    private int localServerPort;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @Autowired
    private CbdcDepositAccountRepository depositAccountRepository;

    @Autowired
    private CbdcOutboxRepository outboxRepository;

    @Autowired
    private CbdcAuditDecisionRepository auditDecisionRepository;

    @Autowired
    private CbdcTimeoutSweepProperties properties;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final KeyPair dpopEcKeyPair = generateEcKeyPair();

    private String runSuffix;
    private String operatorSubject;
    private final Map<String, String> walletIds = new HashMap<>();
    private final Map<String, String> settlementIds = new HashMap<>();
    private HttpResponse<String> lastResponse;
    private JsonNode lastJson;

    @Given("the {string} journeys service is running with settlement timeout sweep-back enabled")
    public void theJourneysServiceIsRunningWithTimeoutSweepEnabled(String family) throws Exception {
        assertThat(family).isEqualTo("CBDC");
        properties.setEnabled(true);
        properties.setRolloutPercent(100);
        this.runSuffix = UUID.randomUUID().toString().substring(0, 8);
        this.operatorSubject = "escrow-op-" + runSuffix;

        HttpRequest healthReq = HttpRequest.newBuilder(URI.create(baseUrl() + "/actuator/health"))
                .GET()
                .build();
        HttpResponse<String> healthRes = httpClient.send(healthReq, HttpResponse.BodyHandlers.ofString());
        assertThat(healthRes.statusCode()).isEqualTo(200);
    }

    @Given("active CBDC wallet {string} has a balance of {bigdecimal} AED with linked deposit account")
    public void activeCbdcWalletHasBalanceWithLinkedDeposit(String alias, BigDecimal amountAed) {
        String actualId = alias + "-" + runSuffix;
        String depositId = "DEP-" + actualId;
        walletIds.put(alias, actualId);

        depositAccountRepository.save(CbdcDepositAccount.open(depositId, "LFI-FAB", "AED", BigInteger.valueOf(100_000_00L)));
        BigInteger balanceMinor = toMinor(amountAed);
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of(operatorSubject),
                actualId,
                "LFI-FAB",
                depositId,
                CbdcWalletTier.TIER_4,
                "AED",
                CbdcWalletTier.TIER_4.offlineCapMinor()
        );
        wallet.fundWithReverseWaterfall(balanceMinor, balanceMinor.add(BigInteger.valueOf(100_000_00L)));
        walletRepository.save(wallet);
    }

    @Given("a timed-out {bigdecimal} AED escrow settlement {string} from {string} has already been swept back")
    public void aTimedOutEscrowHasAlreadyBeenSweptBack(BigDecimal amountAed, String keyAlias, String walletAlias) throws Exception {
        anOperatorBooksEscrowWithExpiredDeadline(amountAed, keyAlias, walletAlias);
        assertThat(lastResponse.statusCode()).isEqualTo(201);
        anOperatorExecutesTimeoutSweepBackFor(keyAlias);
        assertThat(lastResponse.statusCode()).isEqualTo(200);
        assertThat(lastJson.path("controlState").asText()).isEqualTo("REVERSED");
    }

    @When("an operator books a {bigdecimal} AED escrow settlement {string} from {string} with an already-expired deadline")
    public void anOperatorBooksEscrowWithExpiredDeadline(BigDecimal amountAed, String keyAlias, String walletAlias) throws Exception {
        bookEscrow(amountAed, keyAlias, walletAlias, null, Instant.now().minusSeconds(60));
    }

    @When("an operator books a {bigdecimal} AED escrow settlement {string} from {string} with a {long} second deadline")
    public void anOperatorBooksEscrowWithSecondsDeadline(BigDecimal amountAed, String keyAlias, String walletAlias, long seconds) throws Exception {
        bookEscrow(amountAed, keyAlias, walletAlias, seconds, null);
    }

    @When("an operator executes timeout sweep-back for {string}")
    public void anOperatorExecutesTimeoutSweepBackFor(String keyAlias) throws Exception {
        triggerSweepBack(keyAlias, "TIMEOUT_SLA_BREACHED");
    }

    @When("an operator attempts timeout sweep-back for unexpired escrow {string}")
    public void anOperatorAttemptsTimeoutSweepBackForUnexpiredEscrow(String keyAlias) throws Exception {
        triggerSweepBack(keyAlias, "EARLY_SWEEP_ATTEMPT");
    }

    @When("an operator executes timeout sweep-back again for {string}")
    public void anOperatorExecutesTimeoutSweepBackAgainFor(String keyAlias) throws Exception {
        triggerSweepBack(keyAlias, "DUPLICATE_SWEEP_ATTEMPT");
    }

    @Then("escrow settlement {string} has control state {string} and wallet {string} has a balance of {bigdecimal} AED")
    public void escrowSettlementHasStateAndWalletBalance(String keyAlias, String expectedState, String walletAlias, BigDecimal expectedAed) {
        assertThat(lastResponse.statusCode()).isIn(200, 201);
        assertThat(lastJson.path("settlementId").asText()).isEqualTo(settlementIds.get(keyAlias));
        assertThat(lastJson.path("controlState").asText()).isEqualTo(expectedState);
        walletHasBalance(walletAlias, expectedAed);
    }

    @Then("escrow settlement {string} transitions to {string} with reconciled true")
    public void escrowTransitionsToStateWithReconciledTrue(String keyAlias, String expectedState) {
        assertThat(lastResponse.statusCode()).isEqualTo(200);
        assertThat(lastJson.path("settlementId").asText()).isEqualTo(settlementIds.get(keyAlias));
        assertThat(lastJson.path("controlState").asText()).isEqualTo(expectedState);
        assertThat(lastJson.path("reconciled").asBoolean()).isTrue();
    }

    @Then("wallet {string} has a balance of {bigdecimal} AED")
    public void walletHasBalance(String walletAlias, BigDecimal expectedAed) {
        String actualWalletId = walletIds.get(walletAlias);
        CbdcLedgerWallet wallet = walletRepository.findById(actualWalletId).orElseThrow();
        assertThat(wallet.getBalanceMinor()).isEqualByComparingTo(toMinor(expectedAed));
    }

    @Then("wallet {string} still has a balance of {bigdecimal} AED")
    public void walletStillHasBalance(String walletAlias, BigDecimal expectedAed) {
        walletHasBalance(walletAlias, expectedAed);
    }

    @Then("outbox topic {string} contains a CloudEvents sweep-back event for {string}")
    public void outboxTopicContainsSweepBackEvent(String expectedTopic, String keyAlias) {
        String actualId = settlementIds.get(keyAlias);
        List<CbdcOutboxEvent> matches = outboxRepository.findAll().stream()
                .filter(e -> expectedTopic.equals(e.topic()) && actualId.equals(e.mandateId()))
                .toList();
        assertThat(matches).hasSize(1);
        assertThat(matches.getFirst().ceType()).isEqualTo("CbdcEscrowSettlementSweptBackEvent");
    }

    @Then("the escrow reconciliation report shows zero expired unswept settlements and balanced true")
    public void reconciliationReportShowsZeroExpiredUnsweptAndBalanced() throws Exception {
        String token = issueJwt(operatorSubject, "cbdc:escrow.read", List.of("cbdc-operator"));
        HttpResponse<String> res = sendAuthenticated(
                "GET", "/api/v1/cbdc/digital-dirham/escrow-settlements/reconciliation", token, null, null);
        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode report = objectMapper.readTree(res.body());
        assertThat(report.path("expiredUnsweptCount").asLong()).isEqualTo(0L);
        assertThat(report.path("balanced").asBoolean()).isTrue();
    }

    @Then("the timeout sweep-back request is rejected fail-closed with HTTP status {int} and problem code {string}")
    public void timeoutSweepBackRejectedWithStatusAndCode(int expectedStatus, String expectedCode) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
        assertThat(lastJson.path("code").asText()).isEqualTo(expectedCode);
    }

    @Then("an independent REQUIRES_NEW audit decision {string} is persisted for escrow wallet {string}")
    public void independentAuditDecisionPersistedForWallet(String expectedDecision, String walletAlias) {
        String actualWalletId = walletIds.get(walletAlias);
        List<CbdcAuditDecision> matches = auditDecisionRepository.findAllOrdered().stream()
                .filter(a -> actualWalletId.equals(a.walletId()) && expectedDecision.equals(a.decision()))
                .toList();
        assertThat(matches).isNotEmpty();
    }

    @Then("the sweep-back retry returns HTTP status {int} with idempotentReplay true and control state {string}")
    public void sweepBackRetryReturnsIdempotentReplay(int expectedStatus, String expectedState) {
        assertThat(lastResponse.statusCode()).isEqualTo(expectedStatus);
        assertThat(lastJson.path("idempotentReplay").asBoolean()).isTrue();
        assertThat(lastJson.path("controlState").asText()).isEqualTo(expectedState);
    }

    private void bookEscrow(
            BigDecimal amountAed,
            String keyAlias,
            String walletAlias,
            Long timeoutSeconds,
            Instant explicitTimeoutAt
    ) throws Exception {
        String actualId = keyAlias + "-" + runSuffix;
        settlementIds.put(keyAlias, actualId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sourceWalletId", walletIds.get(walletAlias));
        body.put("counterpartyRef", "LFI-CP-01");
        body.put("amountMinor", toMinor(amountAed));
        body.put("currency", "AED");
        if (timeoutSeconds != null) {
            body.put("timeoutSeconds", timeoutSeconds);
        }
        if (explicitTimeoutAt != null) {
            body.put("explicitTimeoutAt", explicitTimeoutAt.toString());
        }

        String token = issueJwt(operatorSubject, "cbdc:escrow.manage cbdc:escrow.sweep cbdc:escrow.read", List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/escrow-settlements",
                token,
                actualId,
                objectMapper.writeValueAsString(body)
        );
        lastJson = objectMapper.readTree(lastResponse.body());
    }

    private void triggerSweepBack(String keyAlias, String reason) throws Exception {
        String actualId = settlementIds.get(keyAlias);
        String token = issueJwt(operatorSubject, "cbdc:escrow.sweep cbdc:escrow.read", List.of("cbdc-operator"));
        lastResponse = sendAuthenticated(
                "POST",
                "/api/v1/cbdc/digital-dirham/escrow-settlements/" + actualId + "/sweep-back",
                token,
                null,
                objectMapper.writeValueAsString(Map.of("reason", reason))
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
                "kid", Elms143SettlementTimeoutCucumberSpringConfiguration.EPHEMERAL_KID
        ));
        Instant now = Instant.now();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", Elms143SettlementTimeoutCucumberSpringConfiguration.EPHEMERAL_ISSUER);
        claims.put("aud", Elms143SettlementTimeoutCucumberSpringConfiguration.EPHEMERAL_AUDIENCE);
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
        sig.initSign(Elms143SettlementTimeoutCucumberSpringConfiguration.ephemeralPrivateKey());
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
