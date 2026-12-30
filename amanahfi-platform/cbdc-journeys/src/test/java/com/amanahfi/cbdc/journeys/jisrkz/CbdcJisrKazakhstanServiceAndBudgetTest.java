package com.amanahfi.cbdc.journeys.jisrkz;

import com.amanahfi.cbdc.journeys.CbdcJourneysApplication;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcRoles;
import com.amanahfi.cbdc.journeys.jisrkz.application.CbdcJisrKazakhstanSettlementService;
import com.amanahfi.cbdc.journeys.jisrkz.application.CbdcJisrKazakhstanTransactionalSteps;
import com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanControlState;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanCorridor;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanSettlement;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrLeadGovernanceStatus;
import com.amanahfi.cbdc.journeys.jisrkz.domain.port.out.CbdcJisrKazakhstanSanctionsPort;
import com.amanahfi.cbdc.journeys.jisrkz.infrastructure.adapter.in.web.CbdcJisrKazakhstanController;
import com.amanahfi.cbdc.journeys.jisrkz.infrastructure.adapter.out.external.DryRunJisrKazakhstanSanctionsAdapter;
import com.amanahfi.cbdc.journeys.jisrkz.infrastructure.config.CbdcJisrKazakhstanProperties;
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
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = CbdcJourneysApplication.class)
class CbdcJisrKazakhstanServiceAndBudgetTest {

    private static final KeyPair RSA_KEYPAIR = generateRsa();

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @DynamicPropertySource
    static void configureProps(DynamicPropertyRegistry registry) {
        String spki = Base64.getEncoder().encodeToString(RSA_KEYPAIR.getPublic().getEncoded());
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:cbdc_jisrkz_unit_int;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
        registry.add("amanahfi.cbdc.journeys.security.trusted-public-keys-spki.k1", () -> spki);
        registry.add("amanahfi.cbdc.journeys.security.expected-issuer", () -> "https://auth.cbdc.internal");
        registry.add("amanahfi.cbdc.journeys.security.expected-audience", () -> "cbdc-journeys");
        registry.add("amanahfi.cbdc.journeys.jisr-kz.enabled", () -> "true");
        registry.add("amanahfi.cbdc.journeys.jisr-kz.dry-run", () -> "true");
        registry.add("amanahfi.cbdc.journeys.jisr-kz.governance-status", () -> "SANDBOX_RATIFIED_ACTIVE");
    }

    @Autowired
    private CbdcJisrKazakhstanSettlementService service;

    @Autowired
    private CbdcJisrKazakhstanTransactionalSteps txSteps;

    @Autowired
    private CbdcJisrKazakhstanController controller;

    @Autowired
    private CbdcJisrKazakhstanProperties properties;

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
        properties.setGovernanceStatus(CbdcJisrLeadGovernanceStatus.SANDBOX_RATIFIED_ACTIVE);
        properties.setFxRateBps(1_360_000L);
        properties.setHitlAmountThresholdMinor(1_000_000L);
        properties.setRolloutPercent(100);
        properties.setOnboardedKazakhstanBanks(List.of("KZ-HALYK-01", "KZ-KASPI-01", "KZ-FORTE-01"));
        properties.setSanctionedParticipants(List.of("KZ-SANCTIONED-BANK", "KZT-SANCTIONED-WAL"));
    }

    @Test
    void domainValidationAndPropertiesCoverAllGovernanceAndErrorBranches() {
        assertThat(CbdcRoles.grantedAuthorityFor(CbdcRoles.CBDC_COMPLIANCE_OFFICER))
                .contains("ROLE_cbdc-compliance-officer");

        assertThatThrownBy(() -> new CbdcJisrKazakhstanCorridor("UAE-XX", "CBUAE", "NBK", "AED", "KZT", 100L, Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcJisrKazakhstanCorridor("UAE-KZ", "CBUAE", "NBK", "AED", "KZT", 0L, Set.of()))
                .isInstanceOf(IllegalArgumentException.class);

        CbdcJisrKazakhstanCorridor corridor = CbdcJisrKazakhstanCorridor.uaeToKazakhstanNbk(1L);
        assertThatThrownBy(() -> corridor.validateCorridorAndCurrencies("UAE-CN", "NBK", "AED", "KZT"))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class);
        assertThatThrownBy(() -> corridor.validateCorridorAndCurrencies("UAE-KZ", "CBAR", "AED", "KZT"))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class);
        assertThatThrownBy(() -> corridor.validateCorridorAndCurrencies("UAE-KZ", "NBK", "USD", "KZT"))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class);
        assertThatThrownBy(() -> corridor.convertAedToKztMinor(BigInteger.ZERO))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class);
        assertThatThrownBy(() -> corridor.convertAedToKztMinor(BigInteger.ONE))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class)
                .hasMessageContaining("positive");

        assertThatThrownBy(() -> CbdcJisrLeadGovernanceStatus.SUSPENDED_CIRCUIT_BREAKER.assertSettlementPermitted())
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class)
                .extracting(ex -> ((CbdcJisrKazakhstanBusinessException) ex).code())
                .isEqualTo("jisr_kz_corridor_suspended");
        assertThat(CbdcJisrLeadGovernanceStatus.PRODUCTION_LIVE_APPROVED.isSettlementPermitted()).isTrue();

        CbdcJisrKazakhstanProperties p = new CbdcJisrKazakhstanProperties();
        p.setDryRun(false);
        p.setCorridorBaseUrl("https://jisr.nbk.gov.kz");
        p.setMtlsEnabled(true);
        p.setConnectTimeoutMs(1500);
        p.setReadTimeoutMs(3000);
        p.setGovernanceStatus(null);
        p.setOnboardedKazakhstanBanks(null);
        p.setSanctionedParticipants(null);
        assertThat(p.isLiveTransportConfigValid()).isTrue();
        assertThat(p.getConnectTimeoutMs()).isEqualTo(1500);
        assertThat(p.getReadTimeoutMs()).isEqualTo(3000);
        assertThat(p.getGovernanceStatus()).isEqualTo(CbdcJisrLeadGovernanceStatus.AGREEMENT_SIGNED_SPEC_PENDING);

        DryRunJisrKazakhstanSanctionsAdapter sanctions = new DryRunJisrKazakhstanSanctionsAdapter(properties);
        assertThat(sanctions.screen("KZ-SANCTIONED-BANK", "W1").hit()).isTrue();
        assertThat(sanctions.screen("KZ-HALYK-01", "KZT-SANCTIONED-WAL").hit()).isTrue();
        assertThat(sanctions.screen("KZ-HALYK-01", "KZT-CLEAN-01").hit()).isFalse();
    }

    @Test
    void gatewayLiveModeFailureAutomaticallyCompensatesBookedDebitBackToWalletAndReversesRecord() throws Exception {
        String walletId = "W-COMP-" + UUID.randomUUID().toString().substring(0, 8);
        openFundedWallet(walletId, "op-comp", BigInteger.valueOf(500_000L));

        // Switch dryRun=false so gateway fails closed AFTER booking, exercising automatic saga compensation
        properties.setDryRun(false);
        String idemKey = "JISR-KZ-COMP-" + UUID.randomUUID().toString().substring(0, 8);

        assertThatThrownBy(() -> service.initiateAndSettle(new CbdcJisrKazakhstanSettlementService.InitiateSettlementCommand(
                idemKey, "UAE-KZ", "NBK", "KZ-HALYK-01", walletId, "KZT-WAL-1",
                BigInteger.valueOf(100_000L), "AED", "KZT", "op-comp", null
        )))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class)
                .extracting(ex -> ((CbdcJisrKazakhstanBusinessException) ex).code())
                .isEqualTo("jisr_kz_corridor_unavailable");

        // Wallet balance must be 100% restored by compensating transaction, with both DEBIT and REVERSAL_CREDIT entries
        CbdcLedgerWallet restored = walletRepository.findById(walletId).orElseThrow();
        assertThat(restored.getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(500_000L));

        CbdcJisrKazakhstanSettlement reversed = service.getSettlement(idemKey);
        assertThat(reversed.controlState()).isEqualTo(CbdcJisrKazakhstanControlState.REVERSED);
        assertThat(reversed.reversedAt()).isNotNull();

        // Idempotent second compensation call returns existing REVERSED record without double refund
        CbdcJisrKazakhstanSettlement secondComp = txSteps.compensateOrRejectToReversed(
                idemKey, "op-comp", "RETRY_COMP", "aud-retry");
        assertThat(secondComp.controlState()).isEqualTo(CbdcJisrKazakhstanControlState.REVERSED);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(500_000L));

        List<CbdcLedgerEntry> entries = ledgerEntryRepository.findByWalletIdOrderByOccurredAtDesc(walletId);
        assertThat(entries).extracting(CbdcLedgerEntry::entryType)
                .containsExactlyInAnyOrder(
                        CbdcLedgerEntry.EntryType.JISR_KZ_DEBIT,
                        CbdcLedgerEntry.EntryType.JISR_KZ_REVERSAL_CREDIT
                );
    }

    @Test
    void complianceRejectionKillSwitchRolloutFrozenWalletKeysetPaginationAndSqlIoBudgetAreEnforced() throws Exception {
        String walletId = "W-BUDGET-" + UUID.randomUUID().toString().substring(0, 8);
        openFundedWallet(walletId, "op-1", BigInteger.valueOf(10_000_000L));

        // Kill switch & rollout percentage guards
        properties.setEnabled(false);
        assertThatThrownBy(() -> service.initiateAndSettle(sampleCmd("K-DISABLED", walletId, 10_000L, "KZ-HALYK-01", "W-KZ")))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class)
                .extracting(ex -> ((CbdcJisrKazakhstanBusinessException) ex).code())
                .isEqualTo("jisr_kz_feature_disabled");

        properties.setEnabled(true);
        properties.setRolloutPercent(0);
        assertThatThrownBy(() -> service.initiateAndSettle(sampleCmd("K-ROLLOUT", walletId, 10_000L, "KZ-HALYK-01", "W-KZ")))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class)
                .extracting(ex -> ((CbdcJisrKazakhstanBusinessException) ex).code())
                .isEqualTo("jisr_kz_rollout_gated");
        properties.setRolloutPercent(100);

        // Invalid idempotency key, blank counterparty wallet, missing wallet, insufficient balance, frozen wallet
        assertThatThrownBy(() -> service.initiateAndSettle(sampleCmd("   ", walletId, 10_000L, "KZ-HALYK-01", "W-KZ")))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class)
                .extracting(ex -> ((CbdcJisrKazakhstanBusinessException) ex).code())
                .isEqualTo("invalid_idempotency_key");

        assertThatThrownBy(() -> service.initiateAndSettle(sampleCmd("K-NOWALREF", walletId, 10_000L, "KZ-HALYK-01", " ")))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class)
                .extracting(ex -> ((CbdcJisrKazakhstanBusinessException) ex).code())
                .isEqualTo("invalid_counterparty_wallet");

        assertThatThrownBy(() -> service.initiateAndSettle(sampleCmd("K-MISSINGWAL", "NO-SUCH-WAL", 10_000L, "KZ-HALYK-01", "W-KZ")))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class)
                .extracting(ex -> ((CbdcJisrKazakhstanBusinessException) ex).code())
                .isEqualTo("wallet_not_found");

        assertThatThrownBy(() -> service.initiateAndSettle(sampleCmd("K-TOOBIG", walletId, 99_000_000L, "KZ-HALYK-01", "W-KZ")))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class)
                .extracting(ex -> ((CbdcJisrKazakhstanBusinessException) ex).code())
                .isEqualTo("insufficient_cbdc_balance");

        // Sanctions hit -> HELD (INITIATED) -> Compliance officer REJECT -> REVERSED with zero debit
        String heldKey = "K-SANCTIONS-" + UUID.randomUUID().toString().substring(0, 8);
        var heldOutcome = service.initiateAndSettle(
                sampleCmd(heldKey, walletId, 20_000L, "KZ-HALYK-01", "KZT-SANCTIONED-WAL"));
        assertThat(heldOutcome.settlement().controlState()).isEqualTo(CbdcJisrKazakhstanControlState.INITIATED);

        assertThatThrownBy(() -> service.reviewHeldSettlement(
                new CbdcJisrKazakhstanSettlementService.ReviewSettlementCommand(
                        heldKey, "INVALID_DECISION", "bad", "officer-2", null)))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class);

        CbdcJisrKazakhstanSettlement rejected = service.reviewHeldSettlement(
                new CbdcJisrKazakhstanSettlementService.ReviewSettlementCommand(
                        heldKey, "REJECT", "SANCTIONS_CONFIRMED", "officer-2", null));
        assertThat(rejected.controlState()).isEqualTo(CbdcJisrKazakhstanControlState.REVERSED);
        assertThat(walletRepository.findById(walletId).orElseThrow().getBalanceMinor())
                .isEqualByComparingTo(BigInteger.valueOf(10_000_000L));

        assertThatThrownBy(() -> service.reviewHeldSettlement(
                new CbdcJisrKazakhstanSettlementService.ReviewSettlementCommand(
                        heldKey, "APPROVE", "too late", "officer-2", null)))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class);

        // SQL I/O budget verification on happy-path settlement + keyset pagination
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        String s1Key = "K-IO-1-" + UUID.randomUUID().toString().substring(0, 6);
        service.initiateAndSettle(sampleCmd(s1Key, walletId, 50_000L, "KZ-HALYK-01", "KZT-WAL-1"));
        long writeQueries = stats.getPrepareStatementCount();
        assertThat(writeQueries)
                .as("Single Jisr Kazakhstan settlement SQL statement budget must stay bounded (<= 16)")
                .isLessThanOrEqualTo(16L);

        String s2Key = "K-IO-2-" + UUID.randomUUID().toString().substring(0, 6);
        service.initiateAndSettle(sampleCmd(s2Key, walletId, 60_000L, "KZ-KASPI-01", "KZT-WAL-2"));

        VerifiedPrincipal operatorPrincipal = new VerifiedPrincipal(
                "op-1", "jkt", Set.of("cbdc:jisr.kz.read", "cbdc:jisr.kz.settle"),
                List.of(new SimpleGrantedAuthority("ROLE_cbdc-operator"),
                        new SimpleGrantedAuthority("SCOPE_cbdc:jisr.kz.read")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(operatorPrincipal, null, operatorPrincipal.authorities()));
        try {
            stats.clear();
            var page1 = controller.listSettlements("fapi-1", "UAE-KZ", null, null, 1).getBody();
            assertThat(page1).isNotNull();
            assertThat(page1.items()).hasSize(1);
            assertThat(stats.getPrepareStatementCount()).as("Keyset page query count <= 2").isLessThanOrEqualTo(2L);

            var page2 = controller.listSettlements(
                    "fapi-2",
                    "UAE-KZ",
                    java.time.Instant.parse(page1.nextCursorCreatedAt()),
                    page1.nextCursorSettlementId(),
                    5
            ).getBody();
            assertThat(page2).isNotNull();
            assertThat(page2.items()).isNotEmpty();

            var singleResp = controller.getSettlement(s1Key, "fapi-3");
            assertThat(singleResp.getStatusCode().value()).isEqualTo(200);
            assertThat(operatorPrincipal.hasRole(CbdcRoles.CBDC_OPERATOR)).isTrue();
        } finally {
            SecurityContextHolder.clearContext();
        }

        assertThatThrownBy(() -> service.listByCorridor("UAE-INVALID", null, null, 10))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class);
        assertThatThrownBy(() -> service.getSettlement("NON-EXISTENT-ID"))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class);

        // Frozen wallet check
        CbdcLedgerWallet toFreeze = walletRepository.findById(walletId).orElseThrow();
        toFreeze.freeze("COMPLIANCE_HOLD");
        walletRepository.save(toFreeze);
        assertThatThrownBy(() -> service.initiateAndSettle(sampleCmd("K-FROZEN", walletId, 10_000L, "KZ-HALYK-01", "W-KZ")))
                .isInstanceOf(CbdcJisrKazakhstanBusinessException.class)
                .extracting(ex -> ((CbdcJisrKazakhstanBusinessException) ex).code())
                .isEqualTo("wallet_frozen");
    }

    private void openFundedWallet(String walletId, String ownerSub, BigInteger balanceMinor) {
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of(ownerSub),
                walletId,
                "LFI-FAB",
                "DEP-" + walletId,
                CbdcWalletTier.TIER_4,
                "AED",
                CbdcWalletTier.TIER_4.offlineCapMinor()
        );
        wallet.fundWithReverseWaterfall(balanceMinor, balanceMinor.add(BigInteger.valueOf(100_000_00L)));
        walletRepository.save(wallet);
    }

    private static CbdcJisrKazakhstanSettlementService.InitiateSettlementCommand sampleCmd(
            String idemKey,
            String walletId,
            long amountMinor,
            String bankCode,
            String counterpartyWallet
    ) {
        return new CbdcJisrKazakhstanSettlementService.InitiateSettlementCommand(
                idemKey,
                "UAE-KZ",
                "NBK",
                bankCode,
                walletId,
                counterpartyWallet,
                BigInteger.valueOf(amountMinor),
                "AED",
                "KZT",
                "op-1",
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
