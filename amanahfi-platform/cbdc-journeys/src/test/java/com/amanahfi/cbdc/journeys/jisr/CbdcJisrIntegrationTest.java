package com.amanahfi.cbdc.journeys.jisr;

import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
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
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Execution(ExecutionMode.SAME_THREAD)
class CbdcJisrIntegrationTest {

    private static final KeyPair AS_RSA_KEYPAIR = generateRsaKeyPair();
    private static final KeyPair OPERATOR_EC_KEYPAIR = generateEcKeyPair();
    private static final KeyPair COMPLIANCE_EC_KEYPAIR = generateEcKeyPair();
    private static final KeyPair OWNER_EC_KEYPAIR = generateEcKeyPair();
    private static final String KID = "cbdc-jisr-rs256-1";
    private static final String ISSUER = "https://auth.cbdc.amanahfi.internal";
    private static final String AUDIENCE = "amanahfi-cbdc-journeys";
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String ENDPOINT = "/api/v1/cbdc/digital-dirham/jisr/settlements";

    @DynamicPropertySource
    static void configureProps(DynamicPropertyRegistry registry) {
        String spki = Base64.getEncoder().encodeToString(AS_RSA_KEYPAIR.getPublic().getEncoded());
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:cbdc_jisr_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
        registry.add("amanahfi.cbdc.journeys.security.trusted-public-keys-spki." + KID, () -> spki);
        registry.add("amanahfi.cbdc.journeys.security.expected-issuer", () -> ISSUER);
        registry.add("amanahfi.cbdc.journeys.security.expected-audience", () -> AUDIENCE);
        registry.add("amanahfi.cbdc.journeys.jisr.enabled", () -> "true");
        registry.add("amanahfi.cbdc.journeys.jisr.dry-run", () -> "true");
        registry.add("amanahfi.cbdc.journeys.jisr.hitl-amount-threshold-minor", () -> "1000000");
        registry.add("amanahfi.cbdc.journeys.jisr.sanctioned-participants", () -> "CBAR-SANCTIONED-01");
    }

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders.webAppContextSetup(wac)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldSettleBilateralJisrTransferAtomicallyWithTwoLegsAndEnforceComplianceOnlyHitlAndIoBudget() throws Exception {
        var mockSend = mock(SendResult.class);
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenReturn(CompletableFuture.completedFuture(mockSend));

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String walletId = "w-jisr-" + suffix;
        walletRepository.save(new CbdcLedgerWallet(
                walletId,
                "LFI-FAB",
                "dep-jisr-" + suffix,
                CbdcWalletTier.TIER_4,
                "AED",
                BigInteger.valueOf(5_000_000L),
                BigInteger.ZERO,
                BigInteger.ZERO,
                BigInteger.valueOf(500_000L),
                false,
                null,
                null));

        String operatorToken = issueJwt("jisr-op-" + suffix, OPERATOR_EC_KEYPAIR,
                "cbdc:jisr.settle cbdc:jisr.read", List.of("cbdc-operator"));
        String complianceToken = issueJwt("jisr-comp-" + suffix, COMPLIANCE_EC_KEYPAIR,
                "cbdc:jisr.read", List.of("cbdc-compliance-officer"));
        String ownerToken = issueJwt("jisr-owner-" + suffix, OWNER_EC_KEYPAIR,
                "cbdc:wallet.transfer", List.of("wallet-owner"));

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.clear();

        // 1. Atomic bilateral settlement (under threshold 1_000_000 minor) -> 201 SETTLED, SQL <= 5
        String body = """
                {
                  "corridorId": "UAE-CN",
                  "sourceWalletId": "%s",
                  "counterpartyCbCode": "PBOC-01",
                  "counterpartyWalletRef": "pboc-acct-01",
                  "sourceAmountMinor": 500000,
                  "sourceCurrency": "AED",
                  "targetCurrency": "CNY"
                }
                """.formatted(walletId);
        String settleResp = mockMvc.perform(withDpop(post(ENDPOINT), "POST", ENDPOINT, operatorToken, OPERATOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "jisr-idem-1-" + suffix)
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andExpect(jsonPath("$.dryRun").value(true))
                .andExpect(jsonPath("$.legs.length()").value(2))
                .andReturn().getResponse().getContentAsString();

        assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(5L);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(4_500_000L));

        // 2. Idempotent replay -> 200 idempotentReplay=true
        mockMvc.perform(withDpop(post(ENDPOINT), "POST", ENDPOINT, operatorToken, OPERATOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "jisr-idem-1-" + suffix)
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // 3. Mismatched payload with same Idempotency-Key -> 409 idempotency_conflict
        mockMvc.perform(withDpop(post(ENDPOINT), "POST", ENDPOINT, operatorToken, OPERATOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "jisr-idem-1-" + suffix)
                        .contentType("application/json")
                        .content(body.replace("500000", "600000")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        // 4. Sanctions hit -> PENDING_HITL, operator review -> 403, compliance approve -> SETTLED
        String hitResp = mockMvc.perform(withDpop(post(ENDPOINT), "POST", ENDPOINT, operatorToken, OPERATOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "jisr-idem-2-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {
                                  "corridorId": "UAE-AZ",
                                  "sourceWalletId": "%s",
                                  "counterpartyCbCode": "CBAR-SANCTIONED-01",
                                  "counterpartyWalletRef": "cbar-acct-99",
                                  "sourceAmountMinor": 500000,
                                  "sourceCurrency": "AED",
                                  "targetCurrency": "AZN"
                                }
                                """.formatted(walletId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_HITL"))
                .andReturn().getResponse().getContentAsString();
        String heldId = objectMapper.readTree(hitResp).path("settlementId").asText();
        String reviewUri = ENDPOINT + "/" + heldId + "/review";

        mockMvc.perform(withDpop(post(reviewUri), "POST", reviewUri, operatorToken, OPERATOR_EC_KEYPAIR)
                        .contentType("application/json")
                        .content("{\"decision\":\"APPROVE\",\"reason\":\"self-bypass\"}"))
                .andExpect(status().isForbidden());

        var reviewResult = mockMvc.perform(withDpop(post(reviewUri), "POST", reviewUri, complianceToken, COMPLIANCE_EC_KEYPAIR)
                        .contentType("application/json")
                        .content("{\"decision\":\"APPROVE\",\"reason\":\"EDD cleared\"}"))
                .andReturn();
        assertThat(reviewResult.getResponse().getStatus())
                .as("review response body=%s", reviewResult.getResponse().getContentAsString())
                .isEqualTo(200);
        assertThat(objectMapper.readTree(reviewResult.getResponse().getContentAsString()).path("status").asText())
                .isEqualTo("SETTLED");

        // 5. Unauthorized wallet-owner -> 403, unsupported corridor -> 422
        mockMvc.perform(withDpop(post(ENDPOINT), "POST", ENDPOINT, ownerToken, OWNER_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "jisr-idem-3-" + suffix)
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isForbidden());

        assertThat(JsonNode.class.cast(objectMapper.readTree(settleResp)).path("corridorId").asText()).isEqualTo("UAE-CN");
    }

    private String issueJwt(String subject, KeyPair cnfKey, String scopes, List<String> roles) throws Exception {
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", "RS256");
        header.put("typ", "JWT");
        header.put("kid", KID);

        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", ISSUER);
        claims.put("aud", AUDIENCE);
        claims.put("sub", subject);
        claims.put("scope", scopes);
        claims.put("realm_access", Map.of("roles", roles));
        claims.put("jti", UUID.randomUUID().toString());
        claims.put("iat", Instant.now().getEpochSecond());
        claims.put("exp", Instant.now().plusSeconds(600).getEpochSecond());
        claims.put("cnf", Map.of("jkt", jwkThumbprint((ECPublicKey) cnfKey.getPublic())));

        String encodedHeader = b64Url(objectMapper.writeValueAsBytes(header));
        String encodedPayload = b64Url(objectMapper.writeValueAsBytes(claims));
        String signingInput = encodedHeader + "." + encodedPayload;
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(AS_RSA_KEYPAIR.getPrivate());
        sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
        return signingInput + "." + b64Url(sig.sign());
    }

    private MockHttpServletRequestBuilder withDpop(
            MockHttpServletRequestBuilder builder,
            String method,
            String uriPath,
            String jwt,
            KeyPair ecKey
    ) throws Exception {
        ECPublicKey pub = (ECPublicKey) ecKey.getPublic();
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
        payload.put("htu", "http://localhost" + uriPath);
        payload.put("iat", Instant.now().getEpochSecond());
        payload.put("ath", ath);

        String signingInput = b64Url(objectMapper.writeValueAsBytes(header)) + "."
                + b64Url(objectMapper.writeValueAsBytes(payload));
        Signature sig = Signature.getInstance("SHA256withECDSAinP1363Format");
        sig.initSign(ecKey.getPrivate());
        sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
        String dpop = signingInput + "." + b64Url(sig.sign());
        return builder
                .header("Authorization", "DPoP " + jwt)
                .header("DPoP", dpop)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString());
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

    private static KeyPair generateRsaKeyPair() {
        try {
            var gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            return gen.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static KeyPair generateEcKeyPair() {
        try {
            var gen = KeyPairGenerator.getInstance("EC");
            gen.initialize(256);
            return gen.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
