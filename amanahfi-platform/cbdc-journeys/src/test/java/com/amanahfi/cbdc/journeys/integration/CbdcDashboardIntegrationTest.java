package com.amanahfi.cbdc.journeys.integration;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Execution(ExecutionMode.SAME_THREAD)
class CbdcDashboardIntegrationTest {

    private static final KeyPair AS_RSA_KEYPAIR = generateRsaKeyPair();
    private static final KeyPair OPERATOR_EC_KEYPAIR = generateEcKeyPair();
    private static final KeyPair OWNER_EC_KEYPAIR = generateEcKeyPair();
    private static final String KID = "cbdc-dash-rs256-1";
    private static final String ISSUER = "https://auth.cbdc.amanahfi.internal";
    private static final String AUDIENCE = "amanahfi-cbdc-journeys";

    @DynamicPropertySource
    static void configureTrust(DynamicPropertyRegistry registry) {
        String spki = Base64.getEncoder().encodeToString(AS_RSA_KEYPAIR.getPublic().getEncoded());
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:cbdc_dash_it;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> "1");
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
        registry.add("amanahfi.cbdc.journeys.security.trusted-public-keys-spki." + KID, () -> spki);
        registry.add("amanahfi.cbdc.journeys.security.expected-issuer", () -> ISSUER);
        registry.add("amanahfi.cbdc.journeys.security.expected-audience", () -> AUDIENCE);
    }

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @Autowired
    private CbdcAuditDecisionRepository auditRepository;

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    private MockMvc mockMvc;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders.webAppContextSetup(wac)
                .apply(springSecurity())
                .build();
    }

    @Test
    void shouldServeStaticUiEnforceRbacAndMeetBoundedSqlIoBudget() throws Exception {
        mockMvc.perform(get("/cbdc/dashboard/index.html"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("default-src 'self'")))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Digital Dirham (CBDC) Dashboard")));
        mockMvc.perform(get("/cbdc/dashboard/styles.css")).andExpect(status().isOk());
        mockMvc.perform(get("/cbdc/dashboard/app.js")).andExpect(status().isOk());

        // Unauthenticated API call fails closed with 401 ProblemDetails
        mockMvc.perform(get("/api/v1/cbdc/digital-dirham/dashboard/summary")
                        .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        // Plain wallet-owner without operator role or journey.read scope receives 403
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String ownerSub = "dash-owner-" + suffix;
        String plainOwnerToken = issueJwt(ownerSub, OWNER_EC_KEYPAIR,
                "cbdc:mandate.write cbdc:journey.execute cbdc:wallet.credit cbdc:wallet.transfer cbdc:wallet.fund", List.of("wallet-owner"));
        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/dashboard/summary"), "GET",
                        "/api/v1/cbdc/digital-dirham/dashboard/summary", plainOwnerToken, OWNER_EC_KEYPAIR))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));

        // Seed real wallet + incoming transfer through OpenAPI endpoints
        String operatorToken = issueJwt("dash-op-" + suffix, OPERATOR_EC_KEYPAIR,
                "cbdc:kyc.write cbdc:journey.read cbdc:compliance.freeze", List.of("cbdc-operator"));
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/" + ownerSub), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/" + ownerSub, operatorToken, OPERATOR_EC_KEYPAIR)
                        .header("Idempotency-Key", "idem-dash-kyc-" + suffix)
                        .contentType("application/json")
                        .content("{\"status\":\"PASSED\",\"verificationRef\":\"eid-dash-1\"}"))
                .andExpect(status().isOk());

        String walletId = "wal-dash-" + suffix;
        String mandateResp = mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", plainOwnerToken, OWNER_EC_KEYPAIR)
                        .header("Idempotency-Key", "idem-dash-m-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"agentId":"%s","holderWalletId":"%s","currency":"AED","perTxCapMinor":50000,"dailyCapMinor":100000,"hitlThresholdMinor":100000,"allowedJourneys":["CB-J1"],"allowedCounterparties":["LFI-FAB"],"allowedCorridors":["DOMESTIC"],"expiresAt":"%s"}
                                """.formatted(ownerSub, walletId, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String mandateId = objectMapper.readTree(mandateResp).path("mandateId").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets"), "POST",
                        "/api/v1/cbdc/journeys/wallets", plainOwnerToken, OWNER_EC_KEYPAIR)
                        .header("Idempotency-Key", "idem-dash-w-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"mandateId":"%s","walletId":"%s","lfiCode":"LFI-FAB","linkedDepositAccountId":null,"tier":"TIER_1","currency":"AED"}
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isCreated());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/incoming-transfers"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/incoming-transfers", plainOwnerToken, OWNER_EC_KEYPAIR)
                        .header("Idempotency-Key", "idem-dash-in-" + suffix)
                        .contentType("application/json")
                        .content("{\"transferId\":\"T-DASH-" + suffix + "\",\"amountMinor\":15000,\"currency\":\"AED\",\"senderRef\":\"SEED\"}"))
                .andExpect(status().isOk());

        // Open recipient wallet with linked deposit account near TIER_1 maxHolding (50_000) & execute P2P waterfall sweep (burns 1_000)
        String rxDepositId = "dep-dash-rx-" + suffix;
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/deposits"), "POST",
                        "/api/v1/cbdc/journeys/deposits", plainOwnerToken, OWNER_EC_KEYPAIR)
                        .header("Idempotency-Key", "idem-dash-dep-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"depositAccountId":"%s","lfiCode":"LFI-FAB","currency":"AED","initialBalanceMinor":0}
                                """.formatted(rxDepositId)))
                .andExpect(status().isCreated());

        String rxWalletId = "wal-dash-rx-" + suffix;
        String rxMandateResp = mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", plainOwnerToken, OWNER_EC_KEYPAIR)
                        .header("Idempotency-Key", "idem-dash-mrx-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"agentId":"%s","holderWalletId":"%s","currency":"AED","perTxCapMinor":50000,"dailyCapMinor":100000,"hitlThresholdMinor":100000,"allowedJourneys":["CB-J1"],"allowedCounterparties":["LFI-FAB"],"allowedCorridors":["DOMESTIC"],"expiresAt":"%s"}
                                """.formatted(ownerSub, rxWalletId, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String rxMandateId = objectMapper.readTree(rxMandateResp).path("mandateId").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets"), "POST",
                        "/api/v1/cbdc/journeys/wallets", plainOwnerToken, OWNER_EC_KEYPAIR)
                        .header("Idempotency-Key", "idem-dash-wrx-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"mandateId":"%s","walletId":"%s","lfiCode":"LFI-FAB","linkedDepositAccountId":"%s","tier":"TIER_1","currency":"AED"}
                                """.formatted(rxMandateId, rxWalletId, rxDepositId)))
                .andExpect(status().isCreated());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + rxWalletId + "/incoming-transfers"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + rxWalletId + "/incoming-transfers", plainOwnerToken, OWNER_EC_KEYPAIR)
                        .header("Idempotency-Key", "idem-dash-rxin-" + suffix)
                        .contentType("application/json")
                        .content("{\"transferId\":\"T-DASH-RX-" + suffix + "\",\"amountMinor\":49000,\"currency\":\"AED\",\"senderRef\":\"SEED\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/transfer", plainOwnerToken, OWNER_EC_KEYPAIR)
                        .header("Idempotency-Key", "idem-dash-p2p-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","targetWalletId":"%s","amountMinor":2000,"currency":"AED","transferId":"P2P-DASH-%s"}
                                """.formatted(walletId, rxWalletId, suffix)))
                .andExpect(status().isCreated());

        // Seed edge cases: stale dailySpentDate wallet, non-P2P DENIED audit, and non-APPROVED CB_J4 audit
        walletRepository.save(new CbdcLedgerWallet(
                CbdcWalletOwner.of("stale-owner-" + suffix),
                "wal-stale-" + suffix,
                "LFI-FAB",
                null,
                CbdcWalletTier.TIER_2,
                "AED",
                BigInteger.valueOf(5000),
                BigInteger.ZERO,
                BigInteger.ZERO,
                BigInteger.ZERO,
                BigInteger.valueOf(99_999L),
                LocalDate.of(2026, 12, 1),
                false,
                null,
                null
        ));
        auditRepository.save(new CbdcAuditDecision(
                "aud-j1-denied-" + suffix, CbdcJourneyCode.CB_J1, "DENIED", "KYC_PENDING",
                "agent-1", mandateId, walletId, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01", Instant.now()));
        auditRepository.save(new CbdcAuditDecision(
                "aud-j4-denied-" + suffix, CbdcJourneyCode.CB_J4, "DENIED", "FX_EXPIRED",
                "agent-1", mandateId, walletId, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b8-01", Instant.now()));

        // ROLE_cbdc-operator without SCOPE_cbdc:journey.read can inspect wallet for dashboard inspector
        String roleOnlyOpToken = issueJwt("dash-role-op-" + suffix, OPERATOR_EC_KEYPAIR,
                "cbdc:compliance.freeze", List.of("cbdc-operator"));
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + walletId), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + walletId, roleOnlyOpToken, OPERATOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.walletId").value(walletId));

        // Freeze wallet via operator console endpoint
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/wallet/" + walletId + "/freeze"), "POST",
                        "/api/v1/cbdc/digital-dirham/wallet/" + walletId + "/freeze", roleOnlyOpToken, OPERATOR_EC_KEYPAIR)
                        .header("Idempotency-Key", "idem-dash-frz-" + suffix)
                        .contentType("application/json")
                        .content("{\"reason\":\"AML_CHECK\"}"))
                .andExpect(status().isOk());

        // Measure exact SQL query count (Scale & Volume I/O budget: <= 6 queries)
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/dashboard/summary"), "GET",
                        "/api/v1/cbdc/digital-dirham/dashboard/summary", roleOnlyOpToken, OPERATOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supply.totalCirculationMinor").value(68000))
                .andExpect(jsonPath("$.supply.totalDepositSweptMinor").value(1000))
                .andExpect(jsonPath("$.supply.totalDailySpendMinor").value(2000))
                .andExpect(jsonPath("$.supply.totalMintedMinor").value(64000))
                .andExpect(jsonPath("$.supply.totalBurnedMinor").value(1000))
                .andExpect(jsonPath("$.supply.reconciliationDriftMinor").value(-5000))
                .andExpect(jsonPath("$.wallets.totalWallets").value(3))
                .andExpect(jsonPath("$.wallets.frozenWallets").value(1))
                .andExpect(jsonPath("$.wallets.tier1Count").value(2))
                .andExpect(jsonPath("$.wallets.tier2Count").value(1))
                .andExpect(jsonPath("$.transfers.totalP2pCount").value(1))
                .andExpect(jsonPath("$.transfers.settledP2pCount").value(1))
                .andExpect(jsonPath("$.transfers.failedOrRejectedCount").value(0))
                .andExpect(jsonPath("$.transfers.totalP2pVolumeMinor").value(2000))
                .andExpect(jsonPath("$.transfers.failureRateBps").value(0))
                .andExpect(jsonPath("$.governance.pvpSettlementCount").value(0))
                .andExpect(jsonPath("$.governance.freezeDecisionCount").value(1))
                .andExpect(jsonPath("$.health.status").value("UP"))
                .andExpect(jsonPath("$.health.dashboardEnabled").value(true))
                .andExpect(jsonPath("$.health.outboxPublishedCount").value(0))
                .andExpect(jsonPath("$.health.auditRejectedCount").value(0))
                .andExpect(jsonPath("$.health.errorRateBps").value(0));

        assertThat(stats.getPrepareStatementCount())
                .as("Dashboard KPI summary must execute <= 6 bounded SQL aggregate queries (O(1) I/O budget)")
                .isLessThanOrEqualTo(6L);
    }

    private MockHttpServletRequestBuilder withDpop(
            MockHttpServletRequestBuilder builder,
            String method,
            String path,
            String token,
            KeyPair dpopKey
    ) throws Exception {
        String dpop = buildDpopProof(method, "http://localhost" + path, token, dpopKey, UUID.randomUUID().toString());
        return builder
                .header("Authorization", "DPoP " + token)
                .header("DPoP", dpop)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .accept("application/json");
    }

    private String issueJwt(String sub, KeyPair dpopKey, String scope, List<String> realmRoles) throws Exception {
        Map<String, Object> header = Map.of("alg", "RS256", "typ", "JWT", "kid", KID);
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", sub);
        claims.put("iss", ISSUER);
        claims.put("aud", AUDIENCE);
        claims.put("exp", Instant.now().plusSeconds(300).getEpochSecond());
        claims.put("nbf", Instant.now().minusSeconds(5).getEpochSecond());
        claims.put("scope", scope);
        claims.put("realm_access", Map.of("roles", realmRoles));
        claims.put("cnf", Map.of("jkt", ecJkt(dpopKey)));
        String h = b64u(objectMapper.writeValueAsBytes(header));
        String p = b64u(objectMapper.writeValueAsBytes(claims));
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(AS_RSA_KEYPAIR.getPrivate());
        sig.update((h + "." + p).getBytes(StandardCharsets.US_ASCII));
        return h + "." + p + "." + b64u(sig.sign());
    }

    private String buildDpopProof(String htm, String htu, String token, KeyPair ecKey, String jti) throws Exception {
        Map<String, Object> header = Map.of("alg", "ES256", "typ", "dpop+jwt", "jwk", ecPublicJwk(ecKey));
        byte[] athHash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        Map<String, Object> claims = Map.of(
                "jti", jti,
                "htm", htm,
                "htu", htu,
                "iat", Instant.now().getEpochSecond(),
                "ath", b64u(athHash)
        );
        String h = b64u(objectMapper.writeValueAsBytes(header));
        String p = b64u(objectMapper.writeValueAsBytes(claims));
        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(ecKey.getPrivate());
        sig.update((h + "." + p).getBytes(StandardCharsets.US_ASCII));
        return h + "." + p + "." + b64u(sig.sign());
    }

    private String ecJkt(KeyPair ecKey) throws Exception {
        JsonNode node = objectMapper.valueToTree(ecPublicJwk(ecKey));
        return CbdcFapi2JwtDpopVerifier.computeRfc7638Thumbprint(node);
    }

    private static Map<String, Object> ecPublicJwk(KeyPair ecKey) {
        ECPublicKey pub = (ECPublicKey) ecKey.getPublic();
        return Map.of(
                "kty", "EC",
                "crv", "P-256",
                "x", b64u(toFixed32(pub.getW().getAffineX())),
                "y", b64u(toFixed32(pub.getW().getAffineY()))
        );
    }

    private static byte[] toFixed32(BigInteger val) {
        byte[] raw = val.toByteArray();
        byte[] out = new byte[32];
        if (raw.length >= 32) {
            System.arraycopy(raw, raw.length - 32, out, 0, 32);
        } else {
            System.arraycopy(raw, 0, out, 32 - raw.length, raw.length);
        }
        return out;
    }

    private static String b64u(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            return kpg.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static KeyPair generateEcKeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
            kpg.initialize(new ECGenParameterSpec("secp256r1"));
            return kpg.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
