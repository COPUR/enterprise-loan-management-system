package com.amanahfi.cbdc.journeys.integration;

import com.amanahfi.cbdc.journeys.application.CbdcJourneyService;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcKycRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.model.CbdcPaymentRail;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.model.CbdcIncomingTransfer;
import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransfer;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcDepositAccountRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcIncomingTransferRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcP2pTransferRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysExceptionHandler;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.messaging.KafkaCbdcJourneyOutboxRelay;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Execution(ExecutionMode.SAME_THREAD)
class CbdcJourneysIntegrationTest {

    private static final KeyPair AS_RSA_KEYPAIR = generateRsaKeyPair();
    private static final KeyPair CLIENT_EC_KEYPAIR = generateEcKeyPair();
    private static final KeyPair ROGUE_EC_KEYPAIR = generateEcKeyPair();
    private static final KeyPair SUPERVISOR_EC_KEYPAIR = generateEcKeyPair();
    private static final String KID = "cbdc-as-rs256-1";
    private static final String ISSUER = "https://auth.cbdc.amanahfi.internal";
    private static final String AUDIENCE = "amanahfi-cbdc-journeys";
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    @DynamicPropertySource
    static void configureTrust(DynamicPropertyRegistry registry) {
        String spki = Base64.getEncoder().encodeToString(AS_RSA_KEYPAIR.getPublic().getEncoded());
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:cbdc_journeys;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> "1");
        registry.add("amanahfi.cbdc.journeys.security.trusted-public-keys-spki." + KID, () -> spki);
        registry.add("amanahfi.cbdc.journeys.security.expected-issuer", () -> ISSUER);
        registry.add("amanahfi.cbdc.journeys.security.expected-audience", () -> AUDIENCE);
    }

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CbdcOutboxRepository outboxRepository;

    @Autowired
    private KafkaCbdcJourneyOutboxRelay outboxRelay;

    @Autowired
    private CbdcJourneyService journeyService;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @Autowired
    private CbdcIncomingTransferRepository incomingTransferRepository;

    @Autowired
    private CbdcP2pTransferRepository p2pTransferRepository;

    @Autowired
    private CbdcDepositAccountRepository depositAccountRepository;

    @Autowired
    private CbdcLedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private CbdcJourneysExceptionHandler exceptionHandler;

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    private MockMvc mockMvc;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders.webAppContextSetup(wac)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldExecuteBoundedCbJ1ThroughCbJ4AgentJourneysOnSimulatedLedgerWithOutboxRelay() throws Exception {
        SendResult<String, String> mockSend = mock(SendResult.class);
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenReturn(CompletableFuture.completedFuture(mockSend));

        String scopes = "cbdc:mandate.write cbdc:mandate.read cbdc:journey.execute cbdc:journey.read cbdc:journey.hitl";
        String token = issueJwt("agent-treasury-1", CLIENT_EC_KEYPAIR, scopes, Instant.now().plusSeconds(600));
        String kycVerifierToken = issueJwt("kyc-verifier-1", SUPERVISOR_EC_KEYPAIR, "cbdc:kyc.write cbdc:kyc.read", Instant.now().plusSeconds(600));
        String otherAgentToken = issueJwt("agent-rogue-2", ROGUE_EC_KEYPAIR, scopes, Instant.now().plusSeconds(600));
        String supervisorToken = issueJwt("supervisor-cbdc-2", SUPERVISOR_EC_KEYPAIR, "cbdc:journey.hitl", Instant.now().plusSeconds(600));
        String walletId = "wallet-cbdc-" + UUID.randomUUID().toString().substring(0, 8);
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        Instant mandateExp = Instant.now().plusSeconds(7200);

        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/agent-treasury-1"), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/agent-treasury-1", kycVerifierToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-kyc-treasury-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {"status":"PASSED","verificationRef":"eid-treasury-1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PASSED"));

        // Principal-to-agent mismatch on createMandate -> 403
        String createMandateBody = """
                {
                  "agentId": "agent-treasury-1",
                  "holderWalletId": "%s",
                  "currency": "AED",
                  "perTxCapMinor": 200000,
                  "dailyCapMinor": 500000,
                  "hitlThresholdMinor": 40000,
                  "allowedJourneys": ["CB-J1", "CB-J2", "CB-J3", "CB-J4"],
                  "allowedCounterparties": ["LFI-FAB", "MERCH-CARREFOUR-01", "PEER-02", "OFFLINE-TERMINAL-1", "EMP-01", "EMP-02", "CNY-CORP-HK", "SANCTIONED-ENTITY-01"],
                  "allowedCorridors": ["DOMESTIC", "AED-CNY-MBRIDGE", "USD-CNY-NO-AED"],
                  "expiresAt": "%s"
                }
                """.formatted(walletId, mandateExp);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", otherAgentToken, ROGUE_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-mandate-mismatch")
                        .contentType("application/json")
                        .content(createMandateBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("principal_agent_mismatch"));

        // Register family-local mandate (TIER_2 maxHolding=250_000, hitlThreshold=40_000)
        String mandateResp = mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-mandate-create-1")
                        .header("traceparent", traceparent)
                        .contentType("application/json")
                        .content(createMandateBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        String mandateId = objectMapper.readTree(mandateResp).path("mandateId").asText();

        // Mandate idempotency hash must include allowedCounterparties -> 409 idempotency_conflict
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-mandate-create-1")
                        .contentType("application/json")
                        .content(createMandateBody.replace("\"LFI-FAB\", ", "")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        // Cross-agent BOLA/IDOR rejection on getMandate and revokeMandate -> 403 mandate_ownership_violation
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/mandates/" + mandateId), "GET",
                        "/api/v1/cbdc/journeys/mandates/" + mandateId, otherAgentToken, ROGUE_EC_KEYPAIR))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("mandate_ownership_violation"));
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates/" + mandateId + "/revoke"), "POST",
                        "/api/v1/cbdc/journeys/mandates/" + mandateId + "/revoke", otherAgentToken, ROGUE_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-rogue-revoke")
                        .contentType("application/json")
                        .content("{\"reason\":\"Unauthorized revoke attempt\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("mandate_ownership_violation"));

        // CB-J1: Wrong walletId -> 422 wallet_not_bound_to_mandate; wrong currency -> 422 currency_mismatch
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j1/onboarding-funding"), "POST",
                        "/api/v1/cbdc/journeys/cb-j1/onboarding-funding", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj1-wrong-wallet")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "walletId": "other-customer-wallet",
                                  "lfiCode": "LFI-FAB",
                                  "linkedDepositAccountId": "DEP-AE-001",
                                  "tier": "TIER_2",
                                  "currency": "AED",
                                  "initialFundMinor": 1000
                                }
                                """.formatted(mandateId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("wallet_not_bound_to_mandate"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j1/onboarding-funding"), "POST",
                        "/api/v1/cbdc/journeys/cb-j1/onboarding-funding", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj1-wrong-curr")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "walletId": "%s",
                                  "lfiCode": "LFI-FAB",
                                  "linkedDepositAccountId": "DEP-AE-001",
                                  "tier": "TIER_2",
                                  "currency": "USD",
                                  "initialFundMinor": 1000
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("currency_mismatch"));

        // CB-J1: Open TIER_2 wallet (max holding 250_000) and fund 300_000 -> 250_000 held, 50_000 reverse waterfall sweep!
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j1/onboarding-funding"), "POST",
                        "/api/v1/cbdc/journeys/cb-j1/onboarding-funding", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj1-fund-01")
                        .header("traceparent", traceparent)
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "walletId": "%s",
                                  "lfiCode": "LFI-FAB",
                                  "linkedDepositAccountId": "DEP-AE-001",
                                  "tier": "TIER_2",
                                  "currency": "AED",
                                  "initialFundMinor": 300000
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.journeyCode").value("CB-J1"))
                .andExpect(jsonPath("$.settledMinor").value(250000))
                .andExpect(jsonPath("$.sweptToDepositMinor").value(50000));

        // Strict DTO unknown property, invalid rail enum, and currency pattern -> 400 invalid_request
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j2/pay"), "POST",
                        "/api/v1/cbdc/journeys/cb-j2/pay", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj2-unknown-field")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "targetId": "MERCH-CARREFOUR-01",
                                  "rail": "QR_MERCHANT",
                                  "amountMinor": 1000,
                                  "currency": "AED",
                                  "unknownProperty": true
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_request"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j2/pay"), "POST",
                        "/api/v1/cbdc/journeys/cb-j2/pay", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj2-bad-enum")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "targetId": "MERCH-CARREFOUR-01",
                                  "rail": "UNKNOWN_RAIL",
                                  "amountMinor": 1000,
                                  "currency": "aed"
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_request"));

        // CB-J2: QR Merchant payment (15_000) + Idempotency replay + Offline fallback (5_000) + Offline cap exceeded (30_000 -> 422 pre-throw denial)
        String payPayload = """
                {
                  "mandateId": "%s",
                  "sourceWalletId": "%s",
                  "targetId": "MERCH-CARREFOUR-01",
                  "rail": "QR_MERCHANT",
                  "amountMinor": 15000,
                  "currency": "AED"
                }
                """.formatted(mandateId, walletId);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j2/pay"), "POST",
                        "/api/v1/cbdc/journeys/cb-j2/pay", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj2-qr-01")
                        .contentType("application/json")
                        .content(payPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j2/pay"), "POST",
                        "/api/v1/cbdc/journeys/cb-j2/pay", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj2-qr-01")
                        .contentType("application/json")
                        .content(payPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j2/pay"), "POST",
                        "/api/v1/cbdc/journeys/cb-j2/pay", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj2-qr-01")
                        .contentType("application/json")
                        .content(payPayload.replace("15000", "16000")))
                .andExpect(status().isConflict());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j2/pay"), "POST",
                        "/api/v1/cbdc/journeys/cb-j2/pay", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj2-offline-ok")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "targetId": "OFFLINE-TERMINAL-1",
                                  "rail": "OFFLINE_SYNC",
                                  "amountMinor": 5000,
                                  "currency": "AED"
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isOk());

        // Offline cap (25_000) exceeded -> 422 + persisted denial replay
        String overOffline = """
                {
                  "mandateId": "%s",
                  "sourceWalletId": "%s",
                  "targetId": "OFFLINE-TERMINAL-1",
                  "rail": "OFFLINE_SYNC",
                  "amountMinor": 22000,
                  "currency": "AED"
                }
                """.formatted(mandateId, walletId);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j2/pay"), "POST",
                        "/api/v1/cbdc/journeys/cb-j2/pay", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj2-offline-over")
                        .contentType("application/json")
                        .content(overOffline))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("offline_cap_exceeded"));

        // CB-J3: Unauthorized 2nd recipient must fail counterparty_not_allowed -> 422
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j3/disbursements"), "POST",
                        "/api/v1/cbdc/journeys/cb-j3/disbursements", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj3-bad-recip2")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "mode": "G2P_PAYROLL",
                                  "recipientWalletIds": ["EMP-01", "UNAPPROVED-EMP-99"],
                                  "perRecipientMinor": 10000,
                                  "currency": "AED",
                                  "conditionMet": true
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("counterparty_not_allowed"));

        // CB-J3: Programmable G2P Payroll -> triggers HITL challenge -> block initiator self-approval -> separate supervisor JWT approves -> execute -> block single-use replay!
        String j3Pending = mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j3/disbursements"), "POST",
                        "/api/v1/cbdc/journeys/cb-j3/disbursements", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj3-hitl-req")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "mode": "G2P_PAYROLL",
                                  "recipientWalletIds": ["EMP-01", "EMP-02"],
                                  "perRecipientMinor": 25000,
                                  "currency": "AED",
                                  "conditionMet": true
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HITL_REQUIRED"))
                .andReturn().getResponse().getContentAsString();
        String hitlJ3 = objectMapper.readTree(j3Pending).path("hitlChallengeId").asText();

        // CB-J3 Idempotency-Key reuse with changed currency -> 409 idempotency_conflict
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j3/disbursements"), "POST",
                        "/api/v1/cbdc/journeys/cb-j3/disbursements", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj3-hitl-req")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "mode": "G2P_PAYROLL",
                                  "recipientWalletIds": ["EMP-01", "EMP-02"],
                                  "perRecipientMinor": 25000,
                                  "currency": "USD",
                                  "conditionMet": true
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        String resolvePath = "/api/v1/cbdc/journeys/hitl/" + hitlJ3 + "/resolve";
        // Initiator JWT attempting self-approval -> 403 dual_control_violation
        mockMvc.perform(withDpop(post(resolvePath), "POST", resolvePath, token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-hitl-j3-self")
                        .contentType("application/json")
                        .content("""
                                {"approve":true,"note":"Self approval bypass attempt"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("dual_control_violation"));

        // Separate authenticated supervisor JWT approves -> 200 APPROVED with approverId derived from principal.subject()
        mockMvc.perform(withDpop(post(resolvePath), "POST", resolvePath, supervisorToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-hitl-j3-approve")
                        .contentType("application/json")
                        .content("""
                                {"approve":true,"note":"Payroll verified"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.approverId").value("supervisor-cbdc-2"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j3/disbursements"), "POST",
                        "/api/v1/cbdc/journeys/cb-j3/disbursements", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj3-exec-ok")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "mode": "G2P_PAYROLL",
                                  "recipientWalletIds": ["EMP-01", "EMP-02"],
                                  "perRecipientMinor": 25000,
                                  "currency": "AED",
                                  "conditionMet": true,
                                  "hitlChallengeId": "%s"
                                }
                                """.formatted(mandateId, walletId, hitlJ3)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.settledMinor").value(50000));

        // Reuse same single-use HITL token -> 409 hitl_already_consumed
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j3/disbursements"), "POST",
                        "/api/v1/cbdc/journeys/cb-j3/disbursements", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj3-exec-reuse")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "mode": "G2P_PAYROLL",
                                  "recipientWalletIds": ["EMP-01", "EMP-02"],
                                  "perRecipientMinor": 25000,
                                  "currency": "AED",
                                  "conditionMet": true,
                                  "hitlChallengeId": "%s"
                                }
                                """.formatted(mandateId, walletId, hitlJ3)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("hitl_already_consumed"));

        // CB-J4: Cross-wallet freeze attempt -> 422 wallet_not_bound_to_mandate
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j4/cross-border-pvp"), "POST",
                        "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj4-other-wallet")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "other-victim-wallet",
                                  "counterpartyId": "SANCTIONED-ENTITY-01",
                                  "sourceCurrency": "AED",
                                  "targetCurrency": "CNY",
                                  "sourceAmountMinor": 5000,
                                  "fxRateBps": 19500,
                                  "corridor": "AED-CNY-MBRIDGE"
                                }
                                """.formatted(mandateId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("wallet_not_bound_to_mandate"));

        // CB-J4: Source currency mismatch (CNY->AED on AED wallet) -> 422 currency_mismatch
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j4/cross-border-pvp"), "POST",
                        "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj4-curr-mismatch")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "counterpartyId": "CNY-CORP-HK",
                                  "sourceCurrency": "CNY",
                                  "targetCurrency": "AED",
                                  "sourceAmountMinor": 10000,
                                  "fxRateBps": 19500,
                                  "corridor": "AED-CNY-MBRIDGE"
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("currency_mismatch"));

        // CB-J4: Do-no-harm corridor rejection (USD->CNY without AED) -> 422
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j4/cross-border-pvp"), "POST",
                        "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj4-no-aed")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "counterpartyId": "CNY-CORP-HK",
                                  "sourceCurrency": "USD",
                                  "targetCurrency": "CNY",
                                  "sourceAmountMinor": 10000,
                                  "fxRateBps": 72000,
                                  "corridor": "USD-CNY-NO-AED"
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("do_no_harm_aed_leg_required"));

        // CB-J4: Valid mBridge AED -> CNY settlement below HITL threshold (30_000 <= 40_000, fxRateBps=19500 -> 58_500 CNY minor)
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j4/cross-border-pvp"), "POST",
                        "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj4-pvp-ok")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "counterpartyId": "CNY-CORP-HK",
                                  "sourceCurrency": "AED",
                                  "targetCurrency": "CNY",
                                  "sourceAmountMinor": 30000,
                                  "fxRateBps": 19500,
                                  "corridor": "AED-CNY-MBRIDGE"
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.journeyCode").value("CB-J4"))
                .andExpect(jsonPath("$.targetAmountMinor").value(58500));

        // CB-J4 Idempotency-Key reuse with changed fxRateBps -> 409 idempotency_conflict
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j4/cross-border-pvp"), "POST",
                        "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj4-pvp-ok")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "counterpartyId": "CNY-CORP-HK",
                                  "sourceCurrency": "AED",
                                  "targetCurrency": "CNY",
                                  "sourceAmountMinor": 30000,
                                  "fxRateBps": 25000,
                                  "corridor": "AED-CNY-MBRIDGE"
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        // CB-J4 HITL binds fxRateBps: approve 45_000 @ fxRateBps=19500, tamper fxRateBps=25000 -> 403 hitl_parameter_binding_mismatch
        String j4HitlPending = mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j4/cross-border-pvp"), "POST",
                        "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj4-hitl-req")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "counterpartyId": "CNY-CORP-HK",
                                  "sourceCurrency": "AED",
                                  "targetCurrency": "CNY",
                                  "sourceAmountMinor": 45000,
                                  "fxRateBps": 19500,
                                  "corridor": "AED-CNY-MBRIDGE"
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HITL_REQUIRED"))
                .andReturn().getResponse().getContentAsString();
        String hitlJ4 = objectMapper.readTree(j4HitlPending).path("hitlChallengeId").asText();
        String j4ResolvePath = "/api/v1/cbdc/journeys/hitl/" + hitlJ4 + "/resolve";
        mockMvc.perform(withDpop(post(j4ResolvePath), "POST", j4ResolvePath, supervisorToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-hitl-j4-approve")
                        .contentType("application/json")
                        .content("{\"approve\":true,\"note\":\"FX rate locked\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j4/cross-border-pvp"), "POST",
                        "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj4-hitl-tamper")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "counterpartyId": "CNY-CORP-HK",
                                  "sourceCurrency": "AED",
                                  "targetCurrency": "CNY",
                                  "sourceAmountMinor": 45000,
                                  "fxRateBps": 25000,
                                  "corridor": "AED-CNY-MBRIDGE",
                                  "hitlChallengeId": "%s"
                                }
                                """.formatted(mandateId, walletId, hitlJ4)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("hitl_parameter_binding_mismatch"));

        // CB-J4: Sanctions hit freezes wallet on ledger & commits cbdc.wallet.frozen.v1 before throwing 422!
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j4/cross-border-pvp"), "POST",
                        "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj4-sanctions")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "counterpartyId": "SANCTIONED-ENTITY-01",
                                  "sourceCurrency": "AED",
                                  "targetCurrency": "CNY",
                                  "sourceAmountMinor": 5000,
                                  "fxRateBps": 19500,
                                  "corridor": "AED-CNY-MBRIDGE"
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("sanctions_hit_wallet_frozen"));

        // Subsequent sanctions call on already-frozen wallet must fail with wallet_frozen without emitting duplicate freeze event
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j4/cross-border-pvp"), "POST",
                        "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cbj4-sanctions-2")
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "sourceWalletId": "%s",
                                  "counterpartyId": "SANCTIONED-ENTITY-01",
                                  "sourceCurrency": "AED",
                                  "targetCurrency": "CNY",
                                  "sourceAmountMinor": 5000,
                                  "fxRateBps": 19500,
                                  "corridor": "AED-CNY-MBRIDGE"
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("wallet_frozen"));
        long frozenEventsForWallet = outboxRepository.findAll().stream()
                .filter(evt -> "cbdc.wallet.frozen.v1".equals(evt.topic()) && mandateId.equals(evt.mandateId()))
                .count();
        assertThat(frozenEventsForWallet).isEqualTo(1L);

        String walletPath = "/api/v1/cbdc/journeys/wallets/" + walletId;
        mockMvc.perform(withDpop(get(walletPath), "GET", walletPath, token, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.frozen").value(true))
                .andExpect(jsonPath("$.balanceMinor").value(150000))
                .andExpect(jsonPath("$.depositSweptMinor").value(50000));

        // Outbox relay to Kafka ACK + audit trail verification
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/outbox/relay"), "POST",
                        "/api/v1/cbdc/journeys/outbox/relay", token, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failedCount").value(0));

        List<CbdcOutboxEvent> allEvents = outboxRepository.findAll();
        assertThat(allEvents).extracting(CbdcOutboxEvent::topic).contains(
                "cbdc.wallet.funded.v1",
                "cbdc.payment.settled.v1",
                "cbdc.disbursement.settled.v1",
                "cbdc.crossborder.pvp.v1",
                "cbdc.wallet.frozen.v1",
                "cbdc.journey.audit.v1"
        );
        assertThat(allEvents).allSatisfy(evt -> {
            assertThat(evt.deliveryStatus()).isEqualTo(CbdcOutboxEvent.DeliveryStatus.PUBLISHED);
            assertThat(evt.traceparent()).matches("^00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}$");
        });

        // Revoke mandate (<5s barrier) and block double-revocation on distinct Idempotency-Key -> 409 mandate_already_revoked
        String revokePath = "/api/v1/cbdc/journeys/mandates/" + mandateId + "/revoke";
        mockMvc.perform(withDpop(post(revokePath), "POST", revokePath, token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-revoke-mandate-1")
                        .contentType("application/json")
                        .content("""
                                {"reason":"End-of-day agent kill switch"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"));

        mockMvc.perform(withDpop(post(revokePath), "POST", revokePath, token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-revoke-mandate-2")
                        .contentType("application/json")
                        .content("""
                                {"reason":"Overwrite attempt"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("mandate_already_revoked"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/audit"), "GET", "/api/v1/cbdc/journeys/audit", token, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk());
    }

    @Test
    void shouldEnforceVersionOptimisticLockAndPessimisticWriteConcurrency() throws Exception {
        String agent = "agent-conc-1";
        String wId = "wallet-conc-" + UUID.randomUUID().toString().substring(0, 8);
        journeyService.upsertKycRecord(
                "kyc-verifier-conc", agent, CbdcKycRecord.Status.PASSED, "eid-conc-1", "idem-kyc-" + wId, null);
        var mandate = journeyService.createMandate(
                agent,
                agent,
                wId,
                "AED",
                BigInteger.valueOf(10_000),
                BigInteger.valueOf(10_000),
                BigInteger.valueOf(50_000),
                Set.of(CbdcJourneyCode.CB_J1, CbdcJourneyCode.CB_J2),
                Set.of("LFI-FAB", "MERCH-CONC-1"),
                Set.of("DOMESTIC"),
                Instant.now().plusSeconds(3600),
                "idem-conc-mandate-1",
                null
        );
        journeyService.executeCbJ1OnboardingFunding(
                agent,
                mandate.getMandateId(),
                wId,
                "LFI-FAB",
                "DEP-CONC-1",
                CbdcWalletTier.TIER_2,
                "AED",
                BigInteger.valueOf(10_000),
                "idem-conc-fund-1",
                null
        );

        // 1. Real JPA @Version optimistic locking conflict + handler mapping -> 409 optimistic_lock_conflict
        CbdcLedgerWallet snapshot1 = walletRepository.findById(wId).orElseThrow();
        CbdcLedgerWallet snapshot2 = walletRepository.findById(wId).orElseThrow();
        snapshot1.debitForTransfer(BigInteger.valueOf(500), false);
        walletRepository.save(snapshot1);
        snapshot2.debitForTransfer(BigInteger.valueOf(500), false);
        assertThatThrownBy(() -> walletRepository.save(snapshot2))
                .isInstanceOf(OptimisticLockingFailureException.class);
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("X-FAPI-Interaction-ID", UUID.randomUUID().toString());
        var conflictResp = exceptionHandler.handleOptimisticLock(
                new OptimisticLockingFailureException("stale version"), req);
        assertThat(conflictResp.getStatusCode().value()).isEqualTo(409);
        assertThat(conflictResp.getBody().code()).isEqualTo("optimistic_lock_conflict");

        // 2. Real PESSIMISTIC_WRITE concurrent double-spend prevention (balance 9_500, two 7_000 debits -> 1 succeeds, 1 denied)
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> outcomes = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            final String idemKey = "idem-conc-pay-" + i + "-" + UUID.randomUUID();
            outcomes.add(pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                try {
                    var res = journeyService.executeCbJ2Pay(
                            agent,
                            mandate.getMandateId(),
                            wId,
                            "MERCH-CONC-1",
                            CbdcPaymentRail.QR_MERCHANT,
                            BigInteger.valueOf(7_000),
                            "AED",
                            null,
                            idemKey,
                            null
                    );
                    return "OK:" + res.status();
                } catch (Exception ex) {
                    return "ERR:" + ex.getClass().getSimpleName() + ":" + ex.getMessage();
                }
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        List<String> results = new ArrayList<>();
        for (Future<String> f : outcomes) {
            results.add(f.get(10, TimeUnit.SECONDS));
        }
        pool.shutdownNow();
        long okCount = results.stream().filter(s -> s.startsWith("OK:")).count();
        assertThat(okCount).as("concurrent outcomes=%s", results).isEqualTo(1L);
        assertThat(walletRepository.findById(wId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(2_500));
    }

    @Test
    void shouldRejectInvalidJwtDpopReplayAndInsufficientScopes() throws Exception {
        String readOnlyToken = issueJwt("agent-ro", CLIENT_EC_KEYPAIR, "cbdc:journey.read", Instant.now().plusSeconds(300));
        String writeToken = issueJwt("agent-rw", CLIENT_EC_KEYPAIR, "cbdc:mandate.write", Instant.now().plusSeconds(300));

        // 1. Missing Authorization -> 401
        mockMvc.perform(get("/api/v1/cbdc/journeys/audit")
                        .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());

        // 2. alg=none unsigned JWT -> 401
        String algNone = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8))
                + "." + Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"x\"}".getBytes(StandardCharsets.UTF_8))
                + ".sig";
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/audit"), "GET", "/api/v1/cbdc/journeys/audit", algNone, CLIENT_EC_KEYPAIR))
                .andExpect(status().isUnauthorized());

        // 3. Rogue DPoP key mismatch against cnf.jkt -> 401
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/audit"), "GET", "/api/v1/cbdc/journeys/audit", readOnlyToken, ROGUE_EC_KEYPAIR))
                .andExpect(status().isUnauthorized());

        // 4. jti replay -> second call 401
        String fixedJti = UUID.randomUUID().toString();
        String dpop = buildDpopProof("GET", "http://localhost/api/v1/cbdc/journeys/audit", readOnlyToken, CLIENT_EC_KEYPAIR, fixedJti);
        mockMvc.perform(get("/api/v1/cbdc/journeys/audit")
                        .header("Authorization", "DPoP " + readOnlyToken)
                        .header("DPoP", dpop)
                        .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/cbdc/journeys/audit")
                        .header("Authorization", "DPoP " + readOnlyToken)
                        .header("DPoP", dpop)
                        .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());

        // 5. @PreAuthorize scope enforcement ignoring spoofed X-RBAC-Scopes -> 403
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/outbox/relay"), "POST",
                        "/api/v1/cbdc/journeys/outbox/relay", readOnlyToken, CLIENT_EC_KEYPAIR)
                        .header("X-RBAC-Scopes", "cbdc:journey.execute"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));

        // 6. Kafka broker failure marks outbox FAILED without marking PUBLISHED
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));
        String mId = "m-fail-" + UUID.randomUUID().toString().substring(0, 6);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", writeToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-" + mId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "agentId": "agent-rw",
                                  "holderWalletId": "w-fail-1",
                                  "currency": "AED",
                                  "perTxCapMinor": 1000,
                                  "dailyCapMinor": 5000,
                                  "hitlThresholdMinor": 500,
                                  "allowedJourneys": ["CB-J1"],
                                  "allowedCounterparties": ["LFI-1"],
                                  "allowedCorridors": ["DOMESTIC"],
                                  "expiresAt": "%s"
                                }
                                """.formatted(Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated());
        assertThat(outboxRelay.relayPending().failedCount()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void shouldEnforceCbJ2FundHoldingLimitDepositMismatchInsufficientBalanceAndRateLimit() throws Exception {
        String agentId = "agent-j2f-" + UUID.randomUUID().toString().substring(0, 8);
        String walletId = "wal-j2f-" + UUID.randomUUID().toString().substring(0, 8);
        String depositId = "dep-j2f-" + UUID.randomUUID().toString().substring(0, 8);
        String otherDepositId = "dep-other-" + UUID.randomUUID().toString().substring(0, 8);

        String scopes = "cbdc:mandate.write cbdc:mandate.read cbdc:journey.execute cbdc:journey.read cbdc:wallet.fund cbdc:wallet.read";
        String token = issueJwt(agentId, CLIENT_EC_KEYPAIR, scopes, Instant.now().plusSeconds(300));
        String kycVerifierToken = issueJwt("kyc-verifier-j2f", SUPERVISOR_EC_KEYPAIR, "cbdc:kyc.write cbdc:kyc.read", Instant.now().plusSeconds(300));
        String noFundToken = issueJwt(agentId, CLIENT_EC_KEYPAIR, "cbdc:journey.read cbdc:wallet.read", Instant.now().plusSeconds(300));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/config/tier-limits"), "GET",
                        "/api/v1/cbdc/journeys/config/tier-limits", token, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tiers.TIER_1.maxHoldingMinor").value(50000));

        String mandateResp = mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-m-" + agentId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "agentId": "%s",
                                  "holderWalletId": "%s",
                                  "currency": "AED",
                                  "perTxCapMinor": 100000,
                                  "dailyCapMinor": 200000,
                                  "hitlThresholdMinor": 100000,
                                  "allowedJourneys": ["CB-J1", "CB-J2-FUND"],
                                  "allowedCounterparties": ["LFI-FAB"],
                                  "allowedCorridors": ["DOMESTIC"],
                                  "expiresAt": "%s"
                                }
                                """.formatted(agentId, walletId, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String mandateId = objectMapper.readTree(mandateResp).path("mandateId").asText();

        String depPayload = """
                {
                  "depositAccountId": "%s",
                  "lfiCode": "LFI-FAB",
                  "currency": "AED",
                  "initialBalanceMinor": 60000
                }
                """.formatted(depositId);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/deposits"), "POST",
                        "/api/v1/cbdc/journeys/deposits", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dep-" + depositId)
                        .contentType("application/json")
                        .content(depPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.balanceMinor").value(60000));

        // Duplicate registration with new Idempotency-Key -> 409 deposit_already_exists
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/deposits"), "POST",
                        "/api/v1/cbdc/journeys/deposits", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dep-dup-" + depositId)
                        .contentType("application/json")
                        .content(depPayload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("deposit_already_exists"));

        // Register smaller unlinked deposit for mismatch test
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/deposits"), "POST",
                        "/api/v1/cbdc/journeys/deposits", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dep-" + otherDepositId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "depositAccountId": "%s",
                                  "lfiCode": "LFI-FAB",
                                  "currency": "AED",
                                  "initialBalanceMinor": 5000
                                }
                                """.formatted(otherDepositId)))
                .andExpect(status().isCreated());

        // Citizen token without cbdc:kyc.write cannot self-approve KYC -> 403 forbidden
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/" + agentId), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/" + agentId, token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-kyc-self-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {"status":"PASSED","verificationRef":"self-spoof-1"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));

        // Trusted KYC record set to FAILED overrides caller body kycStatus=PASSED -> 403 kyc_verification_failed
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/" + agentId), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/" + agentId, kycVerifierToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-kyc-fail-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {"status":"FAILED","verificationRef":"eid-fail-1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j1/onboarding-funding"), "POST",
                        "/api/v1/cbdc/journeys/cb-j1/onboarding-funding", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-open-fail-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "walletId": "%s",
                                  "lfiCode": "LFI-FAB",
                                  "linkedDepositAccountId": "%s",
                                  "tier": "TIER_1",
                                  "currency": "AED",
                                  "initialFundMinor": 0,
                                  "kycStatus": "PASSED"
                                }
                                """.formatted(mandateId, walletId, depositId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("kyc_verification_failed"));

        // Trusted KYC verifier updates record to PASSED -> GET confirms PASSED, wallet opening succeeds
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/" + agentId), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/" + agentId, kycVerifierToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-kyc-pass-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {"status":"PASSED","verificationRef":"eid-pass-1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PASSED"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/kyc-records/" + agentId), "GET",
                        "/api/v1/cbdc/journeys/kyc-records/" + agentId, kycVerifierToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PASSED"));

        // Open TIER_1 wallet at 0
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j1/onboarding-funding"), "POST",
                        "/api/v1/cbdc/journeys/cb-j1/onboarding-funding", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-open-ok-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "walletId": "%s",
                                  "lfiCode": "LFI-FAB",
                                  "linkedDepositAccountId": "%s",
                                  "tier": "TIER_1",
                                  "currency": "AED",
                                  "initialFundMinor": 0
                                }
                                """.formatted(mandateId, walletId, depositId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settledMinor").value(0));

        // Scope check -> 403 forbidden
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/fund"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/fund", noFundToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-noscope-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "depositAccountId": "%s",
                                  "amountMinor": 1000,
                                  "currency": "AED"
                                }
                                """.formatted(mandateId, depositId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));

        // Unlinked deposit account -> 422 deposit_account_mismatch
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/fund"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/fund", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-mismatch-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "depositAccountId": "%s",
                                  "amountMinor": 1000,
                                  "currency": "AED"
                                }
                                """.formatted(mandateId, otherDepositId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("deposit_account_mismatch"));

        // Fund 45000 (within TIER_1 50000 cap) -> 200 COMPLETED
        String fundBody = """
                {
                  "mandateId": "%s",
                  "depositAccountId": "%s",
                  "amountMinor": 45000,
                  "currency": "AED"
                }
                """.formatted(mandateId, depositId);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/fund"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/fund", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-fund-45k-" + walletId)
                        .contentType("application/json")
                        .content(fundBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.journeyCode").value("CB-J2-FUND"))
                .andExpect(jsonPath("$.walletBalanceAfterMinor").value(45000))
                .andExpect(jsonPath("$.depositBalanceAfterMinor").value(15000))
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        // Idempotent replay -> 200 idempotentReplay=true
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/fund"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/fund", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-fund-45k-" + walletId)
                        .contentType("application/json")
                        .content(fundBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // Exceeds TIER_1 50000 cap -> 422 holding_limit_exceeded
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/fund"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/fund", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-fund-over-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "depositAccountId": "%s",
                                  "amountMinor": 6000,
                                  "currency": "AED"
                                }
                                """.formatted(mandateId, depositId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("holding_limit_exceeded"));

        // Second fund of 20000 (within TIER_1? wait 45k + 5k = 50k; let's open a second small deposit? deposit now has 15000 left; wait: to hit insufficient_deposit_balance let's fund 1000? no deposit=15000, remaining headroom=5000 -> can't exceed 15000 without exceeding holding limit unless TIER_2! Good catch: test insufficient_deposit_balance on a fresh TIER_2 wallet linked to otherDepositId (balance 5000) with fund 10000!)
        String wal2 = "wal2-insuff-" + UUID.randomUUID().toString().substring(0, 6);
        String m2Resp = mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-m2-" + wal2)
                        .contentType("application/json")
                        .content("""
                                {
                                  "agentId": "%s",
                                  "holderWalletId": "%s",
                                  "currency": "AED",
                                  "perTxCapMinor": 100000,
                                  "dailyCapMinor": 200000,
                                  "hitlThresholdMinor": 100000,
                                  "allowedJourneys": ["CB-J1", "CB-J2-FUND"],
                                  "allowedCounterparties": ["LFI-FAB"],
                                  "allowedCorridors": ["DOMESTIC"],
                                  "expiresAt": "%s"
                                }
                                """.formatted(agentId, wal2, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String mandate2Id = objectMapper.readTree(m2Resp).path("mandateId").asText();
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j1/onboarding-funding"), "POST",
                        "/api/v1/cbdc/journeys/cb-j1/onboarding-funding", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-open2-" + wal2)
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "walletId": "%s",
                                  "lfiCode": "LFI-FAB",
                                  "linkedDepositAccountId": "%s",
                                  "tier": "TIER_2",
                                  "currency": "AED",
                                  "initialFundMinor": 0
                                }
                                """.formatted(mandate2Id, wal2, otherDepositId)))
                .andExpect(status().isOk());
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + wal2 + "/fund"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + wal2 + "/fund", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-insuff-" + wal2)
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "depositAccountId": "%s",
                                  "amountMinor": 10000,
                                  "currency": "AED"
                                }
                                """.formatted(mandate2Id, otherDepositId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("insufficient_deposit_balance"));

        // Inspect ledger entries + deposit + 404 deposit
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + walletId + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/ledger", token, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/deposits/" + depositId), "GET",
                        "/api/v1/cbdc/journeys/deposits/" + depositId, token, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.debitCount").value(1));
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/deposits/non-existent-dep"), "GET",
                        "/api/v1/cbdc/journeys/deposits/non-existent-dep", token, CLIENT_EC_KEYPAIR))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("deposit_not_found"));
    }

    @Test
    void shouldPreventDoubleDebitCreditOnConcurrentSameIdempotencyKeyFundRequests() throws Exception {
        String agentId = "agent-j2f-conc-" + UUID.randomUUID().toString().substring(0, 8);
        String walletId = "wal-j2f-conc-" + UUID.randomUUID().toString().substring(0, 8);
        var depositId = "dep-j2f-conc-" + UUID.randomUUID().toString().substring(0, 8);
        journeyService.upsertKycRecord(
                "kyc-verifier-conc-f", agentId, CbdcKycRecord.Status.PASSED, "eid-conc-f-1", "idem-kyc-cf-" + walletId, null);

        var mandate = journeyService.createMandate(
                agentId,
                agentId,
                walletId,
                "AED",
                BigInteger.valueOf(100_000),
                BigInteger.valueOf(200_000),
                BigInteger.valueOf(100_000),
                Set.of(CbdcJourneyCode.CB_J1, CbdcJourneyCode.CB_J2_FUND),
                Set.of("LFI-FAB"),
                Set.of("DOMESTIC"),
                Instant.now().plusSeconds(3600),
                "idem-conc-f-m-" + walletId,
                null
        );
        journeyService.registerDepositAccount(
                depositId,
                "LFI-FAB",
                "AED",
                BigInteger.valueOf(100_000),
                "idem-conc-f-d-" + depositId,
                agentId
        );
        journeyService.executeCbJ1OnboardingFunding(
                agentId,
                mandate.getMandateId(),
                walletId,
                "LFI-FAB",
                depositId,
                CbdcWalletTier.TIER_2,
                "AED",
                BigInteger.ZERO,
                "idem-conc-f-o-" + walletId,
                null
        );

        String sharedIdemKey = "idem-conc-shared-" + UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                var result = journeyService.fundWalletFromDeposit(
                        agentId,
                        mandate.getMandateId(),
                        walletId,
                        depositId,
                        BigInteger.valueOf(20_000),
                        "AED",
                        sharedIdemKey,
                        null
                );
                return result.idempotentReplay();
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        List<Boolean> replays = new ArrayList<>();
        for (Future<Boolean> f : futures) {
            replays.add(f.get(10, TimeUnit.SECONDS));
        }
        pool.shutdownNow();

        assertThat(replays).containsExactlyInAnyOrder(false, true);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(20_000));
        var deposit = depositAccountRepository.findById(depositId).orElseThrow();
        assertThat(deposit.getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(80_000));
        assertThat(deposit.getDebitCount()).isEqualTo(1L);
        assertThat(ledgerEntryRepository.findByWalletIdOrderByOccurredAtDesc(walletId)).hasSize(2);
    }

    @Test
    void shouldRejectOnboardingWithBodyKycPassedWhenNoTrustedKycRecordExists() throws Exception {
        String agentId = "agent-nokyc-" + UUID.randomUUID().toString().substring(0, 8);
        String walletId = "wal-nokyc-" + UUID.randomUUID().toString().substring(0, 8);
        String scopes = "cbdc:mandate.write cbdc:mandate.read cbdc:journey.execute cbdc:journey.read cbdc:wallet.fund cbdc:wallet.read";
        String token = issueJwt(agentId, CLIENT_EC_KEYPAIR, scopes, Instant.now().plusSeconds(300));

        String mandateResp = mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-m-" + agentId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "agentId": "%s",
                                  "holderWalletId": "%s",
                                  "currency": "AED",
                                  "perTxCapMinor": 100000,
                                  "dailyCapMinor": 200000,
                                  "hitlThresholdMinor": 100000,
                                  "allowedJourneys": ["CB-J1", "CB-J2-FUND"],
                                  "allowedCounterparties": ["LFI-FAB"],
                                  "allowedCorridors": ["DOMESTIC"],
                                  "expiresAt": "%s"
                                }
                                """.formatted(agentId, walletId, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String mandateId = objectMapper.readTree(mandateResp).path("mandateId").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j1/onboarding-funding"), "POST",
                        "/api/v1/cbdc/journeys/cb-j1/onboarding-funding", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-nokyc-open-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "walletId": "%s",
                                  "lfiCode": "LFI-FAB",
                                  "linkedDepositAccountId": "DEP-NOKYC-1",
                                  "tier": "TIER_1",
                                  "currency": "AED",
                                  "initialFundMinor": 0,
                                  "kycStatus": "PASSED"
                                }
                                """.formatted(mandateId, walletId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("kyc_verification_failed"));

        // Verified JWT kyc_status=PASSED claim succeeds even without a DB KYC record
        String jwtSubject = "agent-jwt-kyc-" + UUID.randomUUID().toString().substring(0, 8);
        String jwtWalletId = "wal-jwt-kyc-" + UUID.randomUUID().toString().substring(0, 8);
        String jwtKycToken = issueJwtWithKycClaim(jwtSubject, CLIENT_EC_KEYPAIR, scopes, Instant.now().plusSeconds(300), "PASSED");
        String jwtMandateResp = mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", jwtKycToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-m-" + jwtSubject)
                        .contentType("application/json")
                        .content("""
                                {
                                  "agentId": "%s",
                                  "holderWalletId": "%s",
                                  "currency": "AED",
                                  "perTxCapMinor": 100000,
                                  "dailyCapMinor": 200000,
                                  "hitlThresholdMinor": 100000,
                                  "allowedJourneys": ["CB-J1", "CB-J2-FUND"],
                                  "allowedCounterparties": ["LFI-FAB"],
                                  "allowedCorridors": ["DOMESTIC"],
                                  "expiresAt": "%s"
                                }
                                """.formatted(jwtSubject, jwtWalletId, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String jwtMandateId = objectMapper.readTree(jwtMandateResp).path("mandateId").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/cb-j1/onboarding-funding"), "POST",
                        "/api/v1/cbdc/journeys/cb-j1/onboarding-funding", jwtKycToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-jwt-kyc-open-" + jwtWalletId)
                        .contentType("application/json")
                        .content("""
                                {
                                  "mandateId": "%s",
                                  "walletId": "%s",
                                  "lfiCode": "LFI-FAB",
                                  "linkedDepositAccountId": "DEP-JWT-KYC-1",
                                  "tier": "TIER_1",
                                  "currency": "AED",
                                  "initialFundMinor": 0
                                }
                                """.formatted(jwtMandateId, jwtWalletId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void shouldSweepIncomingExcessOnceConservingBalanceRefuseUnlinkedAndAuditFreezeUnfreeze() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String agentId = "agent-j3s-" + suffix;
        String walletId = "wal-j3s-" + suffix;
        String unlinkedWalletId = "wal-j3s-unl-" + suffix;
        String depositId = "dep-j3s-" + suffix;

        String holderScopes = "cbdc:mandate.write cbdc:mandate.read cbdc:journey.execute cbdc:journey.read cbdc:wallet.fund cbdc:wallet.read cbdc:wallet.credit";
        String holderToken = issueJwt(agentId, CLIENT_EC_KEYPAIR, holderScopes, Instant.now().plusSeconds(300));
        String kycToken = issueJwt("kyc-j3s-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:kyc.write", Instant.now().plusSeconds(300));
        String officerToken = issueJwt("officer-j3s-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:compliance.freeze cbdc:journey.read", Instant.now().plusSeconds(300));

        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/" + agentId), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/" + agentId, kycToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-kyc-" + suffix)
                        .contentType("application/json")
                        .content("{\"status\":\"PASSED\",\"verificationRef\":\"eid-j3s-1\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/deposits"), "POST",
                        "/api/v1/cbdc/journeys/deposits", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-dep-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"depositAccountId":"%s","lfiCode":"LFI-FAB","currency":"AED","initialBalanceMinor":0}
                                """.formatted(depositId)))
                .andExpect(status().isCreated());

        String mLinked = objectMapper.readTree(mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-ml-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"agentId":"%s","holderWalletId":"%s","currency":"AED","perTxCapMinor":10000000,"dailyCapMinor":50000000,"hitlThresholdMinor":50000000,"allowedJourneys":["CB-J1","CB-J3-SWEEP"],"allowedCounterparties":["LFI-FAB"],"allowedCorridors":["DOMESTIC"],"expiresAt":"%s"}
                                """.formatted(agentId, walletId, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("mandateId").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets"), "POST",
                        "/api/v1/cbdc/journeys/wallets", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-wl-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"mandateId":"%s","walletId":"%s","lfiCode":"LFI-FAB","linkedDepositAccountId":"%s","tier":"TIER_3","currency":"AED"}
                                """.formatted(mLinked, walletId, depositId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.depositLinked").value(true));

        // Seed 4_950_000 (49500.00 AED), then incoming 100_000 (1000.00 AED) -> cap 5_000_000 + sweep 50_000
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/incoming-transfers"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/incoming-transfers", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-t1-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"T-SEED-%s","amountMinor":4950000,"currency":"AED","senderRef":"PEER-A"}
                                """.formatted(suffix)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sweptToDepositMinor").value(0));

        // Concurrent replay on same transferId (even with different Idempotency-Key) settles exactly once
        String sharedXferId = "T-CONC-" + suffix;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> replayFlags = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            final String idem = "idem-j3s-conc-" + i + "-" + suffix;
            replayFlags.add(pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return journeyService.receiveIncomingTransferWithSweep(
                        agentId, walletId, sharedXferId, BigInteger.valueOf(100_000L), "AED", "PEER-B", idem, null
                ).idempotentReplay();
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        List<Boolean> results = new ArrayList<>();
        for (Future<Boolean> f : replayFlags) {
            results.add(f.get(10, TimeUnit.SECONDS));
        }
        pool.shutdownNow();
        assertThat(results).containsExactlyInAnyOrder(false, true);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(5_000_000L));
        assertThat(depositAccountRepository.findById(depositId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(50_000L));

        // Conflicting payload on same transferId -> 409 idempotency_conflict
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/incoming-transfers"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/incoming-transfers", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-conflict-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"%s","amountMinor":200000,"currency":"AED","senderRef":"PEER-B"}
                                """.formatted(sharedXferId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        // Sweep ledger lists INCOMING_TRANSFER_CREDIT, SWEEP_WALLET_DEBIT, SWEEP_DEPOSIT_CREDIT
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + walletId + "/sweep-ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/sweep-ledger", holderToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));

        // Unlinked wallet refuses excess with 422 no_linked_deposit_account
        String mUnlinked = objectMapper.readTree(mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-mu-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"agentId":"%s","holderWalletId":"%s","currency":"AED","perTxCapMinor":10000000,"dailyCapMinor":50000000,"hitlThresholdMinor":50000000,"allowedJourneys":["CB-J1","CB-J3-SWEEP"],"allowedCounterparties":["LFI-FAB"],"allowedCorridors":["DOMESTIC"],"expiresAt":"%s"}
                                """.formatted(agentId, unlinkedWalletId, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("mandateId").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets"), "POST",
                        "/api/v1/cbdc/journeys/wallets", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-wu-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"mandateId":"%s","walletId":"%s","lfiCode":"LFI-FAB","linkedDepositAccountId":null,"tier":"TIER_3","currency":"AED"}
                                """.formatted(mUnlinked, unlinkedWalletId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.depositLinked").value(false));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + unlinkedWalletId + "/incoming-transfers"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + unlinkedWalletId + "/incoming-transfers", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-u-over-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"T-UNL-OVER-%s","amountMinor":5050000,"currency":"AED","senderRef":"PEER-C"}
                                """.formatted(suffix)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("no_linked_deposit_account"));
        assertThat(walletRepository.findById(unlinkedWalletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.ZERO);

        // Compliance freeze-decisions: requires SCOPE_cbdc:compliance.freeze; FREEZE & UNFREEZE audited; UNFREEZE when not frozen -> 422
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/freeze-decisions"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/freeze-decisions", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-frz-noscope-" + suffix)
                        .contentType("application/json")
                        .content("{\"decision\":\"FREEZE\",\"reason\":\"SANCTIONS_HIT\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/freeze-decisions"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/freeze-decisions", officerToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-unfrz-early-" + suffix)
                        .contentType("application/json")
                        .content("{\"decision\":\"UNFREEZE\",\"reason\":\"CLEARED_REVIEW\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("wallet_not_frozen"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/freeze-decisions"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/freeze-decisions", officerToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-frz-" + suffix)
                        .contentType("application/json")
                        .content("{\"decision\":\"FREEZE\",\"reason\":\"SANCTIONS_HIT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.frozen").value(true));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/freeze-decisions"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/freeze-decisions", officerToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-unfrz-" + suffix)
                        .contentType("application/json")
                        .content("{\"decision\":\"UNFREEZE\",\"reason\":\"CLEARED_REVIEW\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.frozen").value(false));

        // BLOCKER-3 guard: fundWalletFromDeposit on unlinked wallet returns 422 no_linked_deposit_account (never 500 NPE)
        String mUnlinkedFund = objectMapper.readTree(mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-muf-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"agentId":"%s","holderWalletId":"%s","currency":"AED","perTxCapMinor":10000000,"dailyCapMinor":50000000,"hitlThresholdMinor":50000000,"allowedJourneys":["CB-J2-FUND","CB-J3-SWEEP"],"allowedCounterparties":["LFI-FAB"],"allowedCorridors":["DOMESTIC"],"expiresAt":"%s"}
                                """.formatted(agentId, unlinkedWalletId, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("mandateId").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + unlinkedWalletId + "/fund"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + unlinkedWalletId + "/fund", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-fund-unl-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"mandateId":"%s","depositAccountId":"%s","amountMinor":1000,"currency":"AED"}
                                """.formatted(mUnlinkedFund, depositId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("no_linked_deposit_account"));

        // BLOCKER-2 guard: cross-wallet PK collision on transferId (both concurrent and sequential) maps cleanly to 409 idempotency_conflict
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + unlinkedWalletId + "/incoming-transfers"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + unlinkedWalletId + "/incoming-transfers", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-xwallet-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"T-CONC-%s","amountMinor":1000,"currency":"AED","senderRef":"PEER-X"}
                                """.formatted(suffix)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        String raceTransferId = "T-RACE-XW-" + suffix;
        ExecutorService crossWalletPool = Executors.newFixedThreadPool(2);
        CountDownLatch crossReady = new CountDownLatch(2);
        CountDownLatch crossGo = new CountDownLatch(1);
        Future<Integer> raceA = crossWalletPool.submit(() -> {
            crossReady.countDown();
            crossGo.await(5, TimeUnit.SECONDS);
            try {
                journeyService.receiveIncomingTransferWithSweep(
                        agentId, walletId, raceTransferId, BigInteger.valueOf(1000), "AED", "PEER-R",
                        "idem-race-a-" + suffix, null);
                return 200;
            } catch (com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException ex) {
                return ex.httpStatus();
            }
        });
        Future<Integer> raceB = crossWalletPool.submit(() -> {
            crossReady.countDown();
            crossGo.await(5, TimeUnit.SECONDS);
            try {
                journeyService.receiveIncomingTransferWithSweep(
                        agentId, unlinkedWalletId, raceTransferId, BigInteger.valueOf(1000), "AED", "PEER-R",
                        "idem-race-b-" + suffix, null);
                return 200;
            } catch (com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException ex) {
                return ex.httpStatus();
            }
        });
        assertThat(crossReady.await(5, TimeUnit.SECONDS)).isTrue();
        crossGo.countDown();
        List<Integer> raceStatuses = List.of(raceA.get(10, TimeUnit.SECONDS), raceB.get(10, TimeUnit.SECONDS));
        crossWalletPool.shutdownNow();
        assertThat(raceStatuses).containsExactlyInAnyOrder(200, 409);

        // BLOCKER-1 guard: canonical lock order (wallet -> deposit) prevents AB-BA deadlock under concurrent fund + sweep
        String lockDepId = "dep-lock-" + suffix;
        String lockWalletId = "wal-lock-" + suffix;
        journeyService.registerDepositAccount(lockDepId, "LFI-FAB", "AED", BigInteger.valueOf(100_000L), "idem-lock-dep-" + suffix, null);
        String mFundConc = objectMapper.readTree(mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-mfc-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"agentId":"%s","holderWalletId":"%s","currency":"AED","perTxCapMinor":10000000,"dailyCapMinor":50000000,"hitlThresholdMinor":50000000,"allowedJourneys":["CB-J1","CB-J2-FUND","CB-J3-SWEEP"],"allowedCounterparties":["LFI-FAB"],"allowedCorridors":["DOMESTIC"],"expiresAt":"%s"}
                                """.formatted(agentId, lockWalletId, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("mandateId").asText();
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets"), "POST",
                        "/api/v1/cbdc/journeys/wallets", holderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j3s-wfc-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"mandateId":"%s","walletId":"%s","lfiCode":"LFI-FAB","linkedDepositAccountId":"%s","tier":"TIER_3","currency":"AED"}
                                """.formatted(mFundConc, lockWalletId, lockDepId)))
                .andExpect(status().isCreated());
        ExecutorService lockPool = Executors.newFixedThreadPool(2);
        for (int round = 0; round < 3; round++) {
            final int r = round;
            CountDownLatch lockReady = new CountDownLatch(2);
            CountDownLatch lockGo = new CountDownLatch(1);
            Future<String> fundFuture = lockPool.submit(() -> {
                lockReady.countDown();
                lockGo.await(5, TimeUnit.SECONDS);
                return journeyService.fundWalletFromDeposit(
                        agentId, mFundConc, lockWalletId, lockDepId, BigInteger.valueOf(100), "AED",
                        "idem-lock-f-" + r + "-" + suffix, null).status();
            });
            Future<String> sweepFuture = lockPool.submit(() -> {
                lockReady.countDown();
                lockGo.await(5, TimeUnit.SECONDS);
                return journeyService.receiveIncomingTransferWithSweep(
                        agentId, lockWalletId, "T-LOCK-S-" + r + "-" + suffix, BigInteger.valueOf(500), "AED", "PEER-L",
                        "idem-lock-s-" + r + "-" + suffix, null).status();
            });
            assertThat(lockReady.await(5, TimeUnit.SECONDS)).isTrue();
            lockGo.countDown();
            assertThat(fundFuture.get(10, TimeUnit.SECONDS)).isEqualTo("COMPLETED");
            assertThat(sweepFuture.get(10, TimeUnit.SECONDS)).isEqualTo("COMPLETED");
        }
        lockPool.shutdownNow();
    }

    @Test
    void shouldExecuteConcurrentReciprocalP2pDeadlockFreeEnforceScopeAndConflictRecovery() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String agentId = "agent-j4p-" + suffix;
        String wA = "wal-j4p-a-" + suffix;
        String wB = "wal-j4p-b-" + suffix;
        String transferScopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.transfer cbdc:wallet.read";
        String transferToken = issueJwt(agentId, CLIENT_EC_KEYPAIR, transferScopes, Instant.now().plusSeconds(300));
        String readOnlyToken = issueJwt(agentId, CLIENT_EC_KEYPAIR, "cbdc:wallet.read", Instant.now().plusSeconds(300));
        String kycToken = issueJwt("kyc-j4p-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:kyc.write", Instant.now().plusSeconds(300));

        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/" + agentId), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/" + agentId, kycToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j4p-kyc-" + suffix)
                        .contentType("application/json")
                        .content("{\"status\":\"PASSED\",\"verificationRef\":\"eid-j4p-1\"}"))
                .andExpect(status().isOk());

        for (String w : List.of(wA, wB)) {
            String mId = objectMapper.readTree(mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                            "/api/v1/cbdc/journeys/mandates", transferToken, CLIENT_EC_KEYPAIR)
                            .header(IDEMPOTENCY_HEADER, "idem-j4p-m-" + w)
                            .contentType("application/json")
                            .content("""
                                    {"agentId":"%s","holderWalletId":"%s","currency":"AED","perTxCapMinor":10000000,"dailyCapMinor":50000000,"hitlThresholdMinor":50000000,"allowedJourneys":["CB-J1","CB-J4-P2P"],"allowedCounterparties":["LFI-FAB"],"allowedCorridors":["DOMESTIC"],"expiresAt":"%s"}
                                    """.formatted(agentId, w, Instant.now().plusSeconds(3600))))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString()).path("mandateId").asText();

            mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets"), "POST",
                            "/api/v1/cbdc/journeys/wallets", transferToken, CLIENT_EC_KEYPAIR)
                            .header(IDEMPOTENCY_HEADER, "idem-j4p-w-" + w)
                            .contentType("application/json")
                            .content("""
                                    {"mandateId":"%s","walletId":"%s","lfiCode":"LFI-FAB","linkedDepositAccountId":null,"tier":"TIER_3","currency":"AED"}
                                    """.formatted(mId, w)))
                    .andExpect(status().isCreated());

            mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + w + "/incoming-transfers"), "POST",
                            "/api/v1/cbdc/journeys/wallets/" + w + "/incoming-transfers", transferToken, CLIENT_EC_KEYPAIR)
                            .header(IDEMPOTENCY_HEADER, "idem-j4p-seed-" + w)
                            .contentType("application/json")
                            .content("""
                                    {"transferId":"T-SEED-%s","amountMinor":50000,"currency":"AED","senderRef":"SEED"}
                                    """.formatted(w)))
                    .andExpect(status().isOk());
        }

        // Scope guard & self-transfer & 404 guards
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/transfer", readOnlyToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j4p-noscope-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","targetWalletId":"%s","amountMinor":1000,"currency":"AED"}
                                """.formatted(wA, wB)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/wallet/" + wA + "/freeze"), "POST",
                        "/api/v1/cbdc/digital-dirham/wallet/" + wA + "/freeze", transferToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j4p-frz-noscope-" + suffix)
                        .contentType("application/json")
                        .content("{\"reason\":\"NO_SCOPE\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/transfer", transferToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j4p-self-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","targetWalletId":"%s","amountMinor":1000,"currency":"AED"}
                                """.formatted(wA, wA)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("self_transfer_not_allowed"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/transfer/MISSING-" + suffix + "/status"), "GET",
                        "/api/v1/cbdc/digital-dirham/transfer/MISSING-" + suffix + "/status", transferToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("transfer_not_found"));

        // Reciprocal concurrent transfers wA -> wB and wB -> wA must finish deadlock-free and conserve total balance (100_000)
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<String> ab = pool.submit(() -> {
            ready.countDown();
            go.await(5, TimeUnit.SECONDS);
            return journeyService.executeP2pTransfer(
                    agentId, wA, wB, BigInteger.valueOf(7_000L), "AED", "T-AB-" + suffix, "idem-ab-" + suffix, null).status();
        });
        Future<String> ba = pool.submit(() -> {
            ready.countDown();
            go.await(5, TimeUnit.SECONDS);
            return journeyService.executeP2pTransfer(
                    agentId, wB, wA, BigInteger.valueOf(3_000L), "AED", "T-BA-" + suffix, "idem-ba-" + suffix, null).status();
        });
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        assertThat(ab.get(10, TimeUnit.SECONDS)).isEqualTo("CONFIRMED");
        assertThat(ba.get(10, TimeUnit.SECONDS)).isEqualTo("CONFIRMED");
        pool.shutdownNow();

        BigInteger balA = walletRepository.findById(wA).orElseThrow().getBalanceMinor();
        BigInteger balB = walletRepository.findById(wB).orElseThrow().getBalanceMinor();
        assertThat(balA).isEqualByComparingTo(BigInteger.valueOf(46_000L));
        assertThat(balB).isEqualByComparingTo(BigInteger.valueOf(54_000L));
        assertThat(balA.add(balB)).isEqualByComparingTo(BigInteger.valueOf(100_000L));

        // Conflicting payload on already processed transferId -> 409 idempotency_conflict
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/transfer", transferToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-j4p-conflict-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","targetWalletId":"%s","amountMinor":999,"currency":"AED","transferId":"T-AB-%s"}
                                """.formatted(wA, wB, suffix)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));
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

    // ---- ELMS #160 P1/P2 review fixes: wallet ownership (JWT sub), Keycloak-style RBAC, scoped outbox/status ----

    private void provisionKycPassed(String subject, String suffix) throws Exception {
        String kycToken = issueJwt("kyc-own-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:kyc.write", Instant.now().plusSeconds(300));
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/" + subject), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/" + subject, kycToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-own-kyc-" + subject)
                        .contentType("application/json")
                        .content("{\"status\":\"PASSED\",\"verificationRef\":\"eid-own-1\"}"))
                .andExpect(status().isOk());
    }

    private void openOwnedWallet(String token, String agentId, String walletId, String tier, String depositId) throws Exception {
        String mId = objectMapper.readTree(mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-own-m-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {"agentId":"%s","holderWalletId":"%s","currency":"AED","perTxCapMinor":10000000,"dailyCapMinor":50000000,"hitlThresholdMinor":50000000,"allowedJourneys":["CB-J1","CB-J4-P2P"],"allowedCounterparties":["LFI-FAB"],"allowedCorridors":["DOMESTIC"],"expiresAt":"%s"}
                                """.formatted(agentId, walletId, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("mandateId").asText();
        String deposit = depositId == null ? "null" : "\"" + depositId + "\"";
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets"), "POST",
                        "/api/v1/cbdc/journeys/wallets", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-own-w-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {"mandateId":"%s","walletId":"%s","lfiCode":"LFI-FAB","linkedDepositAccountId":%s,"tier":"%s","currency":"AED"}
                                """.formatted(mId, walletId, deposit, tier)))
                .andExpect(status().isCreated());
    }

    private void seedIncoming(String token, String walletId, long amountMinor) throws Exception {
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + walletId + "/incoming-transfers"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/incoming-transfers", token, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-own-seed-" + walletId)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"T-SEED-%s","amountMinor":%d,"currency":"AED","senderRef":"SEED"}
                                """.formatted(walletId, amountMinor)))
                .andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions postTransfer(
            String token, String idem, String source, String target, long amountMinor, String transferId) throws Exception {
        String tid = transferId == null ? "" : ",\"transferId\":\"" + transferId.replace("\t", "\\t") + "\"";
        return mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/transfer", token, CLIENT_EC_KEYPAIR)
                .header(IDEMPOTENCY_HEADER, idem)
                .contentType("application/json")
                .content("{\"sourceWalletId\":\"%s\",\"targetWalletId\":\"%s\",\"amountMinor\":%d,\"currency\":\"AED\"%s}"
                        .formatted(source, target, amountMinor, tid)));
    }

    @Test
    void shouldBindP2pTransfersToSourceWalletOwnerAndScopeOutboxAndStatusByKeycloakRoles() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String owner = "agent-own-" + suffix;
        String rogue = "agent-rog-" + suffix;
        String wA = "wal-own-a-" + suffix;
        String wB = "wal-own-b-" + suffix;
        String wR = "wal-own-r-" + suffix;
        String scopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.transfer cbdc:wallet.read";
        String ownerToken = issueJwtWithRoles(owner, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String rogueToken = issueJwtWithRoles(rogue, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String ownerRoleOnlyToken = issueJwtWithRoles(owner, CLIENT_EC_KEYPAIR, "cbdc:wallet.read", List.of("wallet-owner"), null);
        String realmOperatorToken = issueJwtWithRoles("ops-realm-" + suffix, CLIENT_EC_KEYPAIR, "cbdc:journey.read", List.of("cbdc-operator"), null);
        String clientOperatorToken = issueJwtWithRoles("ops-client-" + suffix, CLIENT_EC_KEYPAIR, "cbdc:journey.read", List.of(), List.of("cbdc-operator"));

        provisionKycPassed(owner, suffix);
        provisionKycPassed(rogue, suffix);
        openOwnedWallet(ownerToken, owner, wA, "TIER_3", null);
        openOwnedWallet(ownerToken, owner, wB, "TIER_3", null);
        openOwnedWallet(rogueToken, rogue, wR, "TIER_3", null);
        seedIncoming(ownerToken, wA, 50_000L);

        assertThat(walletRepository.findById(wA).orElseThrow().isOwnedBy(owner)).isTrue();
        assertThat(walletRepository.findById(wR).orElseThrow().isOwnedBy(rogue)).isTrue();

        // P1(a): another user with transfer rights cannot debit a wallet whose id they know
        postTransfer(rogueToken, "idem-own-rogue-" + suffix, wA, wR, 1_000L, "T-ROGUE-" + suffix)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("wallet_ownership_violation"));
        assertThatThrownBy(() -> journeyService.executeP2pTransfer(
                rogue, wA, wR, BigInteger.valueOf(1_000L), "AED", "T-ROGUE-SVC-" + suffix, "idem-own-rogue-svc-" + suffix, null))
                .isInstanceOfSatisfying(CbdcJourneyDeniedException.class, ex -> assertThat(ex.httpStatus()).isEqualTo(403));
        assertThat(walletRepository.findById(wA).orElseThrow().getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(50_000L));
        assertThat(walletRepository.findById(wR).orElseThrow().getBalanceMinor()).isEqualByComparingTo(BigInteger.ZERO);

        // owner succeeds (legacy scope path) and via the Keycloak wallet-owner role alone
        String ownTransfer = "T-OWN-" + suffix;
        postTransfer(ownerToken, "idem-own-ok-" + suffix, wA, wB, 2_000L, ownTransfer)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        postTransfer(ownerRoleOnlyToken, "idem-own-role-" + suffix, wA, wB, 1_000L, "T-OWN-ROLE-" + suffix)
                .andExpect(status().isCreated());
        assertThat(walletRepository.findById(wA).orElseThrow().getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(47_000L));

        // P1(b): outbox reads need the cbdc-operator role
        for (String nonOperator : List.of(ownerToken, rogueToken)) {
            mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox"), "GET",
                            "/api/v1/cbdc/journeys/outbox", nonOperator, CLIENT_EC_KEYPAIR))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("forbidden"));
        }
        for (String operator : List.of(realmOperatorToken, clientOperatorToken)) {
            mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox").param("transferId", ownTransfer), "GET",
                            "/api/v1/cbdc/journeys/outbox", operator, CLIENT_EC_KEYPAIR))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].payload.transferId").value(ownTransfer));
        }

        // transfer status is visible to a party of the transfer or an operator only
        String statusPath = "/api/v1/cbdc/digital-dirham/transfer/" + ownTransfer + "/status";
        mockMvc.perform(withDpop(get(statusPath), "GET", statusPath, rogueToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("transfer_access_denied"));
        for (String allowed : List.of(ownerToken, realmOperatorToken)) {
            mockMvc.perform(withDpop(get(statusPath), "GET", statusPath, allowed, CLIENT_EC_KEYPAIR))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.transferId").value(ownTransfer));
        }
    }

    @Test
    void shouldReportPartialSweepInTransferStatusAndRejectWhitespaceTransferIdBeforeMovingMoney() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String owner = "agent-swp-" + suffix;
        String wS = "wal-swp-s-" + suffix;
        String wT = "wal-swp-t-" + suffix;
        String depositId = "dep-swp-" + suffix;
        String scopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.transfer cbdc:wallet.read cbdc:wallet.fund";
        String ownerToken = issueJwtWithRoles(owner, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);

        provisionKycPassed(owner, suffix);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/deposits"), "POST",
                        "/api/v1/cbdc/journeys/deposits", ownerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-swp-dep-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"depositAccountId":"%s","lfiCode":"LFI-FAB","currency":"AED","initialBalanceMinor":0}
                                """.formatted(depositId)))
                .andExpect(status().isCreated());
        openOwnedWallet(ownerToken, owner, wS, "TIER_3", null);
        openOwnedWallet(ownerToken, owner, wT, "TIER_1", depositId);
        seedIncoming(ownerToken, wS, 50_000L);
        seedIncoming(ownerToken, wT, 45_000L);

        // TIER_1 cap 50_000: 8_000 in -> 5_000 credited, 3_000 swept to the linked deposit
        String sweepTransfer = "T-SWP-" + suffix;
        postTransfer(ownerToken, "idem-swp-ok-" + suffix, wS, wT, 8_000L, sweepTransfer)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.creditedTargetMinor").value(5_000))
                .andExpect(jsonPath("$.sweptToDepositMinor").value(3_000));
        String statusPath = "/api/v1/cbdc/digital-dirham/transfer/" + sweepTransfer + "/status";
        mockMvc.perform(withDpop(get(statusPath), "GET", statusPath, ownerToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amountMinor").value(8_000))
                .andExpect(jsonPath("$.creditedTargetMinor").value(5_000))
                .andExpect(jsonPath("$.sweptToDepositMinor").value(3_000))
                .andExpect(jsonPath("$.sourceBalanceAfterMinor").value(42_000))
                .andExpect(jsonPath("$.targetBalanceAfterMinor").value(50_000));

        // a transferId with internal whitespace is rejected before any money moves
        postTransfer(ownerToken, "idem-swp-ws-" + suffix, wS, wT, 1_000L, "T BAD " + suffix)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_transfer_id"));
        assertThatThrownBy(() -> journeyService.executeP2pTransfer(
                owner, wS, wT, BigInteger.valueOf(1_000L), "AED", " T\tTAB-" + suffix, "idem-swp-tab-" + suffix, null))
                .isInstanceOfSatisfying(CbdcJourneyException.class, ex -> assertThat(ex.code()).isEqualTo("invalid_transfer_id"));
        assertThat(walletRepository.findById(wS).orElseThrow().getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(42_000L));
        assertThat(walletRepository.findById(wT).orElseThrow().getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(50_000L));
        assertThat(depositAccountRepository.findById(depositId).orElseThrow().getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(3_000L));
    }

    private String issueJwtWithRoles(String sub, KeyPair dpopKey, String scope, List<String> realmRoles, List<String> clientRoles) throws Exception {
        Map<String, Object> header = Map.of("alg", "RS256", "typ", "JWT", "kid", KID);
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", sub);
        claims.put("iss", ISSUER);
        claims.put("aud", AUDIENCE);
        claims.put("exp", Instant.now().plusSeconds(300).getEpochSecond());
        claims.put("nbf", Instant.now().minusSeconds(5).getEpochSecond());
        claims.put("scope", scope);
        claims.put("realm_access", Map.of("roles", realmRoles));
        if (clientRoles != null) {
            claims.put("resource_access", Map.of(AUDIENCE, Map.of("roles", clientRoles), "other-client", Map.of("roles", List.of("cbdc-operator-not-here"))));
        }
        claims.put("cnf", Map.of("jkt", ecJkt(dpopKey)));
        String h = b64u(objectMapper.writeValueAsBytes(header));
        String p = b64u(objectMapper.writeValueAsBytes(claims));
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(AS_RSA_KEYPAIR.getPrivate());
        sig.update((h + "." + p).getBytes(StandardCharsets.US_ASCII));
        return h + "." + p + "." + b64u(sig.sign());
    }

    private String issueJwt(String sub, KeyPair dpopKey, String scope, Instant exp) throws Exception {
        return issueJwtWithKycClaim(sub, dpopKey, scope, exp, null);
    }

    private String issueJwtWithKycClaim(String sub, KeyPair dpopKey, String scope, Instant exp, String kycStatus) throws Exception {
        Map<String, Object> header = Map.of("alg", "RS256", "typ", "JWT", "kid", KID);
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", sub);
        claims.put("iss", ISSUER);
        claims.put("aud", AUDIENCE);
        claims.put("exp", exp.getEpochSecond());
        claims.put("nbf", Instant.now().minusSeconds(5).getEpochSecond());
        claims.put("scope", scope);
        if (kycStatus != null) {
            claims.put("kyc_status", kycStatus);
        }
        claims.put("cnf", Map.of("jkt", ecJkt(dpopKey)));

        String h = b64u(objectMapper.writeValueAsBytes(header));
        String p = b64u(objectMapper.writeValueAsBytes(claims));
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(AS_RSA_KEYPAIR.getPrivate());
        sig.update((h + "." + p).getBytes(StandardCharsets.US_ASCII));
        return h + "." + p + "." + b64u(sig.sign());
    }

    private String buildDpopProof(String htm, String htu, String token, KeyPair ecKey, String jti) throws Exception {
        Map<String, Object> jwk = ecPublicJwk(ecKey);
        Map<String, Object> header = Map.of("alg", "ES256", "typ", "dpop+jwt", "jwk", jwk);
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
        Map<String, Object> jwk = ecPublicJwk(ecKey);
        JsonNode node = objectMapper.valueToTree(jwk);
        return com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.computeRfc7638Thumbprint(node);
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
            kpg.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
            return kpg.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static final String RACE_TRACE = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    @Test
    void shouldInsertIncomingTransferRecordOnceAndNeverOverwriteAnExistingTransferId() {
        String transferId = "T-DUP-IN-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        incomingTransferRepository.save(new CbdcIncomingTransfer(transferId, "exec-a", "wal-a", "PEER-A",
                BigInteger.valueOf(1000), BigInteger.valueOf(1000), BigInteger.ZERO, "AED", "COMPLETED",
                "aud-a", RACE_TRACE, "hash-a", "{}", now));

        assertThatThrownBy(() -> incomingTransferRepository.save(new CbdcIncomingTransfer(transferId, "exec-b", "wal-b", "PEER-B",
                BigInteger.valueOf(1000), BigInteger.valueOf(1000), BigInteger.ZERO, "AED", "COMPLETED",
                "aud-b", RACE_TRACE, "hash-b", "{}", now)))
                .isInstanceOf(DataIntegrityViolationException.class);

        CbdcIncomingTransfer stored = incomingTransferRepository.findByTransferId(transferId).orElseThrow();
        assertThat(stored.targetWalletId()).isEqualTo("wal-a");
        assertThat(stored.requestHash()).isEqualTo("hash-a");
    }

    @Test
    void shouldInsertP2pTransferRecordOnceAndNeverOverwriteAnExistingTransferId() {
        String transferId = "T-DUP-P2P-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        p2pTransferRepository.save(new CbdcP2pTransfer(transferId, "exec-a", "wal-sa", "wal-ra", "idem-a-" + transferId,
                BigInteger.valueOf(500), "AED", "COMPLETED", "evt-a", "aud-a", RACE_TRACE, "hash-a", "{}", now));

        assertThatThrownBy(() -> p2pTransferRepository.save(new CbdcP2pTransfer(transferId, "exec-b", "wal-sb", "wal-rb", "idem-b-" + transferId,
                BigInteger.valueOf(500), "AED", "COMPLETED", "evt-b", "aud-b", RACE_TRACE, "hash-b", "{}", now)))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(p2pTransferRepository.findBySenderWalletIdAndIdempotencyKey("wal-sa", "idem-a-" + transferId)).isPresent();
        assertThat(p2pTransferRepository.findBySenderWalletIdAndIdempotencyKey("wal-sb", "idem-b-" + transferId)).isEmpty();
    }

    @Test
    void shouldEnforceWalletDailySpendCapKycVerifiedTierUpgradeAndExplicitReverseWaterfallSweep() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String owner = "agent-t23-" + suffix;
        String rogue = "agent-r23-" + suffix;
        String unverified = "agent-u23-" + suffix;
        String wOwner = "wal-t23-" + suffix;
        String wTarget = "wal-tgt23-" + suffix;
        String wUnverified = "wal-unv23-" + suffix;
        String depOwner = "DEP-T23-" + suffix;

        String ownerScopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.transfer cbdc:wallet.read cbdc:wallet.fund";
        String ownerToken = issueJwtWithRoles(owner, CLIENT_EC_KEYPAIR, ownerScopes, List.of("wallet-owner"), null);
        String rogueToken = issueJwtWithRoles(rogue, CLIENT_EC_KEYPAIR, ownerScopes, List.of("wallet-owner"), null);
        String unverifiedToken = issueJwtWithRoles(unverified, CLIENT_EC_KEYPAIR, ownerScopes, List.of("wallet-owner"), null);
        String kycAdminToken = issueJwtWithRoles("kyc-admin-t23-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:kyc.write", List.of("cbdc-operator"), null);
        String operatorToken = issueJwtWithRoles("ops-t23-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:journey.read", List.of("cbdc-operator"), null);

        provisionKycPassed(owner, suffix);
        provisionKycPassed(rogue, suffix);
        provisionKycPassed(unverified, suffix);

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/deposits"), "POST",
                        "/api/v1/cbdc/journeys/deposits", ownerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dep23-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"depositAccountId":"%s","lfiCode":"LFI-FAB","currency":"AED","initialBalanceMinor":100000}
                                """.formatted(depOwner)))
                .andExpect(status().isCreated());

        openOwnedWallet(ownerToken, owner, wOwner, "TIER_1", depOwner);
        openOwnedWallet(ownerToken, owner, wTarget, "TIER_3", null);
        openOwnedWallet(unverifiedToken, unverified, wUnverified, "TIER_1", null);
        seedIncoming(ownerToken, wOwner, 35_000L);

        // Two P2P transfers of 10,000 (20,000 <= TIER_1 dailyCap 25,000) succeed; third exceeds dailyCap -> 422 daily_limit_exceeded
        postTransfer(ownerToken, "idem-t23-1-" + suffix, wOwner, wTarget, 10_000L, "T23-1-" + suffix)
                .andExpect(status().isCreated());
        postTransfer(ownerToken, "idem-t23-2-" + suffix, wOwner, wTarget, 10_000L, "T23-2-" + suffix)
                .andExpect(status().isCreated());
        postTransfer(ownerToken, "idem-t23-3-" + suffix, wOwner, wTarget, 10_000L, "T23-3-" + suffix)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("daily_limit_exceeded"));
        assertThat(walletRepository.findById(wOwner).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(15_000L));

        // Fail-closed KYC guard on tier upgrade after KYC transitions to FAILED
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/" + unverified), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/" + unverified, kycAdminToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-kyc-fail23-" + suffix)
                        .contentType("application/json")
                        .content("{\"status\":\"FAILED\",\"verificationRef\":\"eid-fail-23\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/wallets/" + wUnverified + "/tier"), "PUT",
                        "/api/v1/cbdc/journeys/wallets/" + wUnverified + "/tier", unverifiedToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-upg-kyc-fail-" + suffix)
                        .contentType("application/json")
                        .content("{\"targetTier\":\"TIER_2\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("kyc_verification_failed"));

        // Non-owner and invalid non-upgrade refuse cleanly
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/wallets/" + wOwner + "/tier"), "PUT",
                        "/api/v1/cbdc/journeys/wallets/" + wOwner + "/tier", rogueToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-upg-rogue-" + suffix)
                        .contentType("application/json")
                        .content("{\"targetTier\":\"TIER_2\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("wallet_ownership_violation"));

        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/wallets/" + wOwner + "/tier"), "PUT",
                        "/api/v1/cbdc/journeys/wallets/" + wOwner + "/tier", ownerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-upg-same-" + suffix)
                        .contentType("application/json")
                        .content("{\"targetTier\":\"TIER_1\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("invalid_tier_transition"));

        // Valid upgrade TIER_1 -> TIER_2 + idempotent replay + outbox emission
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/wallets/" + wOwner + "/tier"), "PUT",
                        "/api/v1/cbdc/journeys/wallets/" + wOwner + "/tier", ownerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-upg-ok-" + suffix)
                        .contentType("application/json")
                        .content("{\"targetTier\":\"TIER_2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.walletId").value(wOwner))
                .andExpect(jsonPath("$.previousTier").value("TIER_1"))
                .andExpect(jsonPath("$.tier").value("TIER_2"))
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/wallets/" + wOwner + "/tier"), "PUT",
                        "/api/v1/cbdc/journeys/wallets/" + wOwner + "/tier", ownerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-upg-ok-" + suffix)
                        .contentType("application/json")
                        .content("{\"targetTier\":\"TIER_2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.wallet.tier-upgraded.v1"), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.wallet.tier-upgraded.v1", operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.payload.walletId=='" + wOwner + "' && @.payload.targetTier=='TIER_2')]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.journey.audit.v1"), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.journey.audit.v1", operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.payload.walletId=='" + wOwner + "' && @.payload.journeyCode=='CB-J1' && @.payload.decision=='APPROVED' && @.payload.reason=~/.*upgraded.*/)]").isNotEmpty());

        // Different payload with same Idempotency-Key -> 409 idempotency_conflict
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/wallets/" + wOwner + "/tier"), "PUT",
                        "/api/v1/cbdc/journeys/wallets/" + wOwner + "/tier", ownerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-upg-ok-" + suffix)
                        .contentType("application/json")
                        .content("{\"targetTier\":\"TIER_3\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        // Under TIER_2 (dailyCap 150,000), cumulative spend 30,000 now succeeds (remaining balance 5,000)
        postTransfer(ownerToken, "idem-t23-4-" + suffix, wOwner, wTarget, 10_000L, "T23-4-" + suffix)
                .andExpect(status().isCreated());
        assertThat(walletRepository.findById(wOwner).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(5_000L));

        // Negative retainCapMinor fails Bean Validation (400) matching OpenAPI minimum: 0
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + wOwner + "/sweep"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + wOwner + "/sweep", ownerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-swp-neg-" + suffix)
                        .contentType("application/json")
                        .content("{\"retainCapMinor\":-1}"))
                .andExpect(status().isBadRequest());

        // Explicit reverse-waterfall sweep leaving 2,000 minor sweeps 3,000 minor back 1:1 to depOwner (replay safe)
        String sweepResp = mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + wOwner + "/sweep"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + wOwner + "/sweep", ownerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-swp23-" + suffix)
                        .contentType("application/json")
                        .content("{\"retainCapMinor\":2000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.walletId").value(wOwner))
                .andExpect(jsonPath("$.depositAccountId").value(depOwner))
                .andExpect(jsonPath("$.sweptToDepositMinor").value(3000))
                .andExpect(jsonPath("$.walletBalanceMinor").value(2000))
                .andExpect(jsonPath("$.depositBalanceAfterMinor").value(103000))
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andReturn().getResponse().getContentAsString();
        String sweepExecId = objectMapper.readTree(sweepResp).path("executionId").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + wOwner + "/sweep"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + wOwner + "/sweep", ownerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-swp23-" + suffix)
                        .contentType("application/json")
                        .content("{\"retainCapMinor\":2000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + wOwner + "/sweep"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + wOwner + "/sweep", ownerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-swp23-" + suffix)
                        .contentType("application/json")
                        .content("{\"retainCapMinor\":1000}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.transfer.swept.v1&transferId=" + sweepExecId), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.transfer.swept.v1&transferId=" + sweepExecId, operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].payload.journeyCode").value("CB-J3-SWEEP"))
                .andExpect(jsonPath("$[0].payload.executionId").value(sweepExecId))
                .andExpect(jsonPath("$[0].payload.transferId").value(sweepExecId))
                .andExpect(jsonPath("$[0].payload.linkedDepositAccountId").value(depOwner))
                .andExpect(jsonPath("$[0].payload.receivedMinor").value("0"))
                .andExpect(jsonPath("$[0].payload.creditedWalletMinor").value("0"))
                .andExpect(jsonPath("$[0].payload.sweptToDepositMinor").value("3000"))
                .andExpect(jsonPath("$[0].payload.walletBalanceAfterMinor").value("2000"))
                .andExpect(jsonPath("$[0].payload.depositBalanceAfterMinor").value("103000"))
                .andExpect(jsonPath("$[0].payload.depositAccountId").doesNotExist())
                .andExpect(jsonPath("$[0].payload.retainCapMinor").doesNotExist());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wOwner + "/sweep-ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wOwner + "/sweep-ledger", ownerToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='SWEEP_WALLET_DEBIT')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.entryType=='SWEEP_DEPOSIT_CREDIT')]").isNotEmpty());
    }

    @Test
    void shouldIssueAndSettleUnifiedOnlineAndInStoreMerchantQrPaymentsIdempotently() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String consumer = "agent-c24-" + suffix;
        String merchant = "agent-m24-" + suffix;
        String wConsumer = "wal-c24-" + suffix;
        String wMerchant = "wal-m24-" + suffix;

        String scopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.transfer cbdc:wallet.read cbdc:merchant.qr";
        String consumerToken = issueJwtWithRoles(consumer, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String merchantToken = issueJwtWithRoles(merchant, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String readOnlyToken = issueJwtWithRoles("reader-c24-" + suffix, CLIENT_EC_KEYPAIR, "cbdc:wallet.read", List.of("wallet-owner"), null);
        String operatorToken = issueJwtWithRoles("ops-c24-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:journey.read", List.of("cbdc-operator"), null);

        provisionKycPassed(consumer, suffix);
        provisionKycPassed(merchant, suffix);
        openOwnedWallet(consumerToken, consumer, wConsumer, "TIER_2", null);
        openOwnedWallet(merchantToken, merchant, wMerchant, "TIER_3", null);
        seedIncoming(consumerToken, wConsumer, 80_000L);

        // Scope guard on merchant QR issuance
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr", readOnlyToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qr-noscope-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"merchantWalletId":"%s","merchantId":"MERCH-%s","channel":"IN_STORE","qrType":"DYNAMIC","amountMinor":15000,"currency":"AED","ttlSeconds":300}
                                """.formatted(wMerchant, suffix)))
                .andExpect(status().isForbidden());

        // 1. Issue DYNAMIC IN_STORE unified merchant QR (15,000 minor)
        String dynJson = mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr", merchantToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qr-dyn-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"merchantWalletId":"%s","merchantId":"MERCH-%s","channel":"IN_STORE","qrType":"DYNAMIC","amountMinor":15000,"currency":"AED","ttlSeconds":300}
                                """.formatted(wMerchant, suffix)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel").value("IN_STORE"))
                .andExpect(jsonPath("$.qrType").value("DYNAMIC"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.qrPayload").isNotEmpty())
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andReturn().getResponse().getContentAsString();
        String dynQrId = objectMapper.readTree(dynJson).path("qrId").asText();
        String dynPayload = objectMapper.readTree(dynJson).path("qrPayload").asText();

        // Settle IN_STORE DYNAMIC QR as consumer + replay safety + single-use 409 check
        String payResp = mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr/pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/pay", consumerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qrpay-dyn-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","qrPayload":"%s","currency":"AED","transferId":"MQR-DYN-%s"}
                                """.formatted(wConsumer, dynPayload, suffix)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.qrId").value(dynQrId))
                .andExpect(jsonPath("$.channel").value("IN_STORE"))
                .andExpect(jsonPath("$.qrType").value("DYNAMIC"))
                .andExpect(jsonPath("$.amountMinor").value(15000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.consumerBalanceAfterMinor").value(65000))
                .andExpect(jsonPath("$.merchantBalanceAfterMinor").value(15000))
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andReturn().getResponse().getContentAsString();
        String dynPaymentId = objectMapper.readTree(payResp).path("paymentId").asText();
        assertThat(dynPaymentId).isEqualTo("MQR-DYN-" + suffix);

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr/pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/pay", consumerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qrpay-dyn-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","qrPayload":"%s","currency":"AED","transferId":"MQR-DYN-%s"}
                                """.formatted(wConsumer, dynPayload, suffix)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true))
                .andExpect(jsonPath("$.merchantBalanceAfterMinor").value(15000));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr/pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/pay", consumerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qrpay-dyn2-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","qrPayload":"%s","currency":"AED","transferId":"MQR-DYN2-%s"}
                                """.formatted(wConsumer, dynPayload, suffix)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("qr_already_settled"));

        // GET /merchant-qr/{qrId} reflects SETTLED status
        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/merchant-qr/" + dynQrId), "GET",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/" + dynQrId, merchantToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SETTLED"));

        // 2. Issue STATIC ONLINE unified merchant QR and pay twice (8,000 + 7,000)
        String staticJson = mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr", merchantToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qr-stat-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"merchantWalletId":"%s","merchantId":"ECOM-%s","channel":"ONLINE","qrType":"STATIC","currency":"AED","ttlSeconds":600}
                                """.formatted(wMerchant, suffix)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel").value("ONLINE"))
                .andExpect(jsonPath("$.qrType").value("STATIC"))
                .andReturn().getResponse().getContentAsString();
        String staticPayload = objectMapper.readTree(staticJson).path("qrPayload").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr/pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/pay", consumerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qrpay-onl1-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","qrPayload":"%s","amountMinor":8000,"currency":"AED","transferId":"MQR-ONL1-%s"}
                                """.formatted(wConsumer, staticPayload, suffix)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel").value("ONLINE"))
                .andExpect(jsonPath("$.merchantBalanceAfterMinor").value(23000));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr/pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/pay", consumerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qrpay-onl2-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","qrPayload":"%s","amountMinor":7000,"currency":"AED","transferId":"MQR-ONL2-%s"}
                                """.formatted(wConsumer, staticPayload, suffix)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel").value("ONLINE"))
                .andExpect(jsonPath("$.consumerBalanceAfterMinor").value(50000))
                .andExpect(jsonPath("$.merchantBalanceAfterMinor").value(30000));

        // Verify MerchantPaymentSettled CloudEvent outbox emitted on cbdc.merchant.payment.settled.v1
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.merchant.payment.settled.v1"), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.merchant.payment.settled.v1", operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.payload.eventName=='MerchantPaymentSettled' && @.payload.channel=='ONLINE' && @.payload.merchantWalletId=='" + wMerchant + "')]").isNotEmpty());

        // Tampered QR payload fails closed with 400 invalid_qr_payload
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr/pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/pay", consumerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qrpay-tamp-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","qrPayload":"%s","amountMinor":1000,"currency":"AED","transferId":"MQR-TAMP-%s"}
                                """.formatted(wConsumer, staticPayload.replace("ECOM-", "EVIL-"), suffix)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_qr_payload"));

        // Non-owner ownership violation (403), unknown QR (404), currency mismatch (422), self-transfer denial + audit (422)
        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/merchant-qr/" + dynQrId), "GET",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/" + dynQrId, consumerToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("wallet_ownership_violation"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/merchant-qr/MQR-MISSING-" + suffix), "GET",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/MQR-MISSING-" + suffix, operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("qr_not_found"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr/pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/pay", consumerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qrpay-curr-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","qrPayload":"%s","amountMinor":1000,"currency":"USD","transferId":"MQR-CUR-%s"}
                                """.formatted(wConsumer, staticPayload, suffix)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("currency_mismatch"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/merchant-qr/pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/merchant-qr/pay", merchantToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-qrpay-self-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","qrPayload":"%s","amountMinor":1000,"currency":"AED","transferId":"MQR-SELF-%s"}
                                """.formatted(wMerchant, staticPayload, suffix)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("self_transfer_not_allowed"));

        // Verify ledger conservation and CB-05 audit trail (both APPROVED & DENIED persisted)
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wConsumer + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wConsumer + "/ledger", consumerToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='MERCHANT_QR_DEBIT')]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wMerchant + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wMerchant + "/ledger", merchantToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='MERCHANT_QR_CREDIT')]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/audit"), "GET",
                        "/api/v1/cbdc/journeys/audit", consumerToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.journeyCode=='CB-05' && @.decision=='APPROVED' && @.walletId=='" + wConsumer + "')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.journeyCode=='CB-05' && @.decision=='DENIED' && @.walletId=='" + wMerchant + "')]").isNotEmpty());
    }

    @Test
    void shouldProvisionOfflineBalanceReconcileSignedVoucherAndFreezeOnDoubleSpend() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String payer = "agent-off-p-" + suffix;
        String payee = "agent-off-r-" + suffix;
        String wPayer = "wal-off-p-" + suffix;
        String wPayee = "wal-off-r-" + suffix;

        String scopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.transfer cbdc:wallet.read cbdc:offline.sync";
        String payerToken = issueJwtWithRoles(payer, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String payeeToken = issueJwtWithRoles(payee, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String operatorToken = issueJwtWithRoles("ops-off-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:journey.read", List.of("cbdc-operator"), null);

        provisionKycPassed(payer, suffix);
        provisionKycPassed(payee, suffix);
        openOwnedWallet(payerToken, payer, wPayer, "TIER_1", null);
        openOwnedWallet(payeeToken, payee, wPayee, "TIER_2", null);
        seedIncoming(payerToken, wPayer, 4_000L);

        var kpg = java.security.KeyPairGenerator.getInstance("EC");
        kpg.initialize(256);
        var deviceKp = kpg.generateKeyPair();
        String pubB64 = Base64.getEncoder().encodeToString(deviceKp.getPublic().getEncoded());
        String deviceId = "DEV-" + suffix;

        // 1. Bind hardware/SIM offline device key
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/offline/devices"), "POST",
                        "/api/v1/cbdc/digital-dirham/offline/devices", payerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-offdev-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","deviceId":"%s","publicKeyBase64":"%s"}
                                """.formatted(wPayer, deviceId, pubB64)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deviceId").value(deviceId));

        // 2. Provision 3,000 minor into offline pocket (within TIER_1 offlineCap), reject 422 if exceeding offline cap
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/offline/provision"), "POST",
                        "/api/v1/cbdc/digital-dirham/offline/provision", payerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-offprov-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","amountMinor":3000,"currency":"AED"}
                                """.formatted(wPayer)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.onlineBalanceAfterMinor").value(1000))
                .andExpect(jsonPath("$.offlineBalanceAfterMinor").value(3000));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/offline/provision"), "POST",
                        "/api/v1/cbdc/digital-dirham/offline/provision", payerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-offprov-cap-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","amountMinor":50000,"currency":"AED"}
                                """.formatted(wPayer)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("offline_cap_exceeded"));

        // 3. Reconcile signed offline voucher (nonce=1, amount=1,200 minor) + idempotent replay
        String issuedAt = Instant.now().toString();
        String canonical = com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineVoucher.canonicalSigningPayload(
                "VCH-" + suffix, wPayer, wPayee, deviceId, 1L, BigInteger.valueOf(1_200L), "AED", "GENESIS", Instant.parse(issuedAt));
        var sig = java.security.Signature.getInstance("SHA256withECDSA");
        sig.initSign(deviceKp.getPrivate());
        sig.update(canonical.getBytes(StandardCharsets.UTF_8));
        String signatureB64 = Base64.getEncoder().encodeToString(sig.sign());

        String recBody = """
                {"voucherId":"VCH-%s","payerWalletId":"%s","payeeWalletId":"%s","deviceId":"%s","counterNonce":1,"amountMinor":1200,"currency":"AED","prevVoucherHash":"GENESIS","signatureBase64":"%s","issuedAt":"%s"}
                """.formatted(suffix, wPayer, wPayee, deviceId, signatureB64, issuedAt);

        // Bad ECDSA signature fails closed with 400 invalid_offline_signature before any state mutation
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/offline/reconcile"), "POST",
                        "/api/v1/cbdc/digital-dirham/offline/reconcile", payerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-offrec-bad-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"voucherId":"VCH-BAD-%s","payerWalletId":"%s","payeeWalletId":"%s","deviceId":"%s","counterNonce":1,"amountMinor":1000,"currency":"AED","prevVoucherHash":"GENESIS","signatureBase64":"AAAA","issuedAt":"%s"}
                                """.formatted(suffix, wPayer, wPayee, deviceId, issuedAt)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_offline_signature"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/offline/reconcile"), "POST",
                        "/api/v1/cbdc/digital-dirham/offline/reconcile", payerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-offrec1-" + suffix)
                        .contentType("application/json")
                        .content(recBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RECONCILED"))
                .andExpect(jsonPath("$.payerOfflineBalanceAfterMinor").value(1800))
                .andExpect(jsonPath("$.payeeBalanceAfterMinor").value(1200));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/offline/reconcile"), "POST",
                        "/api/v1/cbdc/digital-dirham/offline/reconcile", payerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-offrec1-" + suffix)
                        .contentType("application/json")
                        .content(recBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // 4. Re-submitting same nonce/voucher with new Idempotency-Key triggers 409 double-spend + auto-freeze
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/offline/reconcile"), "POST",
                        "/api/v1/cbdc/digital-dirham/offline/reconcile", payerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-offrec-dbl-" + suffix)
                        .contentType("application/json")
                        .content(recBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("offline_double_spend_detected"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wPayer), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wPayer, payerToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.frozen").value(true));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wPayer + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wPayer + "/ledger", payerToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='OFFLINE_PROVISION_DEBIT')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.entryType=='OFFLINE_RECONCILE_DEBIT' && @.amountMinor==1200 && @.balanceAfterMinor==1800)]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wPayee + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wPayee + "/ledger", payeeToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='OFFLINE_RECONCILE_CREDIT')]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/audit"), "GET",
                        "/api/v1/cbdc/journeys/audit", payerToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.journeyCode=='CB-06' && @.decision=='APPROVED' && @.walletId=='" + wPayer + "')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.journeyCode=='CB-06' && @.decision=='FROZEN' && @.walletId=='" + wPayer + "')]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.offline.synced.v1"), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.offline.synced.v1", operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.payload.eventName=='OfflineTxSynced' && @.payload.payerWalletId=='" + wPayer + "')]").isNotEmpty());
    }

    @Test
    void shouldLockReleaseRefundProgrammableEscrowVoucherAndDisburseG2pPayrollIdempotently() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String gov = "agent-gov26-" + suffix;
        String ben1 = "agent-b126-" + suffix;
        String ben2 = "agent-b226-" + suffix;
        String wGov = "wal-gov26-" + suffix;
        String wBen1 = "wal-b126-" + suffix;
        String wBen2 = "wal-b226-" + suffix;

        String scopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.fund cbdc:wallet.transfer cbdc:wallet.read cbdc:programmable.write cbdc:g2p.disburse";
        String govToken = issueJwtWithRoles(gov, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String ben1Token = issueJwtWithRoles(ben1, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String ben2Token = issueJwtWithRoles(ben2, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String operatorToken = issueJwtWithRoles("ops-pg26-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:journey.read", List.of("cbdc-operator"), null);

        provisionKycPassed(gov, suffix);
        provisionKycPassed(ben1, suffix);
        provisionKycPassed(ben2, suffix);
        openOwnedWallet(govToken, gov, wGov, "TIER_3", null);
        openOwnedWallet(ben1Token, ben1, wBen1, "TIER_2", null);
        openOwnedWallet(ben2Token, ben2, wBen2, "TIER_2", null);
        seedIncoming(govToken, wGov, 100_000L);

        // 1. CB-07: Lock PREPAID_VOUCHER escrow (5,000 minor restricted to EDUCATION)
        String lockJson = mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-lock1-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","beneficiaryWalletId":"%s","programKind":"PREPAID_VOUCHER","conditionType":"DELIVERY_ORACLE","allowedMerchantCategory":"EDUCATION","amountMinor":5000,"currency":"AED","ttlSeconds":600}
                                """.formatted(wGov, wBen1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("LOCKED"))
                .andExpect(jsonPath("$.sourceBalanceAfterMinor").value(95000))
                .andReturn().getResponse().getContentAsString();
        String escrowId = objectMapper.readTree(lockJson).path("escrowId").asText();

        // Oracle condition false -> 422, wrong category -> 422
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-relbad1-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"conditionMet":false,"merchantCategory":"EDUCATION"}
                                """))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("escrow_condition_not_met"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-relbad2-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"conditionMet":true,"merchantCategory":"LUXURY"}
                                """))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("voucher_category_mismatch"));

        // Release when conditionMet=true & EDUCATION -> RELEASED + idempotent 200 OK replay + 409 on new key
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-relok-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"conditionMet":true,"merchantCategory":"EDUCATION"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RELEASED"))
                .andExpect(jsonPath("$.beneficiaryBalanceAfterMinor").value(5000))
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-relok-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"conditionMet":true,"merchantCategory":"EDUCATION"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // Lock a second escrow and refund it back to wGov (95000 -> 92000 -> 95000)
        String lock2Json = mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-lock2-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","beneficiaryWalletId":"%s","programKind":"ESCROW","conditionType":"MILESTONE","amountMinor":3000,"currency":"AED","ttlSeconds":600}
                                """.formatted(wGov, wBen2)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String escrow2Id = objectMapper.readTree(lock2Json).path("escrowId").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrow2Id + "/refund"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrow2Id + "/refund", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-ref2-" + suffix))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.sourceBalanceAfterMinor").value(95000));

        // 2. CB-08: Bulk G2P / payroll disbursement (4,000 -> wBen1, 6,000 -> wBen2) + idempotent replay
        String g2pBody = """
                {"sourceWalletId":"%s","batchId":"PAYROLL-%s","programType":"SALARY","currency":"AED","allocations":[{"recipientWalletId":"%s","amountMinor":4000},{"recipientWalletId":"%s","amountMinor":6000}]}
                """.formatted(wGov, suffix, wBen1, wBen2);

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/g2p/disburse"), "POST",
                        "/api/v1/cbdc/digital-dirham/g2p/disburse", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-g2p-" + suffix)
                        .contentType("application/json")
                        .content(g2pBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.batchId").value("PAYROLL-" + suffix))
                .andExpect(jsonPath("$.recipientCount").value(2))
                .andExpect(jsonPath("$.totalDisbursedMinor").value(10000))
                .andExpect(jsonPath("$.sourceBalanceAfterMinor").value(85000))
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/g2p/disburse"), "POST",
                        "/api/v1/cbdc/digital-dirham/g2p/disburse", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-g2p-" + suffix)
                        .contentType("application/json")
                        .content(g2pBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wBen1), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wBen1, ben1Token, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceMinor").value(9000));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.conditional.payment.released.v1"), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.conditional.payment.released.v1", operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.payload.eventName=='ConditionalPaymentReleased' && @.payload.escrowId=='" + escrowId + "')]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.g2p.disbursed.v1"), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.g2p.disbursed.v1", operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.payload.eventName=='G2PDisbursed' && @.payload.batchId=='PAYROLL-" + suffix + "')]").isNotEmpty());

        // Second release on settled escrow fails closed with 409 escrow_already_settled
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-rel2-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"conditionMet":true,"merchantCategory":"EDUCATION"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("escrow_already_settled"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wGov + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wGov + "/ledger", govToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='ESCROW_LOCK_DEBIT')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.entryType=='ESCROW_REFUND_CREDIT')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.entryType=='G2P_PAYROLL_DEBIT')]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wBen1 + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wBen1 + "/ledger", ben1Token, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='ESCROW_RELEASE_CREDIT')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.entryType=='G2P_PAYROLL_CREDIT')]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/audit"), "GET",
                        "/api/v1/cbdc/journeys/audit", govToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.journeyCode=='CB-07' && @.decision=='APPROVED' && @.walletId=='" + wGov + "')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.journeyCode=='CB-07' && @.decision=='DENIED' && @.walletId=='" + wGov + "')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.journeyCode=='CB-08' && @.decision=='APPROVED' && @.walletId=='" + wGov + "')]").isNotEmpty());

        // Missing conditionMet rejected as 400 Bad Request (OpenAPI required alignment)
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows/" + escrowId + "/release", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-missingcond-" + suffix)
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());

        // G2P atomicity: if recipient #2 exceeds holding limit without linked deposit, entire batch rejects 422 and zero funds move
        String uTier1 = "agent-t1-" + suffix;
        String wTier1Unlinked = "wal-t1-" + suffix;
        String t1Token = issueJwtWithRoles(uTier1, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        provisionKycPassed(uTier1, suffix);
        openOwnedWallet(t1Token, uTier1, wTier1Unlinked, "TIER_1", null);
        seedIncoming(t1Token, wTier1Unlinked, 49_500L);

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/g2p/disburse"), "POST",
                        "/api/v1/cbdc/digital-dirham/g2p/disburse", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-g2p-fail-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","batchId":"PAYFAIL-%s","programType":"SUBSIDY","currency":"AED","allocations":[{"recipientWalletId":"%s","amountMinor":1000},{"recipientWalletId":"%s","amountMinor":2000}]}
                                """.formatted(wGov, suffix, wBen1, wTier1Unlinked)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("no_linked_deposit_account"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wGov), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wGov, govToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceMinor").value(85000));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wBen1), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wBen1, ben1Token, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceMinor").value(9000));

        // Refund escrow reverse-waterfall sweep writes SWEEP_DEPOSIT_CREDIT to sweep-ledger (TIER_1 maxHolding=50000)
        String govDep = "dep-gov-" + suffix;
        String wGovLinked = "wal-govlnk-" + suffix;
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/deposits"), "POST",
                        "/api/v1/cbdc/journeys/deposits", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-depgov-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"depositAccountId":"%s","lfiCode":"LFI-FAB","currency":"AED","initialBalanceMinor":100000}
                                """.formatted(govDep)))
                .andExpect(status().isCreated());
        openOwnedWallet(govToken, gov, wGovLinked, "TIER_1", govDep);
        seedIncoming(govToken, wGovLinked, 48_000L);
        String escSweptJson = mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-swp1-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"sourceWalletId":"%s","beneficiaryWalletId":"%s","programKind":"ESCROW","conditionType":"MILESTONE","amountMinor":5000,"currency":"AED","ttlSeconds":600}
                                """.formatted(wGovLinked, wBen2)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String escSweptId = objectMapper.readTree(escSweptJson).path("escrowId").asText();
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + wGovLinked + "/incoming-transfers"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + wGovLinked + "/incoming-transfers", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-own-topup-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"T-TOPUP-%s","amountMinor":7000,"currency":"AED","senderRef":"TOPUP"}
                                """.formatted(suffix)))
                .andExpect(status().isOk());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/programmable/escrows/" + escSweptId + "/refund"), "POST",
                        "/api/v1/cbdc/digital-dirham/programmable/escrows/" + escSweptId + "/refund", govToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-esc-swpref-" + suffix))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sweptToDepositMinor").value(5000));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wGovLinked + "/sweep-ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wGovLinked + "/sweep-ledger", govToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='SWEEP_DEPOSIT_CREDIT' && @.transferId=='" + escSweptId + "')]").isNotEmpty());
    }

    @Test
    void shouldIssueMbridgeFxQuoteAndSettleAtomicCrossBorderPvpIdempotently() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String corp = "agent-mb27-" + suffix;
        String wCorp = "wal-mb27-" + suffix;
        String scopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.transfer cbdc:wallet.read cbdc:crossborder.pvp";
        String corpToken = issueJwtWithRoles(corp, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String operatorToken = issueJwtWithRoles("ops-mb27-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:journey.read", List.of("cbdc-operator"), null);

        provisionKycPassed(corp, suffix);
        openOwnedWallet(corpToken, corp, wCorp, "TIER_3", null);
        seedIncoming(corpToken, wCorp, 100_000L);

        String quoteJson = mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/mbridge/fx-quotes"), "POST",
                        "/api/v1/cbdc/digital-dirham/mbridge/fx-quotes", corpToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-fxq-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","corridor":"UAE-HK","sourceCurrency":"AED","targetCurrency":"HKD","sourceAmountMinor":10000,"ttlSeconds":120}
                                """.formatted(wCorp)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.targetCurrency").value("HKD"))
                .andExpect(jsonPath("$.targetAmountMinor").isNumber())
                .andReturn().getResponse().getContentAsString();
        String quoteId = objectMapper.readTree(quoteJson).path("quoteId").asText();

        String pvpBody = """
                {"quoteId":"%s","sourceWalletId":"%s","targetParticipantId":"PART-HKMA-01","sanctionsHit":false}
                """.formatted(quoteId, wCorp);

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/mbridge/pvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/mbridge/pvp/settle", corpToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-pvp1-" + suffix)
                        .contentType("application/json")
                        .content(pvpBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andExpect(jsonPath("$.aedLegDebitedMinor").value(10000))
                .andExpect(jsonPath("$.targetCurrency").value("HKD"))
                .andExpect(jsonPath("$.mbridgeTxRef").isNotEmpty())
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/mbridge/pvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/mbridge/pvp/settle", corpToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-pvp1-" + suffix)
                        .contentType("application/json")
                        .content(pvpBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/mbridge/pvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/mbridge/pvp/settle", corpToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-pvp2-" + suffix)
                        .contentType("application/json")
                        .content(pvpBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("fx_quote_already_settled"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.crossborder.settled.v1"), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.crossborder.settled.v1", operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.payload.eventName=='CrossBorderSettled' && @.payload.quoteId=='" + quoteId + "')]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wCorp + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wCorp + "/ledger", corpToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='MBRIDGE_PVP_DEBIT')]").isNotEmpty());

        String sancQuoteJson = mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/mbridge/fx-quotes"), "POST",
                        "/api/v1/cbdc/digital-dirham/mbridge/fx-quotes", corpToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-fxq2-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","corridor":"UAE-SA","sourceCurrency":"AED","targetCurrency":"SAR","sourceAmountMinor":5000,"ttlSeconds":60}
                                """.formatted(wCorp)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String sancQuoteId = objectMapper.readTree(sancQuoteJson).path("quoteId").asText();

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/mbridge/pvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/mbridge/pvp/settle", corpToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-sanc-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"quoteId":"%s","sourceWalletId":"%s","targetParticipantId":"PART-SA-WATCH","sanctionsHit":false}
                                """.formatted(sancQuoteId, wCorp)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("sanctions_hit_wallet_frozen"));

        String rogueCorpToken = issueJwtWithRoles("rogue-mb27-" + suffix, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/mbridge/pvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/mbridge/pvp/settle", rogueCorpToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-pvp1-" + suffix)
                        .contentType("application/json")
                        .content(pvpBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("wallet_ownership_violation"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wCorp + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wCorp + "/ledger", corpToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='MBRIDGE_PVP_DEBIT')]").value(org.hamcrest.Matchers.hasSize(1)));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.wallet.freeze.audited.v1"), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.wallet.freeze.audited.v1", operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.payload.walletId=='" + wCorp + "' && @.payload.decision=='FREEZE')]").isNotEmpty());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/mbridge/pvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/mbridge/pvp/settle", corpToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-after-freeze-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"quoteId":"%s","sourceWalletId":"%s","targetParticipantId":"PART-SA-OK","sanctionsHit":false}
                                """.formatted(sancQuoteId, wCorp)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("wallet_frozen"));
    }

    @Test
    void shouldConvertCbdcToTokenisedDepositAndRedeemIdempotently() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String holder = "agent-tok-" + suffix;
        String walletId = "wal-tok-" + suffix;
        String scopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.fund cbdc:wallet.credit cbdc:wallet.read cbdc:tokenised.deposit";
        String userToken = issueJwtWithRoles(holder, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String operatorToken = issueJwtWithRoles("ops-tok-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:journey.read", List.of("cbdc-operator"), null);

        provisionKycPassed(holder, suffix);
        openOwnedWallet(userToken, holder, walletId, "TIER_3", null);
        seedIncoming(userToken, walletId, 100_000L);

        String mintBody = """
                {"walletId":"%s","issuerBankCode":"FAB-TOK","direction":"MINT_TOKENISED_DEPOSIT","currency":"AED","amountMinor":40000}
                """.formatted(walletId);

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tokenised-deposits/convert"), "POST",
                        "/api/v1/cbdc/digital-dirham/tokenised-deposits/convert", userToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tok-mint-" + suffix)
                        .contentType("application/json")
                        .content(mintBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.direction").value("MINT_TOKENISED_DEPOSIT"))
                .andExpect(jsonPath("$.cbdcBalanceAfterMinor").value(60000))
                .andExpect(jsonPath("$.tokenisedBalanceAfterMinor").value(40000))
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tokenised-deposits/convert"), "POST",
                        "/api/v1/cbdc/digital-dirham/tokenised-deposits/convert", userToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tok-mint-" + suffix)
                        .contentType("application/json")
                        .content(mintBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        String redeemBody = """
                {"walletId":"%s","issuerBankCode":"FAB-TOK","direction":"REDEEM_TO_CBDC","currency":"AED","amountMinor":15000}
                """.formatted(walletId);

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tokenised-deposits/convert"), "POST",
                        "/api/v1/cbdc/digital-dirham/tokenised-deposits/convert", userToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tok-red-" + suffix)
                        .contentType("application/json")
                        .content(redeemBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.direction").value("REDEEM_TO_CBDC"))
                .andExpect(jsonPath("$.cbdcBalanceAfterMinor").value(75000))
                .andExpect(jsonPath("$.tokenisedBalanceAfterMinor").value(25000));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tokenised-deposits/convert"), "POST",
                        "/api/v1/cbdc/digital-dirham/tokenised-deposits/convert", userToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tok-over-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","issuerBankCode":"FAB-TOK","direction":"REDEEM_TO_CBDC","currency":"AED","amountMinor":30000}
                                """.formatted(walletId)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("insufficient_tokenised_deposit_balance"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.tokenised.deposit.minted.v1"), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.tokenised.deposit.minted.v1", operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.payload.eventName=='TokenisedDepositMinted' && @.payload.walletId=='" + walletId + "')]").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + walletId + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + walletId + "/ledger", userToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='TOK_DEP_MINT_DEBIT')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.entryType=='TOK_DEP_REDEEM_CREDIT')]").isNotEmpty());

        String rogueToken = issueJwtWithRoles("rogue-tok-" + suffix, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tokenised-deposits/convert"), "POST",
                        "/api/v1/cbdc/digital-dirham/tokenised-deposits/convert", rogueToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tok-mint-" + suffix)
                        .contentType("application/json")
                        .content(mintBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("wallet_ownership_violation"));

        String readOnlyToken = issueJwtWithRoles(holder, CLIENT_EC_KEYPAIR, "cbdc:wallet.read", List.of("wallet-owner"), null);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tokenised-deposits/convert"), "POST",
                        "/api/v1/cbdc/digital-dirham/tokenised-deposits/convert", readOnlyToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tok-unauth-" + suffix)
                        .contentType("application/json")
                        .content(mintBody))
                .andExpect(status().isForbidden());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tokenised-deposits/convert"), "POST",
                        "/api/v1/cbdc/digital-dirham/tokenised-deposits/convert", userToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tok-mint-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","issuerBankCode":"FAB-TOK","direction":"MINT_TOKENISED_DEPOSIT","currency":"AED","amountMinor":41000}
                                """.formatted(walletId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        String tokDep = "dep-tokswp-" + suffix;
        String wTokSwp = "wal-tokswp-" + suffix;
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/deposits"), "POST",
                        "/api/v1/cbdc/journeys/deposits", userToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-deptok-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"depositAccountId":"%s","lfiCode":"LFI-FAB","currency":"AED","initialBalanceMinor":100000}
                                """.formatted(tokDep)))
                .andExpect(status().isCreated());
        openOwnedWallet(userToken, holder, wTokSwp, "TIER_1", tokDep);
        seedIncoming(userToken, wTokSwp, 50_000L);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tokenised-deposits/convert"), "POST",
                        "/api/v1/cbdc/digital-dirham/tokenised-deposits/convert", userToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tokswp-m-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","issuerBankCode":"FAB-TOK","direction":"MINT_TOKENISED_DEPOSIT","currency":"AED","amountMinor":10000}
                                """.formatted(wTokSwp)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cbdcBalanceAfterMinor").value(40000));
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + wTokSwp + "/incoming-transfers"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + wTokSwp + "/incoming-transfers", userToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tok-topup-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"T-TOKSWP-%s","amountMinor":10000,"currency":"AED","senderRef":"TOPUP"}
                                """.formatted(suffix)))
                .andExpect(status().isOk());
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tokenised-deposits/convert"), "POST",
                        "/api/v1/cbdc/digital-dirham/tokenised-deposits/convert", userToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tokswp-r-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","issuerBankCode":"FAB-TOK","direction":"REDEEM_TO_CBDC","currency":"AED","amountMinor":10000}
                                """.formatted(wTokSwp)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sweptToDepositMinor").value(10000))
                .andExpect(jsonPath("$.cbdcBalanceAfterMinor").value(50000));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wTokSwp + "/sweep-ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wTokSwp + "/sweep-ledger", userToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='SWEEP_DEPOSIT_CREDIT')]").isNotEmpty());
    }

    @Test
    void shouldSettleAtomicTokenisedAssetDvPAndRollbackCashLegOnDeliveryFailure() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String buyer = "agent-buyer-" + suffix;
        String seller = "agent-seller-" + suffix;
        String wBuyer = "wal-dvp-b-" + suffix;
        String wSeller = "wal-dvp-s-" + suffix;
        String buyerScopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.read cbdc:dvp.settle";
        String sellerScopes = "cbdc:mandate.write cbdc:journey.execute cbdc:wallet.credit cbdc:wallet.read";
        String buyerToken = issueJwtWithRoles(buyer, CLIENT_EC_KEYPAIR, buyerScopes, List.of("wallet-owner"), null);
        String sellerToken = issueJwtWithRoles(seller, CLIENT_EC_KEYPAIR, sellerScopes, List.of("wallet-owner"), null);
        String operatorToken = issueJwtWithRoles("ops-dvp-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:journey.read", List.of("cbdc-operator"), null);

        provisionKycPassed(buyer, suffix);
        provisionKycPassed(seller, "s-" + suffix);
        openOwnedWallet(buyerToken, buyer, wBuyer, "TIER_3", null);
        openOwnedWallet(sellerToken, seller, wSeller, "TIER_3", null);
        seedIncoming(buyerToken, wBuyer, 120_000L);

        String dvpOrderId = "dvp-ord-" + suffix;
        String dvpBody = """
                {"dvpOrderId":"%s","buyerWalletId":"%s","sellerWalletId":"%s","assetRegistryId":"ENSEMBLE-MMF-01","assetId":"ISIN-AE-MMF-001","assetQuantityUnits":250,"cashAmountMinor":50000,"currency":"AED","simulateDeliveryFailure":false}
                """.formatted(dvpOrderId, wBuyer, wSeller);

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/dvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/dvp/settle", buyerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dvp1-" + suffix)
                        .contentType("application/json")
                        .content(dvpBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andExpect(jsonPath("$.buyerBalanceAfterMinor").value(70000))
                .andExpect(jsonPath("$.sellerBalanceAfterMinor").value(50000))
                .andExpect(jsonPath("$.custodyTxRef").isNotEmpty())
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/dvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/dvp/settle", buyerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dvp1-" + suffix)
                        .contentType("application/json")
                        .content(dvpBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/dvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/dvp/settle", buyerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dvp2-" + suffix)
                        .contentType("application/json")
                        .content(dvpBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("dvp_order_already_settled"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/dvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/dvp/settle", buyerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dvp-fail-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"dvpOrderId":"%s","buyerWalletId":"%s","sellerWalletId":"%s","assetRegistryId":"ENSEMBLE-MMF-01","assetId":"ISIN-AE-MMF-001","assetQuantityUnits":100,"cashAmountMinor":20000,"currency":"AED","simulateDeliveryFailure":true}
                                """.formatted("dvp-fail-" + suffix, wBuyer, wSeller)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("dvp_asset_delivery_failed"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/wallets/" + wBuyer + "/ledger"), "GET",
                        "/api/v1/cbdc/journeys/wallets/" + wBuyer + "/ledger", buyerToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entryType=='DVP_CASH_DEBIT')]").value(org.hamcrest.Matchers.hasSize(1)));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/outbox?topic=cbdc.dvp.settled.v1"), "GET",
                        "/api/v1/cbdc/journeys/outbox?topic=cbdc.dvp.settled.v1", operatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.payload.eventName=='DvPSettled' && @.payload.dvpOrderId=='" + dvpOrderId + "')]").isNotEmpty());

        String rogueBuyerToken = issueJwtWithRoles("rogue-dvp-" + suffix, CLIENT_EC_KEYPAIR, buyerScopes, List.of("wallet-owner"), null);
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/dvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/dvp/settle", rogueBuyerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dvp1-" + suffix)
                        .contentType("application/json")
                        .content(dvpBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("wallet_ownership_violation"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/dvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/dvp/settle", buyerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dvp1-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"dvpOrderId":"%s","buyerWalletId":"%s","sellerWalletId":"%s","assetRegistryId":"ENSEMBLE-MMF-01","assetId":"ISIN-AE-MMF-001","assetQuantityUnits":250,"cashAmountMinor":51000,"currency":"AED","simulateDeliveryFailure":false}
                                """.formatted(dvpOrderId, wBuyer, wSeller)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/dvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/dvp/settle", buyerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-dvp-insuff-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"dvpOrderId":"%s","buyerWalletId":"%s","sellerWalletId":"%s","assetRegistryId":"ENSEMBLE-MMF-01","assetId":"ISIN-AE-MMF-001","assetQuantityUnits":500,"cashAmountMinor":500000,"currency":"AED","simulateDeliveryFailure":false}
                                """.formatted("dvp-insuff-" + suffix, wBuyer, wSeller)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("insufficient_cbdc_balance"));

        seedIncoming(sellerToken, wSeller, 60_000L);
        String sharedDvpIdem = "idem-dvp-shared-" + suffix;
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/dvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/dvp/settle", buyerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, sharedDvpIdem)
                        .contentType("application/json")
                        .content("""
                                {"buyerWalletId":"%s","sellerWalletId":"%s","assetRegistryId":"ENSEMBLE-MMF-01","assetId":"ISIN-AE-MMF-002","assetQuantityUnits":10,"cashAmountMinor":5000,"currency":"AED"}
                                """.formatted(wBuyer, wSeller)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SETTLED"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/dvp/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/dvp/settle", sellerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, sharedDvpIdem)
                        .contentType("application/json")
                        .content("""
                                {"buyerWalletId":"%s","sellerWalletId":"%s","assetRegistryId":"ENSEMBLE-MMF-01","assetId":"ISIN-AE-MMF-003","assetQuantityUnits":10,"cashAmountMinor":5000,"currency":"AED"}
                                """.formatted(wSeller, wBuyer)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SETTLED"));
    }

    @Test
    void shouldOnboardDefundTouristWalletAndEnforcePseudonymityWithThresholdTraceability() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String touristSub = "agent-tour-" + suffix;
        String payerSub = "agent-res-" + suffix;
        String wTourist = "w-tour-" + suffix;
        String wResident = "w-res-" + suffix;
        String depResident = "dep-tour-exit-" + suffix;

        String userScopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.fund cbdc:wallet.transfer cbdc:wallet.read";
        String touristToken = issueJwtWithRoles(touristSub, CLIENT_EC_KEYPAIR, userScopes, List.of("wallet-owner"), null);
        String residentToken = issueJwtWithRoles(payerSub, CLIENT_EC_KEYPAIR, userScopes, List.of("wallet-owner"), null);
        String regulatorToken = issueJwtWithRoles("reg-cb14-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:journey.read cbdc:compliance.freeze", List.of("cbdc-operator"), null);
        String complianceOfficerToken = issueJwtWithRoles("comp-cb14-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:journey.read cbdc:compliance.freeze", List.of("cbdc-compliance-officer"), null);

        // 1. Require trusted KYC PASSED before tourist onboarding
        String exitExpiresAt = Instant.now().plusSeconds(86400L * 14).toString();
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tourist-wallets"), "POST",
                        "/api/v1/cbdc/digital-dirham/tourist-wallets", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-nokyc-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","lfiCode":"LFI-FAB","passportCountry":"GBR","passportNumber":"PP1234567","currency":"AED","exitExpiresAt":"%s"}
                                """.formatted(wTourist, exitExpiresAt)))
                .andExpect(status().is(422));

        String kycToken = issueJwt("kyc-tour-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:kyc.write", Instant.now().plusSeconds(300));
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/" + touristSub), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/" + touristSub, kycToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-kyc-" + suffix)
                        .contentType("application/json")
                        .content("{\"status\":\"PASSED\",\"verificationRef\":\"ppt-gbr-1\",\"passportCountry\":\"GBR\",\"passportNumber\":\"PP1234567\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passportCountry").value("GBR"))
                .andExpect(jsonPath("$.passportHash").isNotEmpty());
        provisionKycPassed(payerSub, suffix);
        openOwnedWallet(residentToken, payerSub, wResident, "TIER_2", null);

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/deposits"), "POST",
                        "/api/v1/cbdc/journeys/deposits", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-dep-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"depositAccountId":"%s","lfiCode":"LFI-FAB","currency":"AED","initialBalanceMinor":0}
                                """.formatted(depResident)))
                .andExpect(status().isCreated());

        // 2. Open lower-tier non-resident tourist wallet via Passport KYC + idempotent replay
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tourist-wallets"), "POST",
                        "/api/v1/cbdc/digital-dirham/tourist-wallets", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-open-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","lfiCode":"LFI-FAB","passportCountry":"GBR","passportNumber":"PP1234567","linkedDepositAccountId":"%s","currency":"AED","exitExpiresAt":"%s"}
                                """.formatted(wTourist, depResident, exitExpiresAt)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tier").value("TIER_1"))
                .andExpect(jsonPath("$.residencyStatus").value("NON_RESIDENT_TOURIST"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.passportCountry").value("GBR"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tourist-wallets"), "POST",
                        "/api/v1/cbdc/digital-dirham/tourist-wallets", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-open-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","lfiCode":"LFI-FAB","passportCountry":"GBR","passportNumber":"PP1234567","linkedDepositAccountId":"%s","currency":"AED","exitExpiresAt":"%s"}
                                """.formatted(wTourist, depResident, exitExpiresAt)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        seedIncoming(touristToken, wTourist, 8_000L);
        seedIncoming(residentToken, wResident, 40_000L);

        // 3. CB-14 small-value payment (2,500 <= 10,000 threshold): controlled anonymous even for regulator
        String txSmall = "priv-sm-" + suffix;
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-priv-sm-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"%s","sourceWalletId":"%s","targetWalletId":"%s","amountMinor":2500,"currency":"AED"}
                                """.formatted(txSmall, wTourist, wResident)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.disclosureLevel").value("CONTROLLED_ANONYMOUS"))
                .andExpect(jsonPath("$.identityDisclosed").value(false))
                .andExpect(jsonPath("$.payerAlias").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/privacy/audit/" + txSmall), "GET",
                        "/api/v1/cbdc/digital-dirham/privacy/audit/" + txSmall, touristToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isForbidden());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/privacy/audit/" + txSmall), "GET",
                        "/api/v1/cbdc/digital-dirham/privacy/audit/" + txSmall, regulatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disclosureLevel").value("CONTROLLED_ANONYMOUS"))
                .andExpect(jsonPath("$.identityDisclosed").value(false))
                .andExpect(jsonPath("$.payerWalletId").isEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/audit"), "GET",
                        "/api/v1/cbdc/journeys/audit", regulatorToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.journeyCode == 'CB-14')].agentId")
                        .value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.startsWith("pseudo-"))))
                .andExpect(jsonPath("$[?(@.journeyCode == 'CB-14')].walletId")
                        .value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.startsWith("pseudo-"))));

        // Tourist TIER_1 is locked (cannot upgrade tier)
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/wallets/" + wTourist + "/tier"), "PUT",
                        "/api/v1/cbdc/journeys/wallets/" + wTourist + "/tier", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-tier-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"targetTier":"TIER_2"}
                                """))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("tourist_wallet_tier_locked"));

        // 4. CB-14 above-threshold payment (15,000 > 10,000 threshold): regulator audit exposes real identities
        String txLarge = "priv-lg-" + suffix;
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay", residentToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-priv-lg-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"%s","sourceWalletId":"%s","targetWalletId":"%s","amountMinor":15000,"currency":"AED"}
                                """.formatted(txLarge, wResident, wTourist)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.disclosureLevel").value("FULL_IDENTITY"))
                .andExpect(jsonPath("$.identityDisclosed").value(true));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/privacy/audit/" + txLarge), "GET",
                        "/api/v1/cbdc/digital-dirham/privacy/audit/" + txLarge, complianceOfficerToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disclosureLevel").value("FULL_IDENTITY"))
                .andExpect(jsonPath("$.identityDisclosed").value(true))
                .andExpect(jsonPath("$.payerWalletId").value(wResident))
                .andExpect(jsonPath("$.payeeWalletId").value(wTourist));

        // Even for above-threshold payments, general /audit must keep CB-14 identities masked from non-regulator readers
        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/audit"), "GET",
                        "/api/v1/cbdc/journeys/audit", residentToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.journeyCode == 'CB-14')].agentId")
                        .value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.startsWith("pseudo-"))))
                .andExpect(jsonPath("$[?(@.journeyCode == 'CB-14')].walletId")
                        .value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.startsWith("pseudo-"))));

        // 5. CB-13 Defund full balance on exit + idempotent replay + refuse spend after exit
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tourist-wallets/" + wTourist + "/defund-exit"), "POST",
                        "/api/v1/cbdc/digital-dirham/tourist-wallets/" + wTourist + "/defund-exit", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-exit-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"exitBorderPort":"DXB-T3","redemptionAccountRef":"%s"}
                                """.formatted(depResident)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXITED"))
                .andExpect(jsonPath("$.defundedMinor").value(20500))
                .andExpect(jsonPath("$.balanceAfterMinor").value(0));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tourist-wallets/" + wTourist + "/defund-exit"), "POST",
                        "/api/v1/cbdc/digital-dirham/tourist-wallets/" + wTourist + "/defund-exit", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-exit-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"exitBorderPort":"DXB-T3","redemptionAccountRef":"%s"}
                                """.formatted(depResident)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true))
                .andExpect(jsonPath("$.defundedMinor").value(20500));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-priv-after-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"%s","sourceWalletId":"%s","targetWalletId":"%s","amountMinor":500,"currency":"AED"}
                                """.formatted("priv-after-" + suffix, wTourist, wResident)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("tourist_wallet_exited"));

        // Above-threshold DENIED CB-14 attempts (ownership denial + exited wallet denial) must also stay masked in /audit
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-priv-deny-own-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"%s","sourceWalletId":"%s","targetWalletId":"%s","amountMinor":15000,"currency":"AED"}
                                """.formatted("priv-deny-own-" + suffix, wResident, wTourist)))
                .andExpect(status().isForbidden());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay"), "POST",
                        "/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-priv-deny-lg-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"%s","sourceWalletId":"%s","targetWalletId":"%s","amountMinor":15000,"currency":"AED"}
                                """.formatted("priv-deny-lg-" + suffix, wTourist, wResident)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("tourist_wallet_exited"));

        mockMvc.perform(withDpop(get("/api/v1/cbdc/journeys/audit"), "GET",
                        "/api/v1/cbdc/journeys/audit", residentToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.journeyCode == 'CB-14')].agentId")
                        .value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.startsWith("pseudo-"))))
                .andExpect(jsonPath("$[?(@.journeyCode == 'CB-14')].walletId")
                        .value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.startsWith("pseudo-"))))
                .andExpect(jsonPath("$[?(@.journeyCode == 'CB-14')].reason")
                        .value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(wResident)),
                                org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(wTourist))))));

        // Standard P2P and incoming transfer also refuse an exited tourist wallet
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/transfer", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-p2p-after-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"%s","sourceWalletId":"%s","targetWalletId":"%s","amountMinor":500,"currency":"AED"}
                                """.formatted("p2p-after-" + suffix, wTourist, wResident)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("tourist_wallet_exited"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets/" + wTourist + "/incoming-transfers"), "POST",
                        "/api/v1/cbdc/journeys/wallets/" + wTourist + "/incoming-transfers", residentToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-inc-after-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"transferId":"%s","amountMinor":500,"currency":"AED"}
                                """.formatted("inc-after-" + suffix)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("tourist_wallet_exited"));
    }

    @Test
    void offlineReconciliationEnforcesTierDailyCapAcrossRepeatedBatches() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String payer = "cb06cap-payer-" + suffix;
        String payee = "cb06cap-payee-" + suffix;
        String wPayer = "w-cb06cap-p-" + suffix;
        String wPayee = "w-cb06cap-m-" + suffix;
        String scopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.transfer cbdc:wallet.read cbdc:offline.sync";
        String payerToken = issueJwtWithRoles(payer, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String payeeToken = issueJwtWithRoles(payee, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);

        provisionKycPassed(payer, suffix);
        provisionKycPassed(payee, suffix);
        openOwnedWallet(payerToken, payer, wPayer, "TIER_1", null);
        openOwnedWallet(payeeToken, payee, wPayee, "TIER_2", null);
        seedIncoming(payerToken, wPayer, 30_000L);

        var kpg = java.security.KeyPairGenerator.getInstance("EC");
        kpg.initialize(256);
        var deviceKp = kpg.generateKeyPair();
        String pubB64 = Base64.getEncoder().encodeToString(deviceKp.getPublic().getEncoded());
        String deviceId = "DEVCAP-" + suffix;

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/offline/devices"), "POST",
                        "/api/v1/cbdc/digital-dirham/offline/devices", payerToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-capdev-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","deviceId":"%s","publicKeyBase64":"%s"}
                                """.formatted(wPayer, deviceId, pubB64)))
                .andExpect(status().isCreated());

        String prevHash = "GENESIS";
        for (int i = 1; i <= 6; i++) {
            long amt = i <= 5 ? 5_000L : 1_000L;
            mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/offline/provision"), "POST",
                            "/api/v1/cbdc/digital-dirham/offline/provision", payerToken, CLIENT_EC_KEYPAIR)
                            .header(IDEMPOTENCY_HEADER, "idem-cap-prov-" + i + "-" + suffix)
                            .contentType("application/json")
                            .content("""
                                    {"walletId":"%s","amountMinor":%d,"currency":"AED"}
                                    """.formatted(wPayer, amt)))
                    .andExpect(status().isCreated());

            String vchId = "VCH-CAP-" + i + "-" + suffix;
            Instant issuedAt = Instant.now();
            String canonical = com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineVoucher.canonicalSigningPayload(
                    vchId, wPayer, wPayee, deviceId, i, BigInteger.valueOf(amt), "AED", prevHash, issuedAt);
            var sig = java.security.Signature.getInstance("SHA256withECDSA");
            sig.initSign(deviceKp.getPrivate());
            sig.update(canonical.getBytes(StandardCharsets.UTF_8));
            String sigB64 = Base64.getEncoder().encodeToString(sig.sign());

            var vch = new com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineVoucher(
                    vchId, wPayer, wPayee, deviceId, i, BigInteger.valueOf(amt), "AED", prevHash, sigB64, issuedAt);
            prevHash = vch.voucherHash();

            String recBody = """
                    {"voucherId":"%s","payerWalletId":"%s","payeeWalletId":"%s","deviceId":"%s","counterNonce":%d,"amountMinor":%d,"currency":"AED","prevVoucherHash":"%s","signatureBase64":"%s","issuedAt":"%s"}
                    """.formatted(vchId, wPayer, wPayee, deviceId, i, amt, vch.prevVoucherHash(), sigB64, issuedAt.toString());

            var result = mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/offline/reconcile"), "POST",
                            "/api/v1/cbdc/digital-dirham/offline/reconcile", payerToken, CLIENT_EC_KEYPAIR)
                            .header(IDEMPOTENCY_HEADER, "idem-cap-rec-" + i + "-" + suffix)
                            .contentType("application/json")
                            .content(recBody));
            if (i <= 5) {
                result.andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("RECONCILED"));
            } else {
                result.andExpect(status().is(422))
                        .andExpect(jsonPath("$.code").value("daily_limit_exceeded"));
            }
        }
    }

    @Test
    void shouldSettle24x7InterbankCebmAndCaptureCbuaeSupervisoryObserverReport() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String fabSub = "bank-fab-" + suffix;
        String adcbSub = "bank-adcb-" + suffix;
        String wFab = "w-cebm-fab-" + suffix;
        String wFabPeer = "w-cebm-fab2-" + suffix;
        String wAdcb = "w-cebm-adcb-" + suffix;
        String scopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.fund cbdc:wallet.transfer cbdc:wallet.read";
        String fabToken = issueJwtWithRoles(fabSub, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String adcbToken = issueJwtWithRoles(adcbSub, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String complianceToken = issueJwtWithRoles("supv-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:journey.read cbdc:compliance.freeze", List.of("cbdc-compliance-officer"), null);

        provisionKycPassed(fabSub, suffix);
        provisionKycPassed(adcbSub, suffix);
        openOwnedWallet(fabToken, fabSub, wFab, "TIER_4", null);
        openOwnedWallet(fabToken, fabSub, wFabPeer, "TIER_3", null);

        String adcbMandateId = objectMapper.readTree(mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/mandates"), "POST",
                        "/api/v1/cbdc/journeys/mandates", adcbToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-adcb-m-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"agentId":"%s","holderWalletId":"%s","currency":"AED","perTxCapMinor":10000000,"dailyCapMinor":50000000,"hitlThresholdMinor":50000000,"allowedJourneys":["CB-J1"],"allowedCounterparties":["LFI-ADCB"],"allowedCorridors":["DOMESTIC"],"expiresAt":"%s"}
                                """.formatted(adcbSub, wAdcb, Instant.now().plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("mandateId").asText();
        mockMvc.perform(withDpop(post("/api/v1/cbdc/journeys/wallets"), "POST",
                        "/api/v1/cbdc/journeys/wallets", adcbToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-adcb-w-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"mandateId":"%s","walletId":"%s","lfiCode":"LFI-ADCB","linkedDepositAccountId":null,"tier":"TIER_4","currency":"AED"}
                                """.formatted(adcbMandateId, wAdcb)))
                .andExpect(status().isCreated());

        seedIncoming(fabToken, wFab, 300_000L);

        BigInteger dailySpentBefore = new BigInteger(objectMapper.readTree(
                        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/supervisory/summary"), "GET",
                                        "/api/v1/cbdc/digital-dirham/supervisory/summary", complianceToken, SUPERVISOR_EC_KEYPAIR))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString())
                .path("totalDailySpentMinor").asText());

        // Same-LFI interbank transfer refused
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/interbank/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/interbank/settle", fabToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cebm-same-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"settlementId":"%s","senderWalletId":"%s","receiverWalletId":"%s","amountMinor":10000,"currency":"AED","settlementWindow":"OFF_HOURS_24X7"}
                                """.formatted("cebm-same-" + suffix, wFab, wFabPeer)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("same_lfi_interbank_not_allowed"));

        // 24/7 cross-LFI CeBM settlement + idempotent replay + conflict
        String settleId = "cebm-set-" + suffix;
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/interbank/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/interbank/settle", fabToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cebm-ok-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"settlementId":"%s","senderWalletId":"%s","receiverWalletId":"%s","amountMinor":125000,"currency":"AED","settlementWindow":"OFF_HOURS_24X7"}
                                """.formatted(settleId, wFab, wAdcb)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andExpect(jsonPath("$.senderLfiCode").value("LFI-FAB"))
                .andExpect(jsonPath("$.receiverLfiCode").value("LFI-ADCB"))
                .andExpect(jsonPath("$.senderBalanceAfterMinor").value(175000))
                .andExpect(jsonPath("$.receiverBalanceAfterMinor").value(125000));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/interbank/settle"), "POST",
                        "/api/v1/cbdc/digital-dirham/interbank/settle", fabToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-cebm-ok-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"settlementId":"%s","senderWalletId":"%s","receiverWalletId":"%s","amountMinor":125000,"currency":"AED","settlementWindow":"OFF_HOURS_24X7"}
                                """.formatted(settleId, wFab, wAdcb)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // CB-17 CBUAE supervisory observer requires operator/compliance-officer RBAC
        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/supervisory/summary"), "GET",
                        "/api/v1/cbdc/digital-dirham/supervisory/summary", fabToken, CLIENT_EC_KEYPAIR))
                .andExpect(status().isForbidden());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/supervisory/observer-report"), "POST",
                        "/api/v1/cbdc/digital-dirham/supervisory/observer-report", complianceToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-obs-rep-" + suffix))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.settledInterbankCount").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.totalCirculationMinor").value(org.hamcrest.Matchers.greaterThanOrEqualTo(300000)))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        mockMvc.perform(withDpop(get("/api/v1/cbdc/digital-dirham/supervisory/summary"), "GET",
                        "/api/v1/cbdc/digital-dirham/supervisory/summary", complianceToken, SUPERVISOR_EC_KEYPAIR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeWallets").value(org.hamcrest.Matchers.greaterThanOrEqualTo(3)))
                .andExpect(jsonPath("$.settledInterbankCount").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.totalDailySpentMinor")
                        .value(dailySpentBefore.add(BigInteger.valueOf(125000L)).longValueExact()));
    }

    @Test
    void shouldRejectTouristWalletWhenPassportNotBoundToTrustedKyc() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String touristSub = "agent-tour-bind-" + suffix;
        String wTourist = "w-tour-bind-" + suffix;
        String userScopes = "cbdc:journey.execute cbdc:wallet.credit";
        String touristToken = issueJwtWithRoles(touristSub, CLIENT_EC_KEYPAIR, userScopes, List.of("wallet-owner"), null);
        String exitExpiresAt = Instant.now().plusSeconds(86400L * 14).toString();

        // Subject-level PASSED KYC without passport metadata must NOT authorize tourist wallet onboarding
        provisionKycPassed(touristSub, suffix);

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tourist-wallets"), "POST",
                        "/api/v1/cbdc/digital-dirham/tourist-wallets", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-unbound-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","lfiCode":"LFI-FAB","passportCountry":"GBR","passportNumber":"PP1234567","currency":"AED","exitExpiresAt":"%s"}
                                """.formatted(wTourist, exitExpiresAt)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("kyc_passport_mismatch"));

        // Bind KYC to GBR/PP1234567, reject a different passport, and accept the bound passport
        String kycToken = issueJwt("kyc-bind-" + suffix, SUPERVISOR_EC_KEYPAIR, "cbdc:kyc.write", Instant.now().plusSeconds(300));
        mockMvc.perform(withDpop(put("/api/v1/cbdc/journeys/kyc-records/" + touristSub), "PUT",
                        "/api/v1/cbdc/journeys/kyc-records/" + touristSub, kycToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-bind-kyc-" + suffix)
                        .contentType("application/json")
                        .content("{\"status\":\"PASSED\",\"verificationRef\":\"ppt-bind-1\",\"passportCountry\":\"GBR\",\"passportNumber\":\"PP1234567\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tourist-wallets"), "POST",
                        "/api/v1/cbdc/digital-dirham/tourist-wallets", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-mismatch-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","lfiCode":"LFI-FAB","passportCountry":"FRA","passportNumber":"PP9999999","currency":"AED","exitExpiresAt":"%s"}
                                """.formatted(wTourist, exitExpiresAt)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("kyc_passport_mismatch"));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/tourist-wallets"), "POST",
                        "/api/v1/cbdc/digital-dirham/tourist-wallets", touristToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-tour-bound-ok-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"walletId":"%s","lfiCode":"LFI-FAB","passportCountry":"GBR","passportNumber":"PP1234567","currency":"AED","exitExpiresAt":"%s"}
                                """.formatted(wTourist, exitExpiresAt)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.passportCountry").value("GBR"));
    }

    @Test
    void shouldScreenAndSettleShariaCompliantCbdcTransferAndBlockRibaOrProhibitedMcc() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String senderSub = "shr-sender-" + suffix;
        String recvSub = "shr-merchant-" + suffix;
        String ribaSub = "shr-riba-bank-" + suffix;
        String complianceSub = "shr-compliance-" + suffix;
        String wSender = "w-shr-s-" + suffix;
        String wRecv = "w-shr-r-" + suffix;
        String wRibaRecv = "w-shr-riba-" + suffix;
        String scopes = "cbdc:mandate.write cbdc:journey.execute cbdc:journey.read cbdc:wallet.credit cbdc:wallet.transfer cbdc:wallet.read";
        String senderToken = issueJwtWithRoles(senderSub, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String recvToken = issueJwtWithRoles(recvSub, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String ribaToken = issueJwtWithRoles(ribaSub, CLIENT_EC_KEYPAIR, scopes, List.of("wallet-owner"), null);
        String complianceToken = issueJwtWithRoles(complianceSub, SUPERVISOR_EC_KEYPAIR, scopes, List.of("cbdc-compliance-officer"), null);

        provisionKycPassed(senderSub, suffix);
        provisionKycPassed(recvSub, suffix);
        provisionKycPassed(ribaSub, suffix);
        openOwnedWallet(senderToken, senderSub, wSender, "TIER_3", null);
        openOwnedWallet(recvToken, recvSub, wRecv, "TIER_3", null);
        openOwnedWallet(ribaToken, ribaSub, wRibaRecv, "TIER_3", null);
        seedIncoming(senderToken, wSender, 100_000L);

        // Non-privileged wallet-owner cannot register trusted merchant Sharia classifications (403)
        mockMvc.perform(withDpop(put("/api/v1/cbdc/digital-dirham/sharia/classifications/" + wRecv), "PUT",
                        "/api/v1/cbdc/digital-dirham/sharia/classifications/" + wRecv, senderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-shr-cls-forbid-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"merchantId":"M-HALAL-%s","mcc":"5411","purposeCode":"MURABAHA_GOODS_PURCHASE","acquirerRef":"ACQ-ADCB-01"}
                                """.formatted(suffix)))
                .andExpect(status().isForbidden());

        // Transfer against unclassified receiver fails closed (422)
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/sharia/screen-transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/sharia/screen-transfer", senderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-shr-unverified-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"screeningId":"%s","senderWalletId":"%s","receiverWalletId":"%s","mcc":"5411","purposeCode":"MURABAHA_GOODS_PURCHASE","amountMinor":10000,"currency":"AED"}
                                """.formatted("shr-unver-" + suffix, wSender, wRecv)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("sharia_classification_unverified"));

        // Compliance officer registers trusted acquirer classifications for both halal and riba receivers
        mockMvc.perform(withDpop(put("/api/v1/cbdc/digital-dirham/sharia/classifications/" + wRibaRecv), "PUT",
                        "/api/v1/cbdc/digital-dirham/sharia/classifications/" + wRibaRecv, complianceToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-shr-cls-riba-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"merchantId":"M-RIBA-%s","mcc":"6012","purposeCode":"RIBA_INTEREST","acquirerRef":"ACQ-RIBA-01"}
                                """.formatted(suffix)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mcc").value("6012"))
                .andExpect(jsonPath("$.purposeCode").value("RIBA_INTEREST"));

        mockMvc.perform(withDpop(put("/api/v1/cbdc/digital-dirham/sharia/classifications/" + wRecv), "PUT",
                        "/api/v1/cbdc/digital-dirham/sharia/classifications/" + wRecv, complianceToken, SUPERVISOR_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-shr-cls-ok-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"merchantId":"M-HALAL-%s","mcc":"5411","purposeCode":"MURABAHA_GOODS_PURCHASE","acquirerRef":"ACQ-HALAL-01"}
                                """.formatted(suffix)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mcc").value("5411"))
                .andExpect(jsonPath("$.purposeCode").value("MURABAHA_GOODS_PURCHASE"));

        // Spoofed halal MCC/purpose against trusted RIBA merchant is rejected fail-closed using trusted classification
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/sharia/screen-transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/sharia/screen-transfer", senderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-shr-spoof-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"screeningId":"%s","senderWalletId":"%s","receiverWalletId":"%s","mcc":"5411","purposeCode":"MURABAHA_GOODS_PURCHASE","amountMinor":15000,"currency":"AED"}
                                """.formatted("shr-spoof-" + suffix, wSender, wRibaRecv)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("sharia_compliance_violation"));

        // Mismatched halal classification claim against trusted halal merchant fails closed
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/sharia/screen-transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/sharia/screen-transfer", senderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-shr-mismatch-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"screeningId":"%s","senderWalletId":"%s","receiverWalletId":"%s","mcc":"5812","purposeCode":"MURABAHA_GOODS_PURCHASE","amountMinor":15000,"currency":"AED"}
                                """.formatted("shr-mismatch-" + suffix, wSender, wRecv)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("sharia_classification_mismatch"));

        // Compliant Murabaha trade purchase matching trusted classification settles + idempotent replay works
        String screenId = "shr-ok-" + suffix;
        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/sharia/screen-transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/sharia/screen-transfer", senderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-shr-ok-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"screeningId":"%s","senderWalletId":"%s","receiverWalletId":"%s","mcc":"5411","purposeCode":"MURABAHA_GOODS_PURCHASE","amountMinor":25000,"currency":"AED"}
                                """.formatted(screenId, wSender, wRecv)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.decision").value("COMPLIANT"))
                .andExpect(jsonPath("$.shariaBoardRuleId").value("SSB-UAE-RES-2026-01"))
                .andExpect(jsonPath("$.senderBalanceAfterMinor").value(75000))
                .andExpect(jsonPath("$.receiverBalanceAfterMinor").value(25000));

        mockMvc.perform(withDpop(post("/api/v1/cbdc/digital-dirham/sharia/screen-transfer"), "POST",
                        "/api/v1/cbdc/digital-dirham/sharia/screen-transfer", senderToken, CLIENT_EC_KEYPAIR)
                        .header(IDEMPOTENCY_HEADER, "idem-shr-ok-" + suffix)
                        .contentType("application/json")
                        .content("""
                                {"screeningId":"%s","senderWalletId":"%s","receiverWalletId":"%s","mcc":"5411","purposeCode":"MURABAHA_GOODS_PURCHASE","amountMinor":25000,"currency":"AED"}
                                """.formatted(screenId, wSender, wRecv)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));
    }

}
