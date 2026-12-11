package com.amanahfi.cbdc.journeys.iam.functional;

import com.amanahfi.cbdc.journeys.domain.iam.WalletOwnership;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcWalletOwnershipPort;
import com.amanahfi.cbdc.journeys.iam.support.IamTestTokens;
import com.nimbusds.jose.JWSAlgorithm;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Functional (web-layer) tests: Keycloak-shaped DPoP-bound JWTs through the real Spring Security
 * filter chain, the Keycloak role converter, the authorization port and the IAM guard (ADR-019).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Execution(ExecutionMode.SAME_THREAD)
class CbdcKeycloakRbacFunctionalTest {

    private static final String ISSUER = "https://iam.cbdc.test/realms/cbdc";
    private static final IamTestTokens TOKENS = new IamTestTokens(ISSUER);

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> "jdbc:h2:mem:cbdc_iam_fn;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        r.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        r.add("spring.datasource.username", () -> "sa");
        r.add("spring.datasource.password", () -> "");
        r.add("amanahfi.cbdc.journeys.security.expected-issuer", () -> ISSUER);
        r.add("amanahfi.cbdc.journeys.security.expected-audience", () -> IamTestTokens.AUDIENCE);
        r.add("amanahfi.cbdc.journeys.iam.enabled", () -> "true");
        r.add("amanahfi.cbdc.journeys.iam.issuer-uri", () -> ISSUER);
        r.add("amanahfi.cbdc.journeys.iam.jwk-set-uri", TOKENS::jwksUri);
        r.add("amanahfi.cbdc.journeys.iam.step-up-threshold-minor", () -> "100000");
    }

    @AfterAll
    static void stop() {
        TOKENS.close();
    }

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @MockitoBean
    private CbdcWalletOwnershipPort ownershipPort;

    @MockitoBean
    @SuppressWarnings("unused")
    private KafkaTemplate<String, String> kafkaTemplate;

    private MockMvc mvc;
    private String walletId;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(SecurityMockMvcConfigurers.springSecurity()).build();
        walletId = "wal-iam-" + UUID.randomUUID().toString().substring(0, 8);
        walletRepository.save(CbdcLedgerWallet.openAtLfi(walletId, "LFI-FAB", null, CbdcWalletTier.TIER_2, "AED"));
        Mockito.reset(ownershipPort);
        when(ownershipPort.findByWalletId(anyString())).thenReturn(Optional.empty());
        when(ownershipPort.findByWalletId(walletId)).thenReturn(Optional.of(WalletOwnership.of(walletId, "alice")));
    }

    private ResultActions call(MockHttpServletRequestBuilder b, String method, String path, String token) throws Exception {
        return mvc.perform(b.header("Authorization", "DPoP " + token)
                .header("DPoP", TOKENS.dpopProof(method, "http://localhost" + path, token))
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .accept("application/json"));
    }

    private ResultActions getAs(String path, String token) throws Exception {
        return call(get(path), "GET", path, token);
    }

    private ResultActions transferAs(String token, String source, long amount) throws Exception {
        String path = "/api/v1/cbdc/digital-dirham/transfer";
        return call(post(path).header("Idempotency-Key", "idem-" + UUID.randomUUID())
                .contentType("application/json")
                .content("""
                        {"sourceWalletId":"%s","targetWalletId":"wal-target-x","amountMinor":%d,"currency":"AED","transferId":"%s"}
                        """.formatted(source, amount, "tr-" + UUID.randomUUID())), "POST", path, token);
    }

    private String owner(String sub) {
        return TOKENS.token(sub).realmRoles("wallet-owner").build();
    }

    @Test
    void ownerReadsOwnWallet() throws Exception {
        getAs("/api/v1/cbdc/journeys/wallets/" + walletId, owner("alice"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.walletId").value(walletId));
    }

    @Test
    void nonOwnerGets403OnWalletAndLedger() throws Exception {
        getAs("/api/v1/cbdc/journeys/wallets/" + walletId, owner("bob"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("wallet_access_denied"));
        getAs("/api/v1/cbdc/journeys/wallets/" + walletId + "/ledger", owner("bob"))
                .andExpect(status().isForbidden());
    }

    @Test
    void operatorWithMfaReadsOutbox() throws Exception {
        String op = TOKENS.token("op-1").clientRoles("cbdc-operator").acr("loa2").build();
        getAs("/api/v1/cbdc/journeys/outbox", op).andExpect(status().isOk());
    }

    @Test
    void nonOperatorGets403OnOutbox() throws Exception {
        getAs("/api/v1/cbdc/journeys/outbox", owner("alice"))
                .andExpect(status().isForbidden())
                // #160's @PreAuthorize(ROLE_cbdc-operator) denies first; the PDP reason is covered in CbdcAccessPolicyUnitTest.
                .andExpect(jsonPath("$.code").value("forbidden"));
        String auditor = TOKENS.token("aud-1").realmRoles("cbdc-auditor").acr("loa2").build();
        getAs("/api/v1/cbdc/journeys/outbox", auditor).andExpect(status().isForbidden());
    }

    @Test
    void operatorWithoutMfaIsAskedToStepUp() throws Exception {
        String op = TOKENS.token("op-2").realmRoles("cbdc-operator").acr("loa1").build();
        getAs("/api/v1/cbdc/journeys/outbox", op)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("insufficient_user_authentication")))
                .andExpect(header().string("WWW-Authenticate", containsString("acr_values=\"loa2 loa3\"")));
    }

    @Test
    void highValueTransferWithoutStepUpIs401() throws Exception {
        transferAs(owner("alice"), walletId, 100_001)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("insufficient_user_authentication"));
    }

    @Test
    void highValueTransferWithStepUpPassesTheGuard() throws Exception {
        String stepped = TOKENS.token("alice").realmRoles("wallet-owner").acr("loa2").build();
        // the guard lets it through; the ledger then rejects the unknown target wallet (not an authZ status)
        transferAs(stepped, walletId, 100_001).andExpect(result ->
                org.assertj.core.api.Assertions.assertThat(result.getResponse().getStatus()).isNotIn(401, 403));
    }

    @Test
    void operatorCannotTransferEvenWithMfa() throws Exception {
        String op = TOKENS.token("alice").realmRoles("cbdc-operator").acr("loa3").build();
        transferAs(op, walletId, 10)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("sod_staff_cannot_move_funds"));
    }

    @Test
    void nonOwnerCannotTransferFromSomeoneElsesWallet() throws Exception {
        transferAs(owner("bob"), walletId, 10)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("wallet_access_denied"));
    }

    @Test
    void conflictingRolesFailClosed() throws Exception {
        String both = TOKENS.token("alice").realmRoles("wallet-owner", "cbdc-operator").acr("loa3").build();
        getAs("/api/v1/cbdc/journeys/wallets/" + walletId, both)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("sod_violation"));
    }

    @Test
    void tokensFromAnotherIssuerAudienceKeyOrAlgorithmAre401() throws Exception {
        String path = "/api/v1/cbdc/journeys/wallets/" + walletId;
        getAs(path, TOKENS.token("alice").realmRoles("wallet-owner").issuer("https://evil.test/realms/cbdc").build()).andExpect(status().isUnauthorized());
        getAs(path, TOKENS.token("alice").realmRoles("wallet-owner").audience("account").build()).andExpect(status().isUnauthorized());
        getAs(path, TOKENS.token("alice").realmRoles("wallet-owner").signedByRogueKey().build()).andExpect(status().isUnauthorized());
        getAs(path, TOKENS.token("alice").realmRoles("wallet-owner").alg(JWSAlgorithm.RS256).build()).andExpect(status().isUnauthorized());
        getAs(path, TOKENS.token("alice").realmRoles("wallet-owner").expiresAt(Instant.now().minusSeconds(120)).build()).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenWithoutRolesIsForbidden() throws Exception {
        getAs("/api/v1/cbdc/journeys/wallets/" + walletId, TOKENS.token("alice").build())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("missing_role"));
    }
}
