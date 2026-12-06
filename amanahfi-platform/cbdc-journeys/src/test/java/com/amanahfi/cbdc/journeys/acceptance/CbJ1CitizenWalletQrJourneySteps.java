package com.amanahfi.cbdc.journeys.acceptance;

import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.boot.test.web.server.LocalServerPort;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

public class CbJ1CitizenWalletQrJourneySteps {

    private static final String ALL_JOURNEY_SCOPES =
            "cbdc:mandate.write cbdc:mandate.read cbdc:journey.execute cbdc:journey.read";
    private static final String KYC_VERIFIER_SCOPES = "cbdc:kyc.write cbdc:kyc.read";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    @LocalServerPort
    private int localServerPort;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final KeyPair dpopEcKeyPair = generateEcKeyPair();

    private String citizenSubject;
    private String walletId;
    private String mandateId;
    private String accessToken;
    private HttpResponse<String> lastResponse;
    private JsonNode lastJson;

    public CbJ1CitizenWalletQrJourneySteps() {
    }

    @Given("the CBDC journeys service is healthy")
    public void theCbdcJourneysServiceIsHealthy() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(resolveBaseUrl() + "/actuator/health"))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode())
                .as("GET /actuator/health status; body=%s", response.body())
                .isEqualTo(200);
        JsonNode health = objectMapper.readTree(response.body());
        assertThat(health.path("status").asText())
                .as("GET /actuator/health status field; body=%s", response.body())
                .isEqualTo("UP");
    }

    @Given("an authenticated citizen has an active {string} mandate with per-tx cap {long} and daily cap {long} allowing {string} and {string}")
    public void anAuthenticatedCitizenHasAnActiveMandate(
            String tierName,
            long perTxCapMinor,
            long dailyCapMinor,
            String allowedLfi,
            String allowedMerchant
    ) throws Exception {
        CbdcWalletTier.valueOf(tierName);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        this.citizenSubject = "citizen-" + suffix;
        this.walletId = "wallet-j1-" + suffix;
        this.accessToken = issueRs256Jwt(this.citizenSubject, ALL_JOURNEY_SCOPES);
        String kycVerifierToken = issueRs256Jwt("kyc-verifier-" + suffix, KYC_VERIFIER_SCOPES);

        Map<String, Object> kycBody = new LinkedHashMap<>();
        kycBody.put("status", "PASSED");
        kycBody.put("verificationRef", "eid-j1-" + suffix);
        HttpResponse<String> kycResponse = sendAuthenticatedPut(
                "/api/v1/cbdc/journeys/kyc-records/" + this.citizenSubject,
                objectMapper.writeValueAsString(kycBody),
                kycVerifierToken
        );
        assertThat(kycResponse.statusCode())
                .as("PUT /kyc-records/%s status; body=%s", this.citizenSubject, kycResponse.body())
                .isEqualTo(200);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("agentId", this.citizenSubject);
        body.put("holderWalletId", this.walletId);
        body.put("currency", "AED");
        body.put("perTxCapMinor", perTxCapMinor);
        body.put("dailyCapMinor", dailyCapMinor);
        body.put("hitlThresholdMinor", perTxCapMinor);
        body.put("allowedJourneys", Set.of("CB-J1", "CB-J2"));
        body.put("allowedCounterparties", Set.of(allowedLfi, allowedMerchant));
        body.put("allowedCorridors", Set.of("DOMESTIC"));
        body.put("expiresAt", Instant.now().plusSeconds(3600).toString());

        HttpResponse<String> response = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/mandates",
                objectMapper.writeValueAsString(body)
        );
        assertThat(response.statusCode())
                .as("POST /mandates status; body=%s", response.body())
                .isEqualTo(201);
        JsonNode json = objectMapper.readTree(response.body());
        assertThat(json.path("status").asText()).isEqualTo("ACTIVE");
        this.mandateId = json.path("mandateId").asText();
        assertThat(this.mandateId).isNotBlank();
    }

    @When("the citizen opens a {string} wallet at {string} linked to deposit {string} and funds {long} {string} minor units")
    public void theCitizenOpensWalletAndFunds(
            String tierName,
            String lfiCode,
            String depositAccountId,
            long initialFundMinor,
            String currency
    ) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mandateId", this.mandateId);
        body.put("walletId", this.walletId);
        body.put("lfiCode", lfiCode);
        body.put("linkedDepositAccountId", depositAccountId);
        body.put("tier", tierName);
        body.put("currency", currency);
        body.put("initialFundMinor", initialFundMinor);

        HttpResponse<String> response = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/cb-j1/onboarding-funding",
                objectMapper.writeValueAsString(body)
        );
        recordResponse(response);
        assertThat(response.statusCode())
                .as("POST /cb-j1/onboarding-funding status; body=%s", response.body())
                .isEqualTo(200);
        assertThat(this.lastJson.path("journeyCode").asText()).isEqualTo("CB-J1");
        assertThat(this.lastJson.path("status").asText()).isEqualTo("COMPLETED");
    }

    @Then("{long} {string} minor units are settled in the CBDC wallet and {long} minor units are swept back via reverse waterfall")
    public void minorUnitsAreSettledAndSweptBack(
            long expectedSettledMinor,
            String expectedCurrency,
            long expectedSweptMinor
    ) {
        assertThat(this.lastJson.path("walletId").asText()).isEqualTo(this.walletId);
        assertThat(this.lastJson.path("currency").asText()).isEqualTo(expectedCurrency);
        assertThat(this.lastJson.path("settledMinor").asLong()).isEqualTo(expectedSettledMinor);
        assertThat(this.lastJson.path("sweptToDepositMinor").asLong()).isEqualTo(expectedSweptMinor);
    }

    @When("the citizen pays merchant {string} via {string} for {long} {string} minor units")
    public void theCitizenPaysMerchantViaRail(
            String merchantId,
            String rail,
            long amountMinor,
            String currency
    ) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mandateId", this.mandateId);
        body.put("sourceWalletId", this.walletId);
        body.put("targetId", merchantId);
        body.put("rail", rail);
        body.put("amountMinor", amountMinor);
        body.put("currency", currency);

        HttpResponse<String> response = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/cb-j2/pay",
                objectMapper.writeValueAsString(body)
        );
        recordResponse(response);
    }

    @Then("the payment succeeds with status {string}")
    public void thePaymentSucceedsWithStatus(String expectedStatus) {
        assertThat(this.lastResponse.statusCode())
                .as("POST /cb-j2/pay status; body=%s", this.lastResponse.body())
                .isEqualTo(200);
        assertThat(this.lastJson.path("journeyCode").asText()).isEqualTo("CB-J2");
        assertThat(this.lastJson.path("status").asText()).isEqualTo(expectedStatus);
        assertThat(this.lastJson.path("idempotentReplay").asBoolean()).isFalse();
    }

    @Then("the CBDC wallet balance is {long} {string} minor units and swept deposit total is {long}")
    public void theCbdcWalletBalanceAndSweptTotalAre(
            long expectedBalanceMinor,
            String expectedCurrency,
            long expectedSweptMinor
    ) throws Exception {
        JsonNode wallet = fetchWallet();
        assertThat(wallet.path("walletId").asText()).isEqualTo(this.walletId);
        assertThat(wallet.path("currency").asText()).isEqualTo(expectedCurrency);
        assertThat(wallet.path("balanceMinor").asLong()).isEqualTo(expectedBalanceMinor);
        assertThat(wallet.path("depositSweptMinor").asLong()).isEqualTo(expectedSweptMinor);
        assertThat(wallet.path("frozen").asBoolean()).isFalse();
    }

    @Then("the CBDC wallet balance remains {long} {string} minor units")
    public void theCbdcWalletBalanceRemains(long expectedBalanceMinor, String expectedCurrency) throws Exception {
        JsonNode wallet = fetchWallet();
        assertThat(wallet.path("walletId").asText()).isEqualTo(this.walletId);
        assertThat(wallet.path("currency").asText()).isEqualTo(expectedCurrency);
        assertThat(wallet.path("balanceMinor").asLong()).isEqualTo(expectedBalanceMinor);
    }

    @Then("the CBDC audit trail contains approved receipts for journeys {string} and {string}")
    public void theCbdcAuditTrailContainsApprovedReceipts(String journey1, String journey2) throws Exception {
        HttpResponse<String> response = sendAuthenticatedGet("/api/v1/cbdc/journeys/audit");
        assertThat(response.statusCode())
                .as("GET /audit status; body=%s", response.body())
                .isEqualTo(200);
        JsonNode audits = objectMapper.readTree(response.body());
        assertThat(audits.isArray()).isTrue();

        List<JsonNode> matchingWalletAudits = new java.util.ArrayList<>();
        for (JsonNode entry : audits) {
            if (this.mandateId.equals(entry.path("mandateId").asText())
                    && this.walletId.equals(entry.path("walletId").asText())) {
                matchingWalletAudits.add(entry);
            }
        }
        assertThat(matchingWalletAudits)
                .as("Audit entries for mandateId=%s walletId=%s", this.mandateId, this.walletId)
                .isNotEmpty();

        for (String expectedJourney : List.of(journey1, journey2)) {
            boolean found = matchingWalletAudits.stream().anyMatch(entry ->
                    expectedJourney.equals(entry.path("journeyCode").asText())
                            && "APPROVED".equals(entry.path("decision").asText())
                            && entry.path("traceparent").asText("").matches("^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$")
            );
            assertThat(found)
                    .as("Expected APPROVED audit receipt with valid traceparent for journey %s in %s",
                            expectedJourney, matchingWalletAudits)
                    .isTrue();
        }
    }

    @When("an unauthenticated citizen requests the CBDC audit trail without JWT or DPoP proof")
    public void anUnauthenticatedCitizenRequestsAuditWithoutJwtOrDpop() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(resolveBaseUrl() + "/api/v1/cbdc/journeys/audit"))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        recordResponse(response);
    }

    @Then("the request is rejected with HTTP {int} and RFC 9457 {string}")
    public void theRequestIsRejectedWithProblemJson(int expectedStatus, String expectedMediaType) {
        assertRejectedProblemJson(expectedStatus, expectedMediaType);
    }

    @Then("the payment is rejected with HTTP {int} and RFC 9457 {string}")
    public void thePaymentIsRejectedWithProblemJson(int expectedStatus, String expectedMediaType) {
        assertRejectedProblemJson(expectedStatus, expectedMediaType);
        assertThat(this.lastJson.path("code").asText())
                .isIn("per_tx_cap_exceeded", "tier_per_tx_limit_exceeded");
    }

    private void assertRejectedProblemJson(int expectedStatus, String expectedMediaType) {
        assertThat(this.lastResponse.statusCode())
                .as("Rejected HTTP status; body=%s", this.lastResponse.body())
                .isEqualTo(expectedStatus);
        String contentType = this.lastResponse.headers().firstValue("Content-Type").orElse("");
        assertThat(contentType).startsWith(expectedMediaType);
        assertThat(this.lastJson.path("status").asInt()).isEqualTo(expectedStatus);
        assertThat(this.lastJson.path("code").asText()).isNotBlank();
    }

    private JsonNode fetchWallet() throws Exception {
        HttpResponse<String> response = sendAuthenticatedGet("/api/v1/cbdc/journeys/wallets/" + this.walletId);
        assertThat(response.statusCode())
                .as("GET /wallets/%s status; body=%s", this.walletId, response.body())
                .isEqualTo(200);
        return objectMapper.readTree(response.body());
    }

    private HttpResponse<String> sendAuthenticatedGet(String path) throws Exception {
        String url = resolveBaseUrl() + path;
        String dpopProof = buildDpopProof("GET", url, this.accessToken);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Authorization", "DPoP " + this.accessToken)
                .header("DPoP", dpopProof)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> sendAuthenticatedPost(String path, String jsonBody) throws Exception {
        String url = resolveBaseUrl() + path;
        String dpopProof = buildDpopProof("POST", url, this.accessToken);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Authorization", "DPoP " + this.accessToken)
                .header("DPoP", dpopProof)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .header("Idempotency-Key", "idem-cbj1-" + UUID.randomUUID())
                .header("traceparent", generateTraceparent())
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> sendAuthenticatedPut(String path, String jsonBody, String token) throws Exception {
        String url = resolveBaseUrl() + path;
        String dpopProof = buildDpopProof("PUT", url, token);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Authorization", "DPoP " + token)
                .header("DPoP", dpopProof)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .header("Idempotency-Key", "idem-cbj1-kyc-" + UUID.randomUUID())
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
