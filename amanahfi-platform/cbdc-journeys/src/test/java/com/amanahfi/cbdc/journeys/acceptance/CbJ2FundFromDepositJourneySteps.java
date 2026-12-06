package com.amanahfi.cbdc.journeys.acceptance;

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
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

public class CbJ2FundFromDepositJourneySteps {

    private static final String FUND_JOURNEY_SCOPES =
            "cbdc:mandate.write cbdc:mandate.read cbdc:journey.execute cbdc:journey.read cbdc:wallet.fund cbdc:wallet.read";
    private static final String READ_ONLY_SCOPES =
            "cbdc:mandate.read cbdc:journey.read cbdc:wallet.read";
    private static final String KYC_VERIFIER_SCOPES =
            "cbdc:kyc.write cbdc:kyc.read";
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
    private String failedKycWalletId;
    private String unverifiedKycWalletId;
    private String depositAccountId;
    private String mandateId;
    private String fullAccessToken;
    private String readOnlyAccessToken;
    private String kycVerifierToken;
    private BigInteger tier1MaxHoldingMinor;
    private BigInteger depositInitialBalanceMinor;
    private BigInteger lastFundAmountMinor;
    private String lastFundIdempotencyKey;
    private String lastFundExecutionId;
    private BigInteger walletBalanceBeforeRefusal;
    private BigInteger depositBalanceBeforeRefusal;
    private long depositDebitCountBeforeRefusal;
    private HttpResponse<String> lastResponse;
    private JsonNode lastJson;

    public CbJ2FundFromDepositJourneySteps() {
    }

    @Given("the CBDC funding service is healthy and returns configured tier limits")
    public void theCbdcFundingServiceIsHealthyAndReturnsConfiguredTierLimits() throws Exception {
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

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        this.citizenSubject = "citizen-j2-" + suffix;
        this.walletId = "wallet-j2-" + suffix;
        this.failedKycWalletId = "wallet-j2-kyc-fail-" + suffix;
        this.unverifiedKycWalletId = "wallet-j2-unverified-" + suffix;
        this.depositAccountId = "DEP-J2-" + suffix;
        this.fullAccessToken = issueRs256Jwt(this.citizenSubject, FUND_JOURNEY_SCOPES);
        this.readOnlyAccessToken = issueRs256Jwt(this.citizenSubject, READ_ONLY_SCOPES);
        this.kycVerifierToken = issueRs256Jwt("kyc-verifier-" + suffix, KYC_VERIFIER_SCOPES);

        HttpResponse<String> limitsRes = sendAuthenticatedGet("/api/v1/cbdc/journeys/config/tier-limits", this.fullAccessToken);
        assertThat(limitsRes.statusCode())
                .as("GET /config/tier-limits status; body=%s", limitsRes.body())
                .isEqualTo(200);
        JsonNode limitsJson = objectMapper.readTree(limitsRes.body());
        JsonNode tier1 = limitsJson.path("tiers").path("TIER_1");
        assertThat(tier1.isObject())
                .as("Expected configured TIER_1 limits in %s", limitsRes.body())
                .isTrue();
        this.tier1MaxHoldingMinor = tier1.path("maxHoldingMinor").bigIntegerValue();
        assertThat(this.tier1MaxHoldingMinor).isGreaterThan(BigInteger.ZERO);
    }

    @Given("an authenticated citizen opens an empty {string} wallet at {string} with a funded linked deposit account")
    public void anAuthenticatedCitizenOpensAnEmptyWalletWithFundedLinkedDeposit(String tierName, String lfiCode) throws Exception {
        this.depositInitialBalanceMinor = this.tier1MaxHoldingMinor.multiply(BigInteger.TWO);
        BigInteger mandateCap = this.tier1MaxHoldingMinor.multiply(BigInteger.valueOf(4));

        Map<String, Object> mandateBody = new LinkedHashMap<>();
        mandateBody.put("agentId", this.citizenSubject);
        mandateBody.put("holderWalletId", this.walletId);
        mandateBody.put("currency", "AED");
        mandateBody.put("perTxCapMinor", mandateCap);
        mandateBody.put("dailyCapMinor", mandateCap);
        mandateBody.put("hitlThresholdMinor", mandateCap);
        mandateBody.put("allowedJourneys", Set.of("CB-J1", "CB-J2-FUND"));
        mandateBody.put("allowedCounterparties", Set.of(lfiCode));
        mandateBody.put("allowedCorridors", Set.of("DOMESTIC"));
        mandateBody.put("expiresAt", Instant.now().plusSeconds(3600).toString());

        HttpResponse<String> mandateRes = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/mandates",
                objectMapper.writeValueAsString(mandateBody),
                this.fullAccessToken,
                "idem-j2-mandate-" + UUID.randomUUID()
        );
        assertThat(mandateRes.statusCode())
                .as("POST /mandates status; body=%s", mandateRes.body())
                .isEqualTo(201);
        this.mandateId = objectMapper.readTree(mandateRes.body()).path("mandateId").asText();
        assertThat(this.mandateId).isNotBlank();

        Map<String, Object> depositBody = new LinkedHashMap<>();
        depositBody.put("depositAccountId", this.depositAccountId);
        depositBody.put("lfiCode", lfiCode);
        depositBody.put("currency", "AED");
        depositBody.put("initialBalanceMinor", this.depositInitialBalanceMinor);

        HttpResponse<String> depositRes = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/deposits",
                objectMapper.writeValueAsString(depositBody),
                this.fullAccessToken,
                "idem-j2-dep-" + UUID.randomUUID()
        );
        assertThat(depositRes.statusCode())
                .as("POST /deposits status; body=%s", depositRes.body())
                .isEqualTo(201);

        provisionTrustedKyc(this.citizenSubject, "PASSED", "eid-kyc-pass-" + UUID.randomUUID());

        Map<String, Object> openBody = new LinkedHashMap<>();
        openBody.put("mandateId", this.mandateId);
        openBody.put("walletId", this.walletId);
        openBody.put("lfiCode", lfiCode);
        openBody.put("linkedDepositAccountId", this.depositAccountId);
        openBody.put("tier", tierName);
        openBody.put("currency", "AED");
        openBody.put("initialFundMinor", 0);

        HttpResponse<String> openRes = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/cb-j1/onboarding-funding",
                objectMapper.writeValueAsString(openBody),
                this.fullAccessToken,
                "idem-j2-open-" + UUID.randomUUID()
        );
        assertThat(openRes.statusCode())
                .as("POST /cb-j1/onboarding-funding status; body=%s", openRes.body())
                .isEqualTo(200);
        assertThat(objectMapper.readTree(openRes.body()).path("settledMinor").bigIntegerValue())
                .isEqualTo(BigInteger.ZERO);

        this.walletBalanceBeforeRefusal = BigInteger.ZERO;
        this.depositBalanceBeforeRefusal = this.depositInitialBalanceMinor;
        this.depositDebitCountBeforeRefusal = 0L;
    }

    @When("the citizen funds the {string} wallet from the linked deposit within the configured holding limit")
    public void theCitizenFundsWalletWithinHoldingLimit(String expectedTier) throws Exception {
        this.lastFundAmountMinor = this.tier1MaxHoldingMinor.divide(BigInteger.TWO);
        assertThat(this.lastFundAmountMinor).isGreaterThan(BigInteger.ZERO);
        this.lastFundIdempotencyKey = "idem-j2-fund-" + UUID.randomUUID();

        HttpResponse<String> res = sendFundRequest(this.lastFundAmountMinor, this.fullAccessToken, this.lastFundIdempotencyKey);
        recordResponse(res);
        assertThat(res.statusCode())
                .as("POST /wallets/%s/fund (%s) status; body=%s", this.walletId, expectedTier, res.body())
                .isEqualTo(200);

        this.walletBalanceBeforeRefusal = this.lastFundAmountMinor;
        this.depositBalanceBeforeRefusal = this.depositInitialBalanceMinor.subtract(this.lastFundAmountMinor);
        this.depositDebitCountBeforeRefusal = 1L;
    }

    @Then("the direct funding succeeds 1:1 with status {string}")
    public void theDirectFundingSucceedsWithStatus(String expectedStatus) {
        assertThat(this.lastResponse.statusCode()).isEqualTo(200);
        assertThat(this.lastJson.path("journeyCode").asText()).isEqualTo("CB-J2-FUND");
        assertThat(this.lastJson.path("status").asText()).isEqualTo(expectedStatus);
        assertThat(this.lastJson.path("walletId").asText()).isEqualTo(this.walletId);
        assertThat(this.lastJson.path("depositAccountId").asText()).isEqualTo(this.depositAccountId);
        assertThat(this.lastJson.path("debitedDepositMinor").bigIntegerValue()).isEqualTo(this.lastFundAmountMinor);
        assertThat(this.lastJson.path("creditedWalletMinor").bigIntegerValue()).isEqualTo(this.lastFundAmountMinor);
        assertThat(this.lastJson.path("walletBalanceAfterMinor").bigIntegerValue()).isEqualTo(this.lastFundAmountMinor);
        assertThat(this.lastJson.path("depositBalanceAfterMinor").bigIntegerValue())
                .isEqualTo(this.depositInitialBalanceMinor.subtract(this.lastFundAmountMinor));
        assertThat(this.lastJson.path("idempotentReplay").asBoolean()).isFalse();
        this.lastFundExecutionId = this.lastJson.path("executionId").asText();
        assertThat(this.lastFundExecutionId).isNotBlank();
    }

    @Then("the funded CBDC wallet balance increases 1:1 and the linked deposit is debited once")
    public void theFundedWalletAndDepositReflectSingleDebit() throws Exception {
        JsonNode wallet = fetchWallet(this.walletId);
        assertThat(wallet.path("balanceMinor").bigIntegerValue()).isEqualTo(this.lastFundAmountMinor);

        JsonNode deposit = fetchDeposit(this.depositAccountId);
        assertThat(deposit.path("balanceMinor").bigIntegerValue())
                .isEqualTo(this.depositInitialBalanceMinor.subtract(this.lastFundAmountMinor));
        assertThat(deposit.path("debitCount").asLong()).isEqualTo(1L);
    }

    @Then("paired double-entry ledger entries {string} and {string} exist for the wallet")
    public void pairedDoubleEntryLedgerEntriesExistForWallet(String entryType1, String entryType2) throws Exception {
        HttpResponse<String> ledgerRes = sendAuthenticatedGet(
                "/api/v1/cbdc/journeys/wallets/" + this.walletId + "/ledger",
                this.fullAccessToken
        );
        assertThat(ledgerRes.statusCode())
                .as("GET /wallets/%s/ledger status; body=%s", this.walletId, ledgerRes.body())
                .isEqualTo(200);
        JsonNode entries = objectMapper.readTree(ledgerRes.body());
        assertThat(entries.isArray()).isTrue();

        boolean foundDebit = false;
        boolean foundCredit = false;
        for (JsonNode entry : entries) {
            if (this.lastFundExecutionId.equals(entry.path("executionId").asText())) {
                assertThat(entry.path("amountMinor").bigIntegerValue()).isEqualTo(this.lastFundAmountMinor);
                assertThat(entry.path("walletId").asText()).isEqualTo(this.walletId);
                assertThat(entry.path("depositAccountId").asText()).isEqualTo(this.depositAccountId);
                String type = entry.path("entryType").asText();
                if (entryType1.equals(type)) {
                    foundDebit = true;
                } else if (entryType2.equals(type)) {
                    foundCredit = true;
                }
            }
        }
        assertThat(foundDebit).as("Missing ledger entry %s for execution %s", entryType1, this.lastFundExecutionId).isTrue();
        assertThat(foundCredit).as("Missing ledger entry %s for execution %s", entryType2, this.lastFundExecutionId).isTrue();
    }

    @When("the citizen retries the exact same direct funding request with the same Idempotency-Key")
    public void theCitizenRetriesSameDirectFundingWithSameIdempotencyKey() throws Exception {
        HttpResponse<String> retryRes = sendFundRequest(this.lastFundAmountMinor, this.fullAccessToken, this.lastFundIdempotencyKey);
        recordResponse(retryRes);
    }

    @Then("the retry returns idempotentReplay true with no additional wallet credit or deposit debit")
    public void theRetryReturnsReplayWithoutSecondMove() throws Exception {
        assertThat(this.lastResponse.statusCode()).isEqualTo(200);
        assertThat(this.lastJson.path("idempotentReplay").asBoolean()).isTrue();
        assertThat(this.lastJson.path("executionId").asText()).isEqualTo(this.lastFundExecutionId);
        theFundedWalletAndDepositReflectSingleDebit();
    }

    @When("the citizen attempts to fund the {string} wallet above the configured holding limit")
    public void theCitizenAttemptsToFundAboveHoldingLimit(String expectedTier) throws Exception {
        BigInteger overLimitAmount = this.tier1MaxHoldingMinor
                .subtract(this.walletBalanceBeforeRefusal)
                .add(BigInteger.valueOf(1000));
        HttpResponse<String> res = sendFundRequest(overLimitAmount, this.fullAccessToken, "idem-j2-over-" + UUID.randomUUID());
        recordResponse(res);
    }

    @Then("the direct funding is refused with HTTP {int} problem+json code {string} and clear message")
    public void theDirectFundingIsRefusedWithCodeAndMessage(int expectedStatus, String expectedCode) {
        assertProblemJson(expectedStatus, expectedCode);
        assertThat(this.lastJson.path("detail").asText()).isNotBlank();
    }

    @Then("neither the CBDC wallet balance nor the linked deposit balance or debit count changed")
    public void neitherWalletNorDepositChanged() throws Exception {
        JsonNode wallet = fetchWallet(this.walletId);
        assertThat(wallet.path("balanceMinor").bigIntegerValue()).isEqualTo(this.walletBalanceBeforeRefusal);

        JsonNode deposit = fetchDeposit(this.depositAccountId);
        assertThat(deposit.path("balanceMinor").bigIntegerValue()).isEqualTo(this.depositBalanceBeforeRefusal);
        assertThat(deposit.path("debitCount").asLong()).isEqualTo(this.depositDebitCountBeforeRefusal);
    }

    @When("the citizen attempts to fund the wallet with a token lacking fund scope")
    public void theCitizenAttemptsToFundWithoutScope() throws Exception {
        HttpResponse<String> res = sendFundRequest(BigInteger.valueOf(500), this.readOnlyAccessToken, "idem-j2-noscope-" + UUID.randomUUID());
        recordResponse(res);
    }

    @Then("the direct funding is denied with HTTP {int} problem+json code {string} and nothing moves")
    public void theDirectFundingIsDeniedAndNothingMoves(int expectedStatus, String expectedCode) throws Exception {
        assertProblemJson(expectedStatus, expectedCode);
        neitherWalletNorDepositChanged();
    }

    @When("a citizen with failed KYC attempts to open a {string} wallet at {string}")
    public void aCitizenWithFailedKycAttemptsToOpenWallet(String tierName, String lfiCode) throws Exception {
        String failedKycSubject = "citizen-kyc-fail-" + UUID.randomUUID().toString().substring(0, 8);
        String failedKycToken = issueRs256Jwt(failedKycSubject, FUND_JOURNEY_SCOPES);
        BigInteger mandateCap = this.tier1MaxHoldingMinor.multiply(BigInteger.TWO);

        Map<String, Object> mandateBody = new LinkedHashMap<>();
        mandateBody.put("agentId", failedKycSubject);
        mandateBody.put("holderWalletId", this.failedKycWalletId);
        mandateBody.put("currency", "AED");
        mandateBody.put("perTxCapMinor", mandateCap);
        mandateBody.put("dailyCapMinor", mandateCap);
        mandateBody.put("hitlThresholdMinor", mandateCap);
        mandateBody.put("allowedJourneys", Set.of("CB-J1", "CB-J2-FUND"));
        mandateBody.put("allowedCounterparties", Set.of(lfiCode));
        mandateBody.put("allowedCorridors", Set.of("DOMESTIC"));
        mandateBody.put("expiresAt", Instant.now().plusSeconds(3600).toString());

        HttpResponse<String> mandateRes = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/mandates",
                objectMapper.writeValueAsString(mandateBody),
                failedKycToken,
                "idem-j2-kycm-" + UUID.randomUUID()
        );
        assertThat(mandateRes.statusCode()).isEqualTo(201);
        String failedMandateId = objectMapper.readTree(mandateRes.body()).path("mandateId").asText();

        provisionTrustedKyc(failedKycSubject, "FAILED", "eid-kyc-fail-" + UUID.randomUUID());

        Map<String, Object> openBody = new LinkedHashMap<>();
        openBody.put("mandateId", failedMandateId);
        openBody.put("walletId", this.failedKycWalletId);
        openBody.put("lfiCode", lfiCode);
        openBody.put("linkedDepositAccountId", this.depositAccountId);
        openBody.put("tier", tierName);
        openBody.put("currency", "AED");
        openBody.put("initialFundMinor", 0);

        HttpResponse<String> openRes = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/cb-j1/onboarding-funding",
                objectMapper.writeValueAsString(openBody),
                failedKycToken,
                "idem-j2-kyco-" + UUID.randomUUID()
        );
        recordResponse(openRes);
    }

    @Then("wallet onboarding is refused with HTTP {int} problem+json code {string} and no wallet exists")
    public void walletOnboardingRefusedAndNoWalletExists(int expectedStatus, String expectedCode) throws Exception {
        assertProblemJson(expectedStatus, expectedCode);
        HttpResponse<String> getWalletRes = sendAuthenticatedGet(
                "/api/v1/cbdc/journeys/wallets/" + this.failedKycWalletId,
                this.fullAccessToken
        );
        assertThat(getWalletRes.statusCode())
                .as("Expected wallet %s not to exist after failed KYC", this.failedKycWalletId)
                .isEqualTo(404);
    }

    @When("an unverified citizen with no KYC record attempts to open a {string} wallet at {string} passing body kycStatus {string}")
    public void anUnverifiedCitizenWithNoKycRecordAttemptsToOpenWalletPassingBodyKyc(
            String tierName,
            String lfiCode,
            String bodyKycStatus
    ) throws Exception {
        String unverifiedSubject = "citizen-unverified-" + UUID.randomUUID().toString().substring(0, 8);
        String unverifiedToken = issueRs256Jwt(unverifiedSubject, FUND_JOURNEY_SCOPES);
        BigInteger mandateCap = this.tier1MaxHoldingMinor.multiply(BigInteger.TWO);

        Map<String, Object> mandateBody = new LinkedHashMap<>();
        mandateBody.put("agentId", unverifiedSubject);
        mandateBody.put("holderWalletId", this.unverifiedKycWalletId);
        mandateBody.put("currency", "AED");
        mandateBody.put("perTxCapMinor", mandateCap);
        mandateBody.put("dailyCapMinor", mandateCap);
        mandateBody.put("hitlThresholdMinor", mandateCap);
        mandateBody.put("allowedJourneys", Set.of("CB-J1", "CB-J2-FUND"));
        mandateBody.put("allowedCounterparties", Set.of(lfiCode));
        mandateBody.put("allowedCorridors", Set.of("DOMESTIC"));
        mandateBody.put("expiresAt", Instant.now().plusSeconds(3600).toString());

        HttpResponse<String> mandateRes = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/mandates",
                objectMapper.writeValueAsString(mandateBody),
                unverifiedToken,
                "idem-j2-unver-m-" + UUID.randomUUID()
        );
        assertThat(mandateRes.statusCode()).isEqualTo(201);
        String unverifiedMandateId = objectMapper.readTree(mandateRes.body()).path("mandateId").asText();

        Map<String, Object> openBody = new LinkedHashMap<>();
        openBody.put("mandateId", unverifiedMandateId);
        openBody.put("walletId", this.unverifiedKycWalletId);
        openBody.put("lfiCode", lfiCode);
        openBody.put("linkedDepositAccountId", this.depositAccountId);
        openBody.put("tier", tierName);
        openBody.put("currency", "AED");
        openBody.put("initialFundMinor", 0);
        openBody.put("kycStatus", bodyKycStatus);

        HttpResponse<String> openRes = sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/cb-j1/onboarding-funding",
                objectMapper.writeValueAsString(openBody),
                unverifiedToken,
                "idem-j2-unver-o-" + UUID.randomUUID()
        );
        recordResponse(openRes);
    }

    @Then("unverified wallet onboarding is refused with HTTP {int} problem+json code {string} and no wallet exists")
    public void unverifiedWalletOnboardingRefusedAndNoWalletExists(int expectedStatus, String expectedCode) throws Exception {
        assertProblemJson(expectedStatus, expectedCode);
        HttpResponse<String> getWalletRes = sendAuthenticatedGet(
                "/api/v1/cbdc/journeys/wallets/" + this.unverifiedKycWalletId,
                this.fullAccessToken
        );
        assertThat(getWalletRes.statusCode())
                .as("Expected wallet %s not to exist without trusted KYC record", this.unverifiedKycWalletId)
                .isEqualTo(404);
    }

    private void provisionTrustedKyc(String subject, String status, String verificationRef) throws Exception {
        Map<String, Object> kycBody = new LinkedHashMap<>();
        kycBody.put("status", status);
        kycBody.put("verificationRef", verificationRef);
        HttpResponse<String> res = sendAuthenticatedPut(
                "/api/v1/cbdc/journeys/kyc-records/" + subject,
                objectMapper.writeValueAsString(kycBody),
                this.kycVerifierToken,
                "idem-j2-kyc-" + UUID.randomUUID()
        );
        assertThat(res.statusCode())
                .as("PUT /kyc-records/%s status; body=%s", subject, res.body())
                .isEqualTo(200);
    }

    private HttpResponse<String> sendFundRequest(BigInteger amountMinor, String token, String idempotencyKey) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mandateId", this.mandateId);
        body.put("depositAccountId", this.depositAccountId);
        body.put("amountMinor", amountMinor);
        body.put("currency", "AED");
        return sendAuthenticatedPost(
                "/api/v1/cbdc/journeys/wallets/" + this.walletId + "/fund",
                objectMapper.writeValueAsString(body),
                token,
                idempotencyKey
        );
    }

    private JsonNode fetchWallet(String targetWalletId) throws Exception {
        HttpResponse<String> response = sendAuthenticatedGet("/api/v1/cbdc/journeys/wallets/" + targetWalletId, this.fullAccessToken);
        assertThat(response.statusCode())
                .as("GET /wallets/%s status; body=%s", targetWalletId, response.body())
                .isEqualTo(200);
        return objectMapper.readTree(response.body());
    }

    private JsonNode fetchDeposit(String targetDepositId) throws Exception {
        HttpResponse<String> response = sendAuthenticatedGet("/api/v1/cbdc/journeys/deposits/" + targetDepositId, this.fullAccessToken);
        assertThat(response.statusCode())
                .as("GET /deposits/%s status; body=%s", targetDepositId, response.body())
                .isEqualTo(200);
        return objectMapper.readTree(response.body());
    }

    private void assertProblemJson(int expectedStatus, String expectedCode) {
        assertThat(this.lastResponse.statusCode())
                .as("Expected HTTP %s; body=%s", expectedStatus, this.lastResponse.body())
                .isEqualTo(expectedStatus);
        String contentType = this.lastResponse.headers().firstValue("Content-Type").orElse("");
        assertThat(contentType).startsWith("application/problem+json");
        assertThat(this.lastJson.path("status").asInt()).isEqualTo(expectedStatus);
        assertThat(this.lastJson.path("code").asText()).isEqualTo(expectedCode);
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
