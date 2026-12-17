package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.application.CbdcJourneyService;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.AuditAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.HitlAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.LedgerSupplyRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.OutboxAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.TransferAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.WalletAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcHitlApprovalRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcP2pTransferRepository;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcDigitalDirhamController;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.JpaAggregateNumbers;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcTierLimitsProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.yaml.snakeyaml.Yaml;

import java.lang.reflect.Method;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class CbdcDashboardContractsAndServiceTest {

    private static Path modulePath(String relative) {
        Path direct = Path.of(relative);
        if (Files.exists(direct)) {
            return direct;
        }
        return Path.of("amanahfi-platform/cbdc-journeys").resolve(relative);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldDeclareDashboardSummaryEndpointInOpenApiAndControllerWithPreAuthorize() throws Exception {
        Path openApiPath = modulePath("contracts/cbdc-journeys-openapi.yaml");
        Map<String, Object> spec = new Yaml().load(Files.readString(openApiPath));
        Map<String, Object> paths = (Map<String, Object>) spec.get("paths");
        assertThat(paths)
                .as("OpenAPI 3.1 spec must declare /api/v1/cbdc/digital-dirham/dashboard/summary")
                .containsKey("/api/v1/cbdc/digital-dirham/dashboard/summary");

        Map<String, Object> components = (Map<String, Object>) spec.get("components");
        Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
        for (String schemaName : new String[]{
                "DashboardSummaryResponse",
                "DashboardSupplyDto",
                "DashboardWalletTiersDto",
                "DashboardTransfersDto",
                "DashboardGovernanceDto",
                "DashboardHealthDto"
        }) {
            Map<String, Object> schema = (Map<String, Object>) schemas.get(schemaName);
            assertThat(schema).isNotNull();
            assertThat(schema.get("additionalProperties")).isEqualTo(Boolean.FALSE);
        }

        Method summaryMethod = CbdcDigitalDirhamController.class.getMethod(
                "getDashboardSummary", VerifiedPrincipal.class, String.class);
        PreAuthorize preAuthorize = summaryMethod.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value()).contains("ROLE_cbdc-operator");
    }

    @Test
    void shouldShipAccessibleResponsiveDashboardUiAssets() throws Exception {
        Path staticDir = modulePath("src/main/resources/static/cbdc/dashboard");
        Path indexHtml = staticDir.resolve("index.html");
        Path stylesCss = staticDir.resolve("styles.css");
        Path appJs = staticDir.resolve("app.js");

        assertThat(indexHtml).exists();
        assertThat(stylesCss).exists();
        assertThat(appJs).exists();

        String html = Files.readString(indexHtml);
        assertThat(html)
                .contains("<main")
                .contains("<nav")
                .contains("data-theme")
                .contains("360")
                .contains("dpop-jwk-input")
                .contains("dpop-jkt-preview")
                .contains("kpi-minted")
                .contains("kpi-burned")
                .contains("kpi-drift")
                .contains("kpi-outbox-published")
                .contains("kpi-error-bps")
                .contains("/api/v1/cbdc/digital-dirham/dashboard/summary");

        String css = Files.readString(stylesCss);
        assertThat(css)
                .contains("min-height: 44px")
                .contains("html[data-theme=\"dark\"]")
                .contains("@media (min-width: 768px)")
                .contains("@media (min-width: 1200px)");

        String js = Files.readString(appJs);
        assertThat(js)
                .contains("/api/v1/cbdc/digital-dirham/dashboard/summary")
                .contains("/api/v1/cbdc/digital-dirham/wallet/")
                .contains("/api/v1/cbdc/journeys/hitl/")
                .contains("Authorization: `DPoP ${jwt}`")
                .doesNotContain("Authorization: `Bearer ${jwt}`")
                .contains("dpopJwkInput")
                .contains("kpi-minted")
                .contains("kpi-drift")
                .contains("kpi-error-bps")
                .contains("approve,")
                .doesNotContain("{ approved, note");
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldDeclareDashboard503InOpenApiAndAvoidCodeQlParseTruncation() throws Exception {
        Path openApiPath = modulePath("contracts/cbdc-journeys-openapi.yaml");
        Map<String, Object> spec = new Yaml().load(Files.readString(openApiPath));
        Map<String, Object> paths = (Map<String, Object>) spec.get("paths");
        Map<String, Object> summaryPath = (Map<String, Object>) paths.get("/api/v1/cbdc/digital-dirham/dashboard/summary");
        Map<String, Object> getOp = (Map<String, Object>) summaryPath.get("get");
        Map<String, Object> responses = (Map<String, Object>) getOp.get("responses");
        assertThat(responses).containsKey("503");

        Map<String, Object> schemas = (Map<String, Object>) ((Map<String, Object>) spec.get("components")).get("schemas");
        Map<String, Object> supplyProps = (Map<String, Object>) ((Map<String, Object>) schemas.get("DashboardSupplyDto")).get("properties");
        assertThat(supplyProps).containsKeys("totalMintedMinor", "totalBurnedMinor", "reconciliationDriftMinor");
        Map<String, Object> healthProps = (Map<String, Object>) ((Map<String, Object>) schemas.get("DashboardHealthDto")).get("properties");
        assertThat(healthProps).containsKeys("outboxPublishedCount", "auditRejectedCount", "errorRateBps");

        BigInteger huge = new BigInteger("999999999999999999999999999999");
        assertThat(JpaAggregateNumbers.toBigInteger(new java.math.BigDecimal(huge))).isEqualTo(huge);
        assertThat(JpaAggregateNumbers.toLong(null)).isZero();
    }

    @Test
    void shouldComputeBoundedAggregateDashboardSummaryAndFailClosedWhenDisabled() {
        CbdcLedgerWalletRepository walletRepo = mock(CbdcLedgerWalletRepository.class);
        CbdcLedgerEntryRepository ledgerRepo = mock(CbdcLedgerEntryRepository.class);
        CbdcP2pTransferRepository p2pRepo = mock(CbdcP2pTransferRepository.class);
        CbdcHitlApprovalRepository hitlRepo = mock(CbdcHitlApprovalRepository.class);
        CbdcAuditDecisionRepository auditRepo = mock(CbdcAuditDecisionRepository.class);
        CbdcOutboxRepository outboxRepo = mock(CbdcOutboxRepository.class);

        LocalDate todayUtc = LocalDate.of(2026, 12, 15);
        when(walletRepo.summarizeWallets(todayUtc)).thenReturn(new WalletAggregateRow(
                10L, BigInteger.valueOf(500_000L), BigInteger.valueOf(50_000L), BigInteger.valueOf(120_000L),
                2L, 3L, 4L, 2L, 1L));
        when(ledgerRepo.summarizeSupply()).thenReturn(new LedgerSupplyRow(
                BigInteger.valueOf(550_000L), BigInteger.valueOf(50_000L)));
        when(p2pRepo.summarizeTransfers()).thenReturn(new TransferAggregateRow(
                8L, 7L, 1L, BigInteger.valueOf(80_000L)));
        when(hitlRepo.summarizeApprovals()).thenReturn(new HitlAggregateRow(1L, 3L));
        when(auditRepo.summarizeDecisions()).thenReturn(new AuditAggregateRow(7L, 4L, 2L));
        when(outboxRepo.summarizeHealth()).thenReturn(new OutboxAggregateRow(2L, 18L));

        CbdcJourneyService service = new CbdcJourneyService(
                null, null, walletRepo, null, ledgerRepo, hitlRepo, auditRepo, null, null, p2pRepo, outboxRepo,
                new CbdcTierLimitsProperties(), null, new ObjectMapper(),
                Clock.fixed(Instant.parse("2026-12-15T00:00:00Z"), ZoneOffset.UTC));

        assertThatThrownBy(() -> service.getDashboardSummary(false))
                .isInstanceOfSatisfying(CbdcJourneyException.class, ex -> {
                    assertThat(ex.httpStatus()).isEqualTo(503);
                    assertThat(ex.code()).isEqualTo("dashboard_disabled");
                });

        CbdcDashboardSummary summary = service.getDashboardSummary(true);
        assertThat(summary.supply().totalCirculationMinor()).isEqualByComparingTo(BigInteger.valueOf(500_000L));
        assertThat(summary.supply().totalMintedMinor()).isEqualByComparingTo(BigInteger.valueOf(550_000L));
        assertThat(summary.supply().totalBurnedMinor()).isEqualByComparingTo(BigInteger.valueOf(50_000L));
        assertThat(summary.supply().reconciliationDriftMinor()).isEqualByComparingTo(BigInteger.ZERO);
        assertThat(summary.wallets().totalWallets()).isEqualTo(10L);
        assertThat(summary.wallets().frozenWallets()).isEqualTo(2L);
        assertThat(summary.transfers().settledP2pCount()).isEqualTo(7L);
        assertThat(summary.transfers().failedOrRejectedCount()).isEqualTo(3L);
        assertThat(summary.transfers().failureRateBps()).isEqualTo(3000);
        assertThat(summary.governance().pendingHitlCount()).isEqualTo(1L);
        assertThat(summary.governance().pvpSettlementCount()).isEqualTo(7L);
        assertThat(summary.health().outboxPendingCount()).isEqualTo(2L);
        assertThat(summary.health().outboxPublishedCount()).isEqualTo(18L);
        assertThat(summary.health().auditRejectedCount()).isEqualTo(2L);
        assertThat(summary.health().errorRateBps()).isEqualTo(3000);

        verify(walletRepo).summarizeWallets(todayUtc);
        verify(ledgerRepo).summarizeSupply();
        verify(p2pRepo).summarizeTransfers();
        verify(hitlRepo).summarizeApprovals();
        verify(auditRepo).summarizeDecisions();
        verify(outboxRepo).summarizeHealth();
        verifyNoMoreInteractions(walletRepo, ledgerRepo, p2pRepo, hitlRepo, auditRepo, outboxRepo);
    }
}
