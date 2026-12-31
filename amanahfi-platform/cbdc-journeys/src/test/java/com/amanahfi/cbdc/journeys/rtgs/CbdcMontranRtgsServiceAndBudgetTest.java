package com.amanahfi.cbdc.journeys.rtgs;

import com.amanahfi.cbdc.journeys.CbdcJourneysApplication;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.rtgs.application.CbdcMontranRtgsService;
import com.amanahfi.cbdc.journeys.rtgs.application.CbdcMontranRtgsTransactionalSteps;
import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsControlState;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsInstruction;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsLiquidityRail;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsOperationType;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsReadinessStatus;
import com.amanahfi.cbdc.journeys.rtgs.infrastructure.adapter.in.web.CbdcMontranRtgsController;
import com.amanahfi.cbdc.journeys.rtgs.infrastructure.config.CbdcMontranRtgsProperties;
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
class CbdcMontranRtgsServiceAndBudgetTest {

    private static final KeyPair RSA_KEYPAIR = generateRsa();

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @DynamicPropertySource
    static void configureProps(DynamicPropertyRegistry registry) {
        String spki = Base64.getEncoder().encodeToString(RSA_KEYPAIR.getPublic().getEncoded());
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:cbdc_rtgs_unit_int;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
        registry.add("amanahfi.cbdc.journeys.security.trusted-public-keys-spki.k1", () -> spki);
        registry.add("amanahfi.cbdc.journeys.security.expected-issuer", () -> "https://auth.cbdc.internal");
        registry.add("amanahfi.cbdc.journeys.security.expected-audience", () -> "cbdc-journeys");
        registry.add("amanahfi.cbdc.journeys.montran-rtgs.enabled", () -> "true");
        registry.add("amanahfi.cbdc.journeys.montran-rtgs.dry-run", () -> "true");
        registry.add("amanahfi.cbdc.journeys.montran-rtgs.readiness-status", () -> "SANDBOX_READINESS_ACTIVE");
    }

    @Autowired
    private CbdcMontranRtgsService service;

    @Autowired
    private CbdcMontranRtgsTransactionalSteps txSteps;

    @Autowired
    private CbdcMontranRtgsController controller;

    @Autowired
    private CbdcMontranRtgsProperties properties;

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
        properties.setReadinessStatus(CbdcRtgsReadinessStatus.SANDBOX_READINESS_ACTIVE);
        properties.setMaxSingleOperationMinor(50_000_000_000L);
        properties.setDualControlThresholdMinor(500_000_000L);
        properties.setRolloutPercent(100);
        properties.setMaxQueriesPerOperation(16);
        properties.setMaxLatencyMs(2_000L);
        properties.setOnboardedLfiBics(List.of("NBADAEAAXXX", "EBILAEADXXX", "ADCBAAEAXXX", "LFI-FAB", "LFI-ENBD"));
    }

    @Test
    void domainValidationReadinessStatusesAndPropertiesCoverAllBranches() throws Exception {
        assertThatThrownBy(() -> new CbdcRtgsLiquidityRail("OTHER", "CBUAE", "AED", "pacs.009.001.10", BigInteger.TEN, Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcRtgsLiquidityRail("CBUAE-MONTRAN-RTGS", "CBUAE", "AED", "pacs.009.001.10", BigInteger.ZERO, Set.of()))
                .isInstanceOf(IllegalArgumentException.class);

        CbdcRtgsLiquidityRail rail = CbdcRtgsLiquidityRail.cbuaeMontran(BigInteger.valueOf(1_000_00L));
        assertThatThrownBy(() -> rail.validatePlatformAndCurrency("SWIFT", "AED"))
                .isInstanceOf(CbdcRtgsBusinessException.class);
        assertThatThrownBy(() -> rail.validatePlatformAndCurrency("CBUAE-MONTRAN-RTGS", "USD"))
                .isInstanceOf(CbdcRtgsBusinessException.class);
        assertThatThrownBy(() -> rail.validateAmount(BigInteger.valueOf(2_000_00L)))
                .isInstanceOf(CbdcRtgsBusinessException.class)
                .extracting(ex -> ((CbdcRtgsBusinessException) ex).code())
                .isEqualTo("rtgs_amount_exceeds_rail_limit");

        assertThat(CbdcRtgsOperationType.parse("mint-issuance")).isEqualTo(CbdcRtgsOperationType.MINT_ISSUANCE);
        assertThat(CbdcRtgsOperationType.parse("HIGH_VALUE_LIQUIDITY_TRANSFER").debitsCbdcWalletBeforeDispatch()).isTrue();
        assertThatThrownBy(() -> CbdcRtgsOperationType.parse(" "))
                .isInstanceOf(CbdcRtgsBusinessException.class);
        assertThatThrownBy(() -> CbdcRtgsOperationType.parse("UNKNOWN_OP"))
                .isInstanceOf(CbdcRtgsBusinessException.class);

        assertThatThrownBy(() -> CbdcRtgsReadinessStatus.SUSPENDED_CIRCUIT_BREAKER.assertOperationPermitted())
                .isInstanceOf(CbdcRtgsBusinessException.class)
                .extracting(ex -> ((CbdcRtgsBusinessException) ex).code())
                .isEqualTo("rtgs_montran_suspended");
        assertThat(CbdcRtgsReadinessStatus.PRODUCTION_LIVE_APPROVED.isOperationPermitted()).isTrue();
        assertThat(CbdcRtgsControlState.REVERSED.canTransitionTo(CbdcRtgsControlState.SETTLED)).isFalse();
        assertThat(CbdcRtgsControlState.SETTLED.canTransitionTo(null)).isFalse();

        CbdcMontranRtgsProperties p = new CbdcMontranRtgsProperties();
        p.setDryRun(false);
        p.setRtgsBaseUrl("https://rtgs.cbuae.gov.ae");
        p.setMtlsEnabled(true);
        p.setConnectTimeoutMs(1500);
        p.setReadTimeoutMs(4000);
        p.setReadinessStatus(null);
        p.setOnboardedLfiBics(null);
        assertThat(p.isLiveTransportConfigValid()).isTrue();
        assertThat(p.getConnectTimeoutMs()).isEqualTo(1500);
        assertThat(p.getReadTimeoutMs()).isEqualTo(4000);
        assertThat(p.getReadinessStatus()).isEqualTo(CbdcRtgsReadinessStatus.AGREEMENT_SIGNED_SPEC_PENDING);
    }

    @Test
    void dd01BurnSagaCompensationMintNoPhantomCreditKillSwitchAndDualControlRejectAreCovered() throws Exception {
        String walletId = "W-RTGS-SAGA-" + UUID.randomUUID().toString().substring(0, 8);
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("op-rtgs-1"),
                walletId,
                "LFI-FAB",
                "DEP-" + walletId,
                CbdcWalletTier.TIER_4,
                "AED",
                CbdcWalletTier.TIER_4.offlineCapMinor()
        );
        wallet.fundWithReverseWaterfall(BigInteger.valueOf(50_000_00L), BigInteger.valueOf(500_000_00L));
        walletRepository.save(wallet);

        // 1. Kill switch disabled -> 503
        properties.setEnabled(false);
        assertThatThrownBy(() -> service.submitInstruction(cmd("RTGS-KILL-1", "MINT_ISSUANCE", walletId, "NBADAEAAXXX", "RES-1", 100_00L)))
                .isInstanceOf(CbdcRtgsBusinessException.class)
                .extracting(ex -> ((CbdcRtgsBusinessException) ex).code())
                .isEqualTo("rtgs_montran_disabled");
        properties.setEnabled(true);

        // 2. Rollout 0% -> 503
        properties.setRolloutPercent(0);
        assertThatThrownBy(() -> service.submitInstruction(cmd("RTGS-ROLL-1", "MINT_ISSUANCE", walletId, "NBADAEAAXXX", "RES-1", 100_00L)))
                .isInstanceOf(CbdcRtgsBusinessException.class)
                .extracting(ex -> ((CbdcRtgsBusinessException) ex).code())
                .isEqualTo("rtgs_montran_rollout_excluded");
        properties.setRolloutPercent(100);

        // 3. Non-dry-run with live mTLS config -> gateway fails closed -> BURN_REDEMPTION auto-compensates refunding AED!
        properties.setDryRun(false);
        properties.setRtgsBaseUrl("https://rtgs.cbuae.gov.ae");
        properties.setMtlsEnabled(true);
        String burnCompKey = "RTGS-BCOMP-" + UUID.randomUUID().toString().substring(0, 8);
        assertThatThrownBy(() -> service.submitInstruction(cmd(burnCompKey, "BURN_REDEMPTION", walletId, "NBADAEAAXXX", "RES-1", 5_000_00L)))
                .isInstanceOf(CbdcRtgsBusinessException.class)
                .extracting(ex -> ((CbdcRtgsBusinessException) ex).code())
                .isEqualTo("rtgs_montran_unavailable");
        CbdcRtgsInstruction burnComp = service.getInstruction(burnCompKey);
        assertThat(burnComp.controlState()).isEqualTo(CbdcRtgsControlState.REVERSED);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(50_000_00L));
        List<CbdcLedgerEntry> entries = ledgerEntryRepository.findByWalletIdOrderByOccurredAtDesc(walletId);
        assertThat(entries).extracting(CbdcLedgerEntry::entryType)
                .contains(CbdcLedgerEntry.EntryType.RTGS_BURN_DEBIT, CbdcLedgerEntry.EntryType.RTGS_REVERSAL_CREDIT);

        // 4. Non-dry-run MINT_ISSUANCE failure -> zero phantom mint, REVERSED
        String mintCompKey = "RTGS-MCOMP-" + UUID.randomUUID().toString().substring(0, 8);
        assertThatThrownBy(() -> service.submitInstruction(cmd(mintCompKey, "MINT_ISSUANCE", walletId, "NBADAEAAXXX", "RES-1", 5_000_00L)))
                .isInstanceOf(CbdcRtgsBusinessException.class);
        assertThat(service.getInstruction(mintCompKey).controlState()).isEqualTo(CbdcRtgsControlState.REVERSED);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(50_000_00L));
        // Idempotent compensation replay
        assertThat(txSteps.compensateOrRejectToReversed(burnCompKey, "op-rtgs-1", "RETRY", "aud-r").controlState())
                .isEqualTo(CbdcRtgsControlState.REVERSED);
        properties.setDryRun(true);

        // 5. Dual-control hold + compliance REJECT -> REVERSED with zero balance movement
        String holdKey = "RTGS-HOLD-" + UUID.randomUUID().toString().substring(0, 8);
        var held = service.submitInstruction(cmd(holdKey, "MINT_ISSUANCE", walletId, "NBADAEAAXXX", "RES-1", 600_000_000L));
        assertThat(held.instruction().controlState()).isEqualTo(CbdcRtgsControlState.INITIATED);
        assertThatThrownBy(() -> service.reviewHeldInstruction(
                new CbdcMontranRtgsService.ReviewRtgsInstructionCommand(holdKey, "BAD", "nope", "checker-1", null)))
                .isInstanceOf(CbdcRtgsBusinessException.class);
        CbdcRtgsInstruction rejected = service.reviewHeldInstruction(
                new CbdcMontranRtgsService.ReviewRtgsInstructionCommand(holdKey, "REJECT", "TREASURY_DECLINED", "checker-1", null));
        assertThat(rejected.controlState()).isEqualTo(CbdcRtgsControlState.REVERSED);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(50_000_00L));

        // 6. Fail-closed validations
        assertThatThrownBy(() -> service.submitInstruction(cmd(" ", "MINT_ISSUANCE", walletId, "NBADAEAAXXX", "RES-1", 100_00L)))
                .isInstanceOf(CbdcRtgsBusinessException.class);
        assertThatThrownBy(() -> service.submitInstruction(cmd("RTGS-NORES", "MINT_ISSUANCE", walletId, "NBADAEAAXXX", " ", 100_00L)))
                .isInstanceOf(CbdcRtgsBusinessException.class);
        assertThatThrownBy(() -> service.submitInstruction(cmd("RTGS-NOWAL", "MINT_ISSUANCE", "NO-WAL", "NBADAEAAXXX", "RES-1", 100_00L)))
                .isInstanceOf(CbdcRtgsBusinessException.class);
        assertThatThrownBy(() -> service.submitInstruction(cmd("RTGS-INSUF", "BURN_REDEMPTION", walletId, "NBADAEAAXXX", "RES-1", 99_000_00L)))
                .isInstanceOf(CbdcRtgsBusinessException.class)
                .extracting(ex -> ((CbdcRtgsBusinessException) ex).code())
                .isEqualTo("insufficient_cbdc_balance");
        assertThatThrownBy(() -> service.listByPlatform("BAD-PLATFORM", null, null, 10))
                .isInstanceOf(CbdcRtgsBusinessException.class);
        assertThatThrownBy(() -> service.getInstruction("NO-SUCH-RTGS"))
                .isInstanceOf(CbdcRtgsBusinessException.class);

        CbdcLedgerWallet savedWallet = walletRepository.findById(walletId).orElseThrow();
        savedWallet.freeze("COMPLIANCE_HOLD");
        walletRepository.save(savedWallet);
        assertThatThrownBy(() -> service.submitInstruction(cmd("RTGS-FRZ", "MINT_ISSUANCE", walletId, "NBADAEAAXXX", "RES-1", 100_00L)))
                .isInstanceOf(CbdcRtgsBusinessException.class)
                .extracting(ex -> ((CbdcRtgsBusinessException) ex).code())
                .isEqualTo("wallet_frozen");
    }

    @Test
    void controllerEndpointsKeysetPaginationAndSqlIoLatencyBudgetsAreEnforced() throws Exception {
        String walletId = "W-RTGS-BUD-" + UUID.randomUUID().toString().substring(0, 8);
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("op-rtgs-bud"),
                walletId,
                "LFI-FAB",
                "DEP-" + walletId,
                CbdcWalletTier.TIER_4,
                "AED",
                CbdcWalletTier.TIER_4.offlineCapMinor()
        );
        wallet.fundWithReverseWaterfall(BigInteger.valueOf(40_000_00L), BigInteger.valueOf(500_000_00L));
        walletRepository.save(wallet);

        VerifiedPrincipal principal = new VerifiedPrincipal(
                "op-rtgs-bud",
                "jkt-rtgs-1",
                Set.of("cbdc:rtgs.montran.execute", "cbdc:rtgs.montran.read"),
                List.of(
                        new SimpleGrantedAuthority("ROLE_cbdc-operator"),
                        new SimpleGrantedAuthority("SCOPE_cbdc:rtgs.montran.execute"),
                        new SimpleGrantedAuthority("SCOPE_cbdc:rtgs.montran.read")
                )
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
        try {
            assertThat(controller.getReadiness(UUID.randomUUID().toString()).getBody()).isNotNull();

            Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
            stats.clear();
            long startNs = System.nanoTime();

            String k1 = "RTGS-BUD-1-" + UUID.randomUUID().toString().substring(0, 8);
            var resp1 = controller.submitInstruction(
                    principal,
                    k1,
                    UUID.randomUUID().toString(),
                    null,
                    new CbdcMontranRtgsController.RtgsInstructionRequest(
                            "CBUAE-MONTRAN-RTGS",
                            "MINT_ISSUANCE",
                            "NBADAEAAXXX",
                            walletId,
                            "RTGS-RES-FAB-01",
                            BigInteger.valueOf(10_000_00L),
                            "AED"
                    )
            );
            long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
            long sqlStatements = stats.getPrepareStatementCount();

            assertThat(resp1.getBody()).isNotNull();
            assertThat(resp1.getBody().controlState()).isEqualTo("SETTLED");
            assertThat(sqlStatements)
                    .as("Per-endpoint SQL query count (%s) must stay within configured budget (%s)",
                            sqlStatements, properties.getMaxQueriesPerOperation())
                    .isLessThanOrEqualTo(properties.getMaxQueriesPerOperation());
            assertThat(elapsedMs)
                    .as("Per-endpoint RTGS settlement latency (%s ms) must stay within configured budget (%s ms)",
                            elapsedMs, properties.getMaxLatencyMs())
                    .isLessThanOrEqualTo(properties.getMaxLatencyMs());

            String k2 = "RTGS-BUD-2-" + UUID.randomUUID().toString().substring(0, 8);
            controller.submitInstruction(
                    principal,
                    k2,
                    UUID.randomUUID().toString(),
                    null,
                    new CbdcMontranRtgsController.RtgsInstructionRequest(
                            "CBUAE-MONTRAN-RTGS",
                            "HIGH_VALUE_LIQUIDITY_TRANSFER",
                            "EBILAEADXXX",
                            walletId,
                            "RTGS-RES-ENBD-01",
                            BigInteger.valueOf(5_000_00L),
                            "AED"
                    )
            );

            assertThat(controller.getInstruction(k1, UUID.randomUUID().toString()).getBody()).isNotNull();
            var page1 = controller.listInstructions(UUID.randomUUID().toString(), "CBUAE-MONTRAN-RTGS", null, null, 1).getBody();
            assertThat(page1).isNotNull();
            assertThat(page1.items()).hasSize(1);
            var page2 = controller.listInstructions(
                    UUID.randomUUID().toString(),
                    "CBUAE-MONTRAN-RTGS",
                    Instant.parse(page1.nextCursorCreatedAt()),
                    page1.nextCursorInstructionId(),
                    5
            ).getBody();
            assertThat(page2).isNotNull();
            assertThat(page2.items()).isNotEmpty();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static CbdcMontranRtgsService.SubmitRtgsInstructionCommand cmd(
            String idemKey,
            String opType,
            String walletId,
            String bic,
            String reserveRef,
            long amountMinor
    ) {
        return new CbdcMontranRtgsService.SubmitRtgsInstructionCommand(
                idemKey,
                "CBUAE-MONTRAN-RTGS",
                opType,
                bic,
                walletId,
                reserveRef,
                BigInteger.valueOf(amountMinor),
                "AED",
                "op-rtgs-1",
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
