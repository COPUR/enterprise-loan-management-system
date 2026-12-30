package com.amanahfi.cbdc.journeys.jisr;

import com.amanahfi.cbdc.journeys.application.CbdcJisrSettlementService;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJisrCorridor;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJisrSettlement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJisrCorridorGateway;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJisrSettlementRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import jakarta.validation.Validation;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.corridor.DryRunJisrCorridorAdapter;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.corridor.DryRunJisrSanctionsAdapter;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcJisrProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.yaml.snakeyaml.Yaml;

import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CbdcJisrSettlementUnitTest {

    private static final Instant NOW = Instant.parse("2026-12-17T15:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    @SuppressWarnings("unchecked")
    void shouldDeclareDd17JisrContractsInOpenApiAsyncApiAndManifest() throws Exception {
        Path root = Path.of("contracts").toAbsolutePath();
        if (!Files.exists(root)) {
            root = Path.of("amanahfi-platform/cbdc-journeys/contracts").toAbsolutePath();
        }
        Path manifestPath = root.getParent().resolve("api-manifest.yaml");

        Map<String, Object> openapi = new Yaml().load(Files.readString(root.resolve("cbdc-journeys-openapi.yaml")));
        Map<String, Object> paths = (Map<String, Object>) openapi.get("paths");
        assertThat(paths).containsKeys(
                "/api/v1/cbdc/digital-dirham/jisr/settlements",
                "/api/v1/cbdc/digital-dirham/jisr/settlements/{settlementId}/review"
        );

        Map<String, Object> asyncapi = new Yaml().load(Files.readString(root.resolve("cbdc-journeys-asyncapi.yaml")));
        Map<String, Object> channels = (Map<String, Object>) asyncapi.get("channels");
        assertThat(channels).containsKeys("jisrSettled", "jisrHeld");

        Map<String, Object> manifest = new Yaml().load(Files.readString(manifestPath));
        Map<String, Object> spec = (Map<String, Object>) manifest.get("spec");
        List<String> journeys = (List<String>) spec.get("journeys");
        assertThat(journeys).contains("DD-17");
    }

    @Test
    void shouldFailClosedWith503WhenFeatureDisabledOrLiveCorridorMissingConfig() {
        CbdcJisrProperties props = new CbdcJisrProperties();
        props.setEnabled(false);
        CbdcJisrSettlementService service = buildService(props, mock(CbdcJisrSettlementRepository.class),
                mock(CbdcLedgerWalletRepository.class), mock(CbdcLedgerEntryRepository.class),
                mock(CbdcAuditDecisionRepository.class), mock(CbdcOutboxRepository.class));

        assertThatThrownBy(() -> service.settle(new CbdcJisrSettlementService.SettleCommand(
                "idem-off-1", "UAE-CN", "w-1", "PBOC-01", "pboc-1",
                BigInteger.valueOf(100_000L), "AED", "CNY", "op-1", null)))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting(ex -> ((CbdcJourneyException) ex).httpStatus(), ex -> ((CbdcJourneyException) ex).code())
                .containsExactly(503, "jisr_feature_disabled");

        props.setEnabled(true);
        props.setDryRun(false);
        DryRunJisrCorridorAdapter adapter = new DryRunJisrCorridorAdapter(props, FIXED_CLOCK);
        assertThatThrownBy(() -> adapter.settleBilateral(
                new CbdcJisrCorridorGateway.BilateralSettlementCommand(
                        "s-1", CbdcJisrCorridor.UAE_CN, "w-1", "PBOC-01", "pboc-1",
                        BigInteger.valueOf(100_000L), "00-11111111111111111111111111111111-1111111111111111-01")))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting(ex -> ((CbdcJourneyException) ex).httpStatus(), ex -> ((CbdcJourneyException) ex).code())
                .containsExactly(503, "jisr_corridor_unavailable");
    }

    @Test
    void shouldHoldAboveHitlThresholdAndRejectWithZeroDebitOnComplianceDecision() {
        CbdcJisrProperties props = new CbdcJisrProperties();
        props.setEnabled(true);
        props.setDryRun(true);
        props.setHitlAmountThresholdMinor(1_000_000L);

        CbdcJisrSettlementRepository settlementRepo = mock(CbdcJisrSettlementRepository.class);
        CbdcLedgerWalletRepository walletRepo = mock(CbdcLedgerWalletRepository.class);
        CbdcLedgerEntryRepository ledgerRepo = mock(CbdcLedgerEntryRepository.class);
        CbdcAuditDecisionRepository auditRepo = mock(CbdcAuditDecisionRepository.class);
        CbdcOutboxRepository outboxRepo = mock(CbdcOutboxRepository.class);

        CbdcLedgerWallet wallet = new CbdcLedgerWallet(
                "w-jisr-1", "LFI-FAB", "dep-1", CbdcWalletTier.TIER_4, "AED",
                BigInteger.valueOf(5_000_000L), BigInteger.ZERO, BigInteger.ZERO,
                BigInteger.valueOf(500_000L), false, null, 0L);
        when(settlementRepo.findByCorridorAndIdempotencyKey("UAE-CN", "idem-hitl-1")).thenReturn(Optional.empty());
        when(walletRepo.findByIdForUpdate("w-jisr-1")).thenReturn(Optional.of(wallet));
        when(settlementRepo.saveNew(any())).thenAnswer(inv -> inv.getArgument(0));
        when(auditRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(outboxRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        CbdcJisrSettlementService service = buildService(
                props, settlementRepo, walletRepo, ledgerRepo, auditRepo, outboxRepo);
        var heldOutcome = service.settle(new CbdcJisrSettlementService.SettleCommand(
                "idem-hitl-1", "UAE-CN", "w-jisr-1", "PBOC-01", "pboc-1",
                BigInteger.valueOf(1_500_000L), "AED", "CNY", "op-1", null));

        assertThat(heldOutcome.settlement().status()).isEqualTo(CbdcJisrSettlement.Status.PENDING_HITL);
        assertThat(heldOutcome.settlement().initiatedBy()).isEqualTo("op-1");
        assertThat(heldOutcome.settlement().complianceHoldReason()).isEqualTo("AMOUNT_ABOVE_HITL_THRESHOLD");
        verify(walletRepo, never()).save(any());
        verify(ledgerRepo, never()).save(any());

        when(settlementRepo.findByIdForUpdate(heldOutcome.settlement().settlementId()))
                .thenReturn(Optional.of(heldOutcome.settlement()));
        when(settlementRepo.saveUpdated(any())).thenAnswer(inv -> inv.getArgument(0));

        // Dual-role same subject self-approval must fail 403 even with compliance role
        assertThatThrownBy(() -> service.review(new CbdcJisrSettlementService.ReviewCommand(
                heldOutcome.settlement().settlementId(), "APPROVE", "self-approve", "op-1", null)))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting(ex -> ((CbdcJourneyException) ex).httpStatus(), ex -> ((CbdcJourneyException) ex).code())
                .containsExactly(403, "forbidden");

        // Staged rolloutPercent=1% must NOT block compliance review of an already-held settlement
        props.setRolloutPercent(1);
        when(settlementRepo.findByCorridorKeyset("UAE-CN", null, null, 20)).thenReturn(List.of(heldOutcome.settlement()));
        assertThat(service.listByCorridor("UAE-CN", null, null, 20)).hasSize(1);

        CbdcJisrSettlement rejected = service.review(new CbdcJisrSettlementService.ReviewCommand(
                heldOutcome.settlement().settlementId(), "REJECT", "AML_EDD_REJECTED", "comp-officer-1", null));

        assertThat(rejected.status()).isEqualTo(CbdcJisrSettlement.Status.REJECTED);
        assertThat(rejected.complianceHoldReason()).isEqualTo("AML_EDD_REJECTED");
        assertThat(rejected.complianceDecidedBy()).isEqualTo("comp-officer-1");
        assertThat(rejected.legs()).allMatch(l -> l.legStatus() == CbdcJisrSettlement.LegStatus.REVERSED);
        verify(walletRepo, never()).save(any());
    }

    @Test
    void shouldFailBeanValidationAtStartupWhenLiveModeLacksHttpsOrMtls() {
        CbdcJisrProperties invalidLive = new CbdcJisrProperties();
        invalidLive.setEnabled(true);
        invalidLive.setDryRun(false);
        invalidLive.setCorridorBaseUrl("http://insecure.jisr.local");
        invalidLive.setMtlsEnabled(false);

        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var violations = factory.getValidator().validate(invalidLive);
            assertThat(violations).isNotEmpty();
            invalidLive.setCorridorBaseUrl("https://jisr.cbuae.gov.ae");
            invalidLive.setMtlsEnabled(true);
            assertThat(factory.getValidator().validate(invalidLive)).isEmpty();
        }
    }

    @SuppressWarnings("unchecked")
    private static CbdcJisrSettlementService buildService(
            CbdcJisrProperties props,
            CbdcJisrSettlementRepository settlementRepo,
            CbdcLedgerWalletRepository walletRepo,
            CbdcLedgerEntryRepository ledgerRepo,
            CbdcAuditDecisionRepository auditRepo,
            CbdcOutboxRepository outboxRepo
    ) {
        ObjectProvider<MeterRegistry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable(any())).thenAnswer(inv ->
                ((java.util.function.Supplier<?>) inv.getArgument(0)).get());
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        return new CbdcJisrSettlementService(
                props,
                settlementRepo,
                walletRepo,
                ledgerRepo,
                auditRepo,
                new DryRunJisrCorridorAdapter(props, FIXED_CLOCK),
                new DryRunJisrSanctionsAdapter(props),
                outboxRepo,
                mapper,
                FIXED_CLOCK,
                provider
        );
    }
}
