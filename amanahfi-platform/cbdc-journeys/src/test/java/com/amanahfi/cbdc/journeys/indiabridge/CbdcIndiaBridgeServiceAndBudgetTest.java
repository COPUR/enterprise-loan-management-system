package com.amanahfi.cbdc.journeys.indiabridge;

import com.amanahfi.cbdc.journeys.CbdcJourneysApplication;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.indiabridge.application.CbdcIndiaBridgeSettlementService;
import com.amanahfi.cbdc.journeys.indiabridge.application.CbdcIndiaBridgeTransactionalSteps;
import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeControlState;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeCorridor;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeFxQuote;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgePocStatus;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeSettlement;
import com.amanahfi.cbdc.journeys.indiabridge.infrastructure.adapter.in.web.CbdcIndiaBridgeController;
import com.amanahfi.cbdc.journeys.indiabridge.infrastructure.adapter.out.external.DryRunIndiaBridgeSanctionsAdapter;
import com.amanahfi.cbdc.journeys.indiabridge.infrastructure.config.CbdcIndiaBridgeProperties;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcRoles;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = CbdcJourneysApplication.class)
class CbdcIndiaBridgeServiceAndBudgetTest {

    private static final KeyPair RSA_KEYPAIR = generateRsa();

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @DynamicPropertySource
    static void configureProps(DynamicPropertyRegistry registry) {
        String spki = Base64.getEncoder().encodeToString(RSA_KEYPAIR.getPublic().getEncoded());
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:cbdc_indiabridge_unit_int;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
        registry.add("amanahfi.cbdc.journeys.security.trusted-public-keys-spki.k1", () -> spki);
        registry.add("amanahfi.cbdc.journeys.security.expected-issuer", () -> "https://auth.cbdc.internal");
        registry.add("amanahfi.cbdc.journeys.security.expected-audience", () -> "cbdc-journeys");
        registry.add("amanahfi.cbdc.journeys.india-bridge.enabled", () -> "true");
        registry.add("amanahfi.cbdc.journeys.india-bridge.dry-run", () -> "true");
        registry.add("amanahfi.cbdc.journeys.india-bridge.poc-status", () -> "POC_SIMULATION_ACTIVE");
    }

    @Autowired
    private CbdcIndiaBridgeSettlementService service;

    @Autowired
    private CbdcIndiaBridgeTransactionalSteps txSteps;

    @Autowired
    private CbdcIndiaBridgeController controller;

    @Autowired
    private CbdcIndiaBridgeProperties properties;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @Autowired
    private CbdcLedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private EntityManagerFactory emf;

    @BeforeEach
    void resetDefaults() {
        properties.setEnabled(true);
        properties.setDryRun(true);
        properties.setPocStatus(CbdcIndiaBridgePocStatus.POC_SIMULATION_ACTIVE);
        properties.setFxRateBps(228_500L);
        properties.setQuoteTtlSeconds(120L);
        properties.setHitlAmountThresholdMinor(1_000_000L);
        properties.setRolloutPercent(100);
        properties.setMaxQueriesPerSettle(16);
        properties.setMaxLatencyMs(2_000L);
        properties.setOnboardedIndiaBanks(List.of("IN-SBI-01", "IN-HDFC-01", "IN-ICICI-01"));
        properties.setSanctionedParticipants(List.of("IN-SANCTIONED-BANK", "EINR-SANCTIONED-WAL"));
    }

    @Test
    void domainValidationFxQuoteAndPropertiesCoverAllGovernanceAndErrorBranches() throws Exception {
        assertThatThrownBy(() -> new CbdcIndiaBridgeCorridor("UAE-XX", "CBUAE", "RBI", "AED", "INR", 100L, Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcIndiaBridgeCorridor("UAE-IN", "CBUAE", "RBI", "AED", "INR", 0L, Set.of()))
                .isInstanceOf(IllegalArgumentException.class);

        CbdcIndiaBridgeCorridor corridor = CbdcIndiaBridgeCorridor.uaeToIndiaRbi(1L);
        assertThatThrownBy(() -> corridor.validateCorridorAndCurrencies("UAE-CN", "RBI", "AED", "INR"))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class);
        assertThatThrownBy(() -> corridor.validateCorridorAndCurrencies("UAE-IN", "PBOC", "AED", "INR"))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class);
        assertThatThrownBy(() -> corridor.validateCorridorAndCurrencies("UAE-IN", "RBI", "USD", "INR"))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class);
        assertThatThrownBy(() -> corridor.convertAedToInrMinor(BigInteger.ZERO))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class);
        assertThatThrownBy(() -> corridor.convertAedToInrMinor(BigInteger.ONE))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .hasMessageContaining("positive");
        assertThatThrownBy(() -> corridor.issueFxQuote(" ", BigInteger.valueOf(100_00L), Instant.now(), 60))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class);
        assertThatThrownBy(() -> corridor.issueFxQuote("Q1", BigInteger.valueOf(100_00L), Instant.now(), 0))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class);

        CbdcIndiaBridgeCorridor validCorridor = CbdcIndiaBridgeCorridor.uaeToIndiaRbi(228_500L);
        Instant t0 = Instant.parse("2026-12-31T00:00:00Z");
        CbdcIndiaBridgeFxQuote quote = validCorridor.issueFxQuote("Q-OK", BigInteger.valueOf(100_00L), t0, 60L);
        assertThatThrownBy(() -> quote.assertValidFor(BigInteger.valueOf(100_00L), t0.plusSeconds(61)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("india_bridge_fx_quote_expired");
        assertThatThrownBy(() -> quote.assertValidFor(BigInteger.valueOf(200_00L), t0.plusSeconds(10)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("india_bridge_fx_quote_amount_mismatch");

        assertThatThrownBy(() -> CbdcIndiaBridgePocStatus.SUSPENDED_CIRCUIT_BREAKER.assertSimulationPermitted())
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("india_bridge_corridor_suspended");
        assertThat(CbdcIndiaBridgePocStatus.POC_SIMULATION_ACTIVE.isSimulationPermitted()).isTrue();

        assertThat(CbdcIndiaBridgeControlState.REVERSED.canTransitionTo(CbdcIndiaBridgeControlState.SETTLED)).isFalse();
        assertThat(CbdcIndiaBridgeControlState.SETTLED.canTransitionTo(null)).isFalse();

        CbdcIndiaBridgeProperties p = new CbdcIndiaBridgeProperties();
        p.setDryRun(false);
        p.setCorridorBaseUrl("https://bridge.rbi.org.in");
        p.setMtlsEnabled(true);
        p.setConnectTimeoutMs(1500);
        p.setReadTimeoutMs(4000);
        p.setPocStatus(null);
        p.setOnboardedIndiaBanks(null);
        p.setSanctionedParticipants(null);
        assertThat(p.isLiveTransportConfigValid()).isTrue();
        assertThat(p.getConnectTimeoutMs()).isEqualTo(1500);
        assertThat(p.getReadTimeoutMs()).isEqualTo(4000);
        assertThat(p.getPocStatus()).isEqualTo(CbdcIndiaBridgePocStatus.ANNOUNCED_POC_SPEC_PENDING);

        DryRunIndiaBridgeSanctionsAdapter sanctions = new DryRunIndiaBridgeSanctionsAdapter(properties);
        assertThat(sanctions.screen("IN-SANCTIONED-BANK", "EINR-1").hit()).isTrue();
        assertThat(sanctions.screen("IN-SBI-01", "EINR-SANCTIONED-WAL").hit()).isTrue();
        assertThat(sanctions.screen("IN-SBI-01", "EINR-CLEAN").hit()).isFalse();
    }

    @Test
    void sagaCompensationKillSwitchRolloutExpiredQuoteAndHitlRejectionAreCovered() throws Exception {
        String walletId = "W-IN-SAGA-" + UUID.randomUUID().toString().substring(0, 8);
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("op-in-1"),
                walletId,
                "LFI-FAB",
                "DEP-" + walletId,
                CbdcWalletTier.TIER_4,
                "AED",
                CbdcWalletTier.TIER_4.offlineCapMinor()
        );
        wallet.fundWithReverseWaterfall(BigInteger.valueOf(20_000_00L), BigInteger.valueOf(100_000_00L));
        walletRepository.save(wallet);

        // 1. Kill switch disabled -> 503
        properties.setEnabled(false);
        assertThatThrownBy(() -> service.initiateAndSettle(cmd("IDEM-KILL-1", walletId, "IN-SBI-01", "EINR-1", 100_00L, null, null, null)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("india_bridge_corridor_disabled");
        properties.setEnabled(true);

        // 2. Rollout 0% -> 503
        properties.setRolloutPercent(0);
        assertThatThrownBy(() -> service.initiateAndSettle(cmd("IDEM-ROLL-1", walletId, "IN-SBI-01", "EINR-1", 100_00L, null, null, null)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("india_bridge_rollout_excluded");
        properties.setRolloutPercent(100);

        // 3. Expired FX quote -> 422
        assertThatThrownBy(() -> service.initiateAndSettle(cmd(
                "IDEM-EXPQ-1", walletId, "IN-SBI-01", "EINR-1", 100_00L,
                "fxq-exp-1", 228_500L, Instant.now().minusSeconds(30))))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("india_bridge_fx_quote_expired");

        // 4. Mismatched FX rate -> 422
        assertThatThrownBy(() -> service.initiateAndSettle(cmd(
                "IDEM-BADFX-1", walletId, "IN-SBI-01", "EINR-1", 100_00L,
                "fxq-bad-1", 999_999L, Instant.now().plusSeconds(60))))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("india_bridge_fx_rate_mismatch");

        // 5. Non-dry-run with valid mTLS config triggers gateway fail-closed AFTER booking -> automatic saga compensation refunds wallet!
        properties.setDryRun(false);
        properties.setCorridorBaseUrl("https://bridge.rbi.org.in");
        properties.setMtlsEnabled(true);
        String compKey = "IDEM-COMP-" + UUID.randomUUID().toString().substring(0, 8);
        assertThatThrownBy(() -> service.initiateAndSettle(cmd(compKey, walletId, "IN-SBI-01", "EINR-1", 500_00L, null, null, null)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("india_bridge_corridor_unavailable");
        CbdcIndiaBridgeSettlement compensated = service.getSettlement(compKey);
        assertThat(compensated.controlState()).isEqualTo(CbdcIndiaBridgeControlState.REVERSED);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(20_000_00L));
        List<CbdcLedgerEntry> entries = ledgerEntryRepository.findByWalletIdOrderByOccurredAtDesc(walletId);
        assertThat(entries).extracting(CbdcLedgerEntry::entryType)
                .contains(CbdcLedgerEntry.EntryType.INDIA_BRIDGE_DEBIT, CbdcLedgerEntry.EntryType.INDIA_BRIDGE_REVERSAL_CREDIT);
        // Idempotent compensation replay returns existing REVERSED record without double-crediting
        CbdcIndiaBridgeSettlement replayComp = txSteps.compensateOrRejectToReversed(compKey, "op-in-1", "RETRY", "aud-retry");
        assertThat(replayComp.controlState()).isEqualTo(CbdcIndiaBridgeControlState.REVERSED);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(20_000_00L));
        properties.setDryRun(true);

        // 6. Sanctions watchlist hold + compliance officer REJECT transitions INITIATED -> REVERSED with zero debit
        String sanctKey = "IDEM-SANCT-" + UUID.randomUUID().toString().substring(0, 8);
        var held = service.initiateAndSettle(cmd(sanctKey, walletId, "IN-SBI-01", "EINR-SANCTIONED-WAL", 200_00L, null, null, null));
        assertThat(held.settlement().controlState()).isEqualTo(CbdcIndiaBridgeControlState.INITIATED);
        assertThat(held.settlement().complianceScreeningStatus()).isEqualTo("SANCTIONS_HIT");

        assertThatThrownBy(() -> service.reviewHeldSettlement(new CbdcIndiaBridgeSettlementService.ReviewSettlementCommand(
                sanctKey, "INVALID_DECISION", "bad", "officer-2", null)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class);

        CbdcIndiaBridgeSettlement rejected = service.reviewHeldSettlement(
                new CbdcIndiaBridgeSettlementService.ReviewSettlementCommand(
                        sanctKey, "REJECT", "SANCTIONS_CONFIRMED", "officer-2", null));
        assertThat(rejected.controlState()).isEqualTo(CbdcIndiaBridgeControlState.REVERSED);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(20_000_00L));
        assertThatThrownBy(() -> service.initiateAndSettle(cmd(" ", walletId, "IN-SBI-01", "EINR-1", 100_00L, null, null, null)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("invalid_idempotency_key");
        assertThatThrownBy(() -> service.initiateAndSettle(cmd("IDEM-NOWALREF", walletId, "IN-SBI-01", " ", 100_00L, null, null, null)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("invalid_counterparty_wallet");
        assertThatThrownBy(() -> service.initiateAndSettle(cmd("IDEM-MISWAL", "NO-SUCH-WALLET", "IN-SBI-01", "EINR-1", 100_00L, null, null, null)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("wallet_not_found");
        assertThatThrownBy(() -> service.initiateAndSettle(cmd("IDEM-INSUF", walletId, "IN-SBI-01", "EINR-1", 99_000_000L, null, null, null)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("insufficient_cbdc_balance");
        assertThatThrownBy(() -> service.listByCorridor("UAE-INVALID", null, null, 10))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class);
        assertThatThrownBy(() -> service.getSettlement("NON-EXISTENT-INDIA-ID"))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class);

        CbdcLedgerWallet savedWallet = walletRepository.findById(walletId).orElseThrow();
        savedWallet.freeze("COMPLIANCE_HOLD");
        walletRepository.save(savedWallet);
        assertThatThrownBy(() -> service.initiateAndSettle(cmd("IDEM-FROZEN", walletId, "IN-SBI-01", "EINR-1", 100_00L, null, null, null)))
                .isInstanceOf(CbdcIndiaBridgeBusinessException.class)
                .extracting(ex -> ((CbdcIndiaBridgeBusinessException) ex).code())
                .isEqualTo("wallet_frozen");
    }

    @Test
    void controllerEndpointsKeysetPaginationAndSqlIoLatencyBudgetsAreEnforced() throws Exception {
        String walletId = "W-IN-BUDGET-" + UUID.randomUUID().toString().substring(0, 8);
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("op-budget"),
                walletId,
                "LFI-FAB",
                "DEP-" + walletId,
                CbdcWalletTier.TIER_4,
                "AED",
                CbdcWalletTier.TIER_4.offlineCapMinor()
        );
        wallet.fundWithReverseWaterfall(BigInteger.valueOf(30_000_00L), BigInteger.valueOf(100_000_00L));
        walletRepository.save(wallet);

        VerifiedPrincipal principal = new VerifiedPrincipal(
                "op-budget",
                "jkt-1",
                Set.of("cbdc:india.bridge.settle", "cbdc:india.bridge.read"),
                List.of(
                        new SimpleGrantedAuthority("ROLE_cbdc-operator"),
                        new SimpleGrantedAuthority("SCOPE_cbdc:india.bridge.settle"),
                        new SimpleGrantedAuthority("SCOPE_cbdc:india.bridge.read")
                )
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
        try {
            var quoteResp = controller.requestFxQuote(
                    principal,
                    UUID.randomUUID().toString(),
                    null,
                    new CbdcIndiaBridgeController.IndiaBridgeQuoteRequest(
                            "UAE-IN", BigInteger.valueOf(1_000_00L), "AED", "INR")
            );
            assertThat(quoteResp.getBody()).isNotNull();

            Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
            stats.clear();
            long startNs = System.nanoTime();

            String settleKey1 = "IDEM-BUD-1-" + UUID.randomUUID().toString().substring(0, 8);
            var settleResp = controller.initiateSettlement(
                    principal,
                    settleKey1,
                    UUID.randomUUID().toString(),
                    null,
                    new CbdcIndiaBridgeController.IndiaBridgeSettleRequest(
                            "UAE-IN", "RBI", "IN-SBI-01", walletId, "EINR-BUD-1",
                            BigInteger.valueOf(1_000_00L), "AED", "INR",
                            quoteResp.getBody().quoteId(),
                            quoteResp.getBody().fxRateBps(),
                            Instant.parse(quoteResp.getBody().expiresAt())
                    )
            );
            long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
            long sqlStatements = stats.getPrepareStatementCount();

            assertThat(settleResp.getBody()).isNotNull();
            assertThat(settleResp.getBody().controlState()).isEqualTo("SETTLED");
            // Enforce per-endpoint SQL query & latency budgets from single validated config loader
            assertThat(sqlStatements)
                    .as("Per-endpoint SQL query count (%s) must stay within configured budget (%s)",
                            sqlStatements, properties.getMaxQueriesPerSettle())
                    .isLessThanOrEqualTo(properties.getMaxQueriesPerSettle());
            assertThat(elapsedMs)
                    .as("Per-endpoint settlement latency (%s ms) must stay within configured budget (%s ms)",
                            elapsedMs, properties.getMaxLatencyMs())
                    .isLessThanOrEqualTo(properties.getMaxLatencyMs());

            String settleKey2 = "IDEM-BUD-2-" + UUID.randomUUID().toString().substring(0, 8);
            controller.initiateSettlement(
                    principal,
                    settleKey2,
                    UUID.randomUUID().toString(),
                    null,
                    new CbdcIndiaBridgeController.IndiaBridgeSettleRequest(
                            "UAE-IN", "RBI", "IN-HDFC-01", walletId, "EINR-BUD-2",
                            BigInteger.valueOf(500_00L), "AED", "INR",
                            null, null, null
                    )
            );

            assertThat(controller.getSettlement(settleKey1, UUID.randomUUID().toString()).getBody()).isNotNull();
            var page1 = controller.listSettlements(UUID.randomUUID().toString(), "UAE-IN", null, null, 1).getBody();
            assertThat(page1).isNotNull();
            assertThat(page1.items()).hasSize(1);
            var page2 = controller.listSettlements(
                    UUID.randomUUID().toString(),
                    "UAE-IN",
                    Instant.parse(page1.nextCursorCreatedAt()),
                    page1.nextCursorSettlementId(),
                    5
            ).getBody();
            assertThat(page2).isNotNull();
            assertThat(page2.items()).isNotEmpty();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static CbdcIndiaBridgeSettlementService.InitiateSettlementCommand cmd(
            String idemKey,
            String walletId,
            String bank,
            String einrRef,
            long amountMinor,
            String quoteId,
            Long quotedRate,
            Instant quoteExp
    ) {
        return new CbdcIndiaBridgeSettlementService.InitiateSettlementCommand(
                idemKey,
                "UAE-IN",
                "RBI",
                bank,
                walletId,
                einrRef,
                BigInteger.valueOf(amountMinor),
                "AED",
                "INR",
                quoteId,
                quotedRate,
                quoteExp,
                "op-in-1",
                null
        );
    }

    private static KeyPair generateRsa() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            return gen.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
