package com.amanahfi.cbdc.journeys.timeout;

import com.amanahfi.cbdc.journeys.CbdcJourneysApplication;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcDepositAccountRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.timeout.application.CbdcSettlementTimeoutService;
import com.amanahfi.cbdc.journeys.timeout.domain.exception.CbdcTimeoutSweepBusinessException;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlementState;
import com.amanahfi.cbdc.journeys.timeout.infrastructure.adapter.in.web.CbdcSettlementTimeoutController;
import com.amanahfi.cbdc.journeys.timeout.infrastructure.config.CbdcTimeoutSweepProperties;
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
class CbdcSettlementTimeoutServiceAndBudgetTest {

    private static final KeyPair RSA_KEYPAIR = generateRsa();

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @DynamicPropertySource
    static void configureProps(DynamicPropertyRegistry registry) {
        String spki = Base64.getEncoder().encodeToString(RSA_KEYPAIR.getPublic().getEncoded());
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:cbdc_timeout_unit_int;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
        registry.add("amanahfi.cbdc.journeys.security.trusted-public-keys-spki.k1", () -> spki);
        registry.add("amanahfi.cbdc.journeys.security.expected-issuer", () -> "https://auth.cbdc.internal");
        registry.add("amanahfi.cbdc.journeys.security.expected-audience", () -> "cbdc-journeys");
        registry.add("amanahfi.cbdc.journeys.timeout-sweep.enabled", () -> "true");
    }

    @Autowired
    private CbdcSettlementTimeoutService service;

    @Autowired
    private CbdcSettlementTimeoutController controller;

    @Autowired
    private CbdcTimeoutSweepProperties properties;

    @Autowired
    private CbdcLedgerWalletRepository walletRepository;

    @Autowired
    private CbdcDepositAccountRepository depositAccountRepository;

    @Autowired
    private CbdcLedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private EntityManagerFactory emf;

    @BeforeEach
    void resetDefaults() {
        properties.setEnabled(true);
        properties.setDefaultTimeoutSeconds(300L);
        properties.setMaxTimeoutSeconds(86_400L);
        properties.setMaxBatchSize(50);
        properties.setRolloutPercent(100);
    }

    @Test
    void finalizeBeforeTimeoutBatchSweepReverseWaterfallAndSqlIoBudgetsHold() throws Exception {
        // Tier 1 wallet (maxHoldingMinor = 50,000 fils = 500.00 AED) with linked deposit to test reverse-waterfall sweep-back
        String w1 = "W-RW-" + UUID.randomUUID().toString().substring(0, 8);
        String dep1 = "DEP-" + w1;
        depositAccountRepository.save(CbdcDepositAccount.open(dep1, "LFI-FAB", "AED", BigInteger.valueOf(100_000L)));
        CbdcLedgerWallet tier1Wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("op-1"), w1, "LFI-FAB", dep1,
                CbdcWalletTier.TIER_1, "AED", CbdcWalletTier.TIER_1.offlineCapMinor());
        tier1Wallet.fundWithReverseWaterfall(BigInteger.valueOf(45_000L), BigInteger.valueOf(50_000L));
        walletRepository.save(tier1Wallet);

        // Book expired 30,000 fils escrow (wallet drops 45,000 -> 15,000), then top wallet back to 40,000 before sweep-back
        String kExpired = "ESC-RW-" + UUID.randomUUID().toString().substring(0, 8);
        service.initiateAndBookEscrow(new CbdcSettlementTimeoutService.BookEscrowCommand(
                kExpired, w1, "MERCH-1", BigInteger.valueOf(30_000L), "AED", null,
                Instant.now().minusSeconds(120), "op-1", null
        ));
        // Finalizing expired escrow must fail closed with 409 settlement_timeout_expired
        assertThatThrownBy(() -> service.finalizeSettlement(kExpired, "op-1", null))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code())
                .isEqualTo("settlement_timeout_expired");

        // Top up wallet by 25,000 fils -> balance = 40,000; sweeping back 30,000 exceeds 50,000 cap by 20,000 -> swept to deposit!
        CbdcLedgerWallet reload = walletRepository.findById(w1).orElseThrow();
        reload.fundWithReverseWaterfall(BigInteger.valueOf(25_000L), BigInteger.valueOf(50_000L));
        walletRepository.save(reload);

        // Batch reconcile sweeps expired escrow and proves reverse-waterfall + liquidity conservation
        VerifiedPrincipal operator = new VerifiedPrincipal(
                "op-1", "jkt", Set.of("cbdc:escrow.manage", "cbdc:escrow.sweep", "cbdc:escrow.read"),
                List.of(
                        new SimpleGrantedAuthority("ROLE_cbdc-operator"),
                        new SimpleGrantedAuthority("SCOPE_cbdc:escrow.manage"),
                        new SimpleGrantedAuthority("SCOPE_cbdc:escrow.sweep"),
                        new SimpleGrantedAuthority("SCOPE_cbdc:escrow.read")
                )
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(operator, null, operator.authorities()));
        try {
            var batchResp = controller.sweepExpiredAndReconcile(operator, "fapi-batch", null, 20).getBody();
            assertThat(batchResp).isNotNull();
            assertThat(batchResp.sweptInRunCount()).isGreaterThanOrEqualTo(1);
            assertThat(batchResp.expiredUnsweptCount()).isEqualTo(0L);
            assertThat(batchResp.balanced()).isTrue();

            assertThat(walletRepository.findById(w1).orElseThrow().getBalanceMinor())
                    .isEqualByComparingTo(BigInteger.valueOf(50_000L));
            assertThat(depositAccountRepository.findById(dep1).orElseThrow().getBalanceMinor())
                    .isEqualByComparingTo(BigInteger.valueOf(120_000L));

            List<CbdcLedgerEntry> entries = ledgerEntryRepository.findByWalletIdOrderByOccurredAtDesc(w1);
            assertThat(entries).extracting(CbdcLedgerEntry::entryType)
                    .contains(
                            CbdcLedgerEntry.EntryType.ESCROW_RESERVE_DEBIT,
                            CbdcLedgerEntry.EntryType.ESCROW_SWEEP_BACK_CREDIT,
                            CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT
                    );

            // Happy-path finalize before timeout + SQL I/O budget check
            String w2 = "W-FIN-" + UUID.randomUUID().toString().substring(0, 8);
            CbdcLedgerWallet unlinkedWallet = CbdcLedgerWallet.openOwnedAtLfi(
                    CbdcWalletOwner.of("op-1"), w2, "LFI-FAB", null,
                    CbdcWalletTier.TIER_4, "AED", CbdcWalletTier.TIER_4.offlineCapMinor());
            unlinkedWallet.fundWithReverseWaterfall(BigInteger.valueOf(500_000L), BigInteger.valueOf(500_000L));
            walletRepository.save(unlinkedWallet);

            Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
            stats.clear();
            String kFin = "ESC-FIN-" + UUID.randomUUID().toString().substring(0, 8);
            var booked = service.initiateAndBookEscrow(new CbdcSettlementTimeoutService.BookEscrowCommand(
                    kFin, w2, "MERCH-2", BigInteger.valueOf(50_000L), "AED", 300L, null, "op-1", null
            ));
            assertThat(booked.settlement().controlState()).isEqualTo(CbdcEscrowSettlementState.BOOKED);
            assertThat(stats.getPrepareStatementCount())
                    .as("Book escrow SQL statement budget must stay bounded (<= 12)")
                    .isLessThanOrEqualTo(12L);

            // Idempotent replay of booking returns 200 replay=true; mismatched payload returns 409
            var replay = service.initiateAndBookEscrow(new CbdcSettlementTimeoutService.BookEscrowCommand(
                    kFin, w2, "MERCH-2", BigInteger.valueOf(50_000L), "AED", 300L, null, "op-1", null
            ));
            assertThat(replay.idempotentReplay()).isTrue();

            assertThatThrownBy(() -> service.initiateAndBookEscrow(new CbdcSettlementTimeoutService.BookEscrowCommand(
                    kFin, w2, "MERCH-2", BigInteger.valueOf(60_000L), "AED", 300L, null, "op-1", null
            )))
                    .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                    .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code())
                    .isEqualTo("idempotency_conflict");

            var finalized = controller.finalizeEscrow(operator, kFin, "fapi-fin", null).getBody();
            assertThat(finalized).isNotNull();
            assertThat(finalized.controlState()).isEqualTo("SETTLED");
            assertThat(finalized.reconciled()).isTrue();

            // Unlinked wallet sweep-back path
            String kUnlinked = "ESC-UNL-" + UUID.randomUUID().toString().substring(0, 8);
            service.initiateAndBookEscrow(new CbdcSettlementTimeoutService.BookEscrowCommand(
                    kUnlinked, w2, "MERCH-3", BigInteger.valueOf(20_000L), "AED", null,
                    Instant.now().minusSeconds(30), "op-1", null
            ));
            var unlinkedSwept = service.sweepBackTimedOut(kUnlinked, null, "op-1", null);
            assertThat(unlinkedSwept.settlement().controlState()).isEqualTo(CbdcEscrowSettlementState.REVERSED);

            // Keyset reconciliation read SQL budget <= 2
            stats.clear();
            var page1 = controller.getReconciliation("fapi-rec-1", null, null, 1).getBody();
            assertThat(page1).isNotNull();
            assertThat(page1.items()).hasSize(1);
            assertThat(stats.getPrepareStatementCount()).as("Reconciliation query count <= 2").isLessThanOrEqualTo(2L);

            var page2 = controller.getReconciliation(
                    "fapi-rec-2",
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

    @Test
    void failClosedValidationKillSwitchRolloutAndFrozenWalletBranchesAreCovered() {
        String w = "W-ERR-" + UUID.randomUUID().toString().substring(0, 8);
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("op-1"), w, "LFI-FAB", null,
                CbdcWalletTier.TIER_4, "AED", CbdcWalletTier.TIER_4.offlineCapMinor());
        wallet.fundWithReverseWaterfall(BigInteger.valueOf(50_000L), BigInteger.valueOf(50_000L));
        walletRepository.save(wallet);

        // Invalid currency, amount, idempotency key, timeout bounds
        assertThatThrownBy(() -> service.initiateAndBookEscrow(
                new CbdcSettlementTimeoutService.BookEscrowCommand("K-USD", w, "CP", BigInteger.TEN, "USD", 60L, null, "op-1", null)))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code()).isEqualTo("currency_mismatch");

        assertThatThrownBy(() -> service.initiateAndBookEscrow(
                new CbdcSettlementTimeoutService.BookEscrowCommand("K-ZERO", w, "CP", BigInteger.ZERO, "AED", 60L, null, "op-1", null)))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code()).isEqualTo("invalid_amount");

        assertThatThrownBy(() -> service.initiateAndBookEscrow(
                new CbdcSettlementTimeoutService.BookEscrowCommand("  ", w, "CP", BigInteger.TEN, "AED", 60L, null, "op-1", null)))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code()).isEqualTo("invalid_idempotency_key");

        assertThatThrownBy(() -> service.initiateAndBookEscrow(
                new CbdcSettlementTimeoutService.BookEscrowCommand("K-BADTO", w, "CP", BigInteger.TEN, "AED", 999_999L, null, "op-1", null)))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code()).isEqualTo("invalid_timeout_seconds");

        // Kill switch & rollout gate
        properties.setEnabled(false);
        assertThatThrownBy(() -> service.initiateAndBookEscrow(
                new CbdcSettlementTimeoutService.BookEscrowCommand("K-OFF", w, "CP", BigInteger.TEN, "AED", 60L, null, "op-1", null)))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code()).isEqualTo("timeout_sweep_feature_disabled");

        properties.setEnabled(true);
        properties.setRolloutPercent(0);
        assertThatThrownBy(() -> service.initiateAndBookEscrow(
                new CbdcSettlementTimeoutService.BookEscrowCommand("K-ROLL", w, "CP", BigInteger.TEN, "AED", 60L, null, "op-1", null)))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code()).isEqualTo("timeout_sweep_rollout_gated");
        properties.setRolloutPercent(100);

        // Missing wallet, insufficient balance, missing settlement, frozen wallet
        assertThatThrownBy(() -> service.initiateAndBookEscrow(
                new CbdcSettlementTimeoutService.BookEscrowCommand("K-NOWAL", "NO-SUCH", "CP", BigInteger.TEN, "AED", 60L, null, "op-1", null)))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code()).isEqualTo("wallet_not_found");

        assertThatThrownBy(() -> service.initiateAndBookEscrow(
                new CbdcSettlementTimeoutService.BookEscrowCommand("K-BIG", w, "CP", BigInteger.valueOf(999_999L), "AED", 60L, null, "op-1", null)))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code()).isEqualTo("insufficient_cbdc_balance");

        assertThatThrownBy(() -> service.finalizeSettlement("NO-SUCH-SETTLEMENT", "op-1", null))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code()).isEqualTo("escrow_settlement_not_found");

        CbdcLedgerWallet savedWallet = walletRepository.findById(w).orElseThrow();
        savedWallet.freeze("AML_HOLD");
        walletRepository.save(savedWallet);
        assertThatThrownBy(() -> service.initiateAndBookEscrow(
                new CbdcSettlementTimeoutService.BookEscrowCommand("K-FRZ", w, "CP", BigInteger.TEN, "AED", 60L, null, "op-1", null)))
                .isInstanceOf(CbdcTimeoutSweepBusinessException.class)
                .extracting(ex -> ((CbdcTimeoutSweepBusinessException) ex).code()).isEqualTo("wallet_frozen");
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
