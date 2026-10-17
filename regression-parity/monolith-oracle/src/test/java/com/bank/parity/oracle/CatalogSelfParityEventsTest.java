package com.bank.parity.oracle;

import com.bank.parity.classify.Verdict;
import com.bank.parity.events.OracleEventSource;
import com.bank.parity.report.ParityReport;
import com.bank.parity.run.Coverage;
import com.bank.parity.run.ParityRun;
import com.bank.parity.run.ScenarioResult;
import com.bank.parity.run.SelfParity;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.target.HttpTarget;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The five core contexts against two oracle instances with the parity recorder on, comparing domain events
 * ({@code /__oracle/events}, design section 2.1) and stored state (the catalog's state.yaml read-backs) beside the
 * HTTP rows. Proves that the catalog's events.yaml knows every event the monolith records, that every
 * read-back in state.yaml can be played and agrees with the command's own answer, and that the report covers
 * events and state for LP-01, LP-05, CR-01, CR-04 and CR-08. Needs the oracle recorder
 * ({@code oracle.parity-endpoints.enabled}); without it the sources are unavailable and the test fails.
 */
class CatalogSelfParityEventsTest {

    private static final Set<String> CONTEXTS = Set.of("loan", "customer", "payment", "risk", "compliance");
    private static final Set<String> ROWS = Set.of("LP-01", "LP-05", "CR-01", "CR-04", "CR-08");

    private static ConfigurableApplicationContext startWithRecorder(OracleFixture fixture) {
        return new SpringApplicationBuilder(MonolithOracleApplication.class)
                .run("--server.port=0",
                        "--oracle.oidc.issuer-uri=" + fixture.issuer.issuerUri(),
                        "--oracle.oidc.jwk-set-uri=" + fixture.issuer.jwksUri(),
                        "--oracle.parity-endpoints.enabled=true",
                        "--spring.main.banner-mode=off");
    }

    @Test
    void theMonolithMatchesItselfOnEventsAndStoredStateForTheFiveCoreRows() {
        try (OracleFixture fixture = new OracleFixture()) {
            ConfigurableApplicationContext a = startWithRecorder(fixture);
            ConfigurableApplicationContext b = startWithRecorder(fixture);
            try {
                ParityRun.Catalog catalog = ParityRun.Catalog.load(OracleFixture.CATALOG);
                assertThat(catalog.events()).as("catalog/events.yaml").isNotNull();
                assertThat(catalog.readBack()).as("catalog/state.yaml").isNotNull();
                HttpTarget left = new HttpTarget("monolith", catalog.monolithRoutes(),
                        Map.of("monolith", OracleFixture.baseUrl(a)), fixture.issuer);
                HttpTarget right = new HttpTarget("monolith-copy", catalog.monolithRoutes(),
                        Map.of("monolith", OracleFixture.baseUrl(b)), fixture.issuer);
                // /__oracle/** is permitAll while the recorder is on (OracleSecurityConfiguration), so the token the
                // harness sends with every request is accepted but not required; this mirrors what the harness does
                OracleEventSource leftEvents = new OracleEventSource(OracleFixture.baseUrl(a),
                        () -> fixture.issuer.tokenFor("banker", Map.of(), "monolith"));
                OracleEventSource rightEvents = new OracleEventSource(OracleFixture.baseUrl(b),
                        () -> fixture.issuer.tokenFor("banker", Map.of(), "monolith"));
                assertThat(leftEvents.unavailable()).as("oracle recorder").isEmpty();
                assertThat(rightEvents.unavailable()).as("oracle recorder (copy)").isEmpty();

                List<Scenario> scenarios = ScenarioCatalog.load(OracleFixture.CATALOG.resolve("scenarios")).stream()
                        .filter(s -> CONTEXTS.contains(s.context()) && !s.isMigrated())
                        .toList();
                List<ScenarioResult> results = SelfParity.of(new ParityRun(catalog, Map.of("currency", "USD", "runId", "self-parity-events")))
                        // both sides are the monolith: the copy's window holds monolith class names too
                        .withEvents(catalog.events().forSelfParity(), leftEvents, rightEvents, 1500L)
                        .run(scenarios, left, right, r -> { });
                ParityReport report = ParityReport.of(results, "self-parity-events");
                report.write(Path.of("build/self-parity-events"));

                assertThat(results).hasSizeGreaterThan(60);
                assertThat(results)
                        .filteredOn(r -> r.verdict().failsGate() || r.verdict() == Verdict.NOT_RUNNABLE)
                        .as("see build/self-parity-events/parity-report.md")
                        .extracting(r -> r.scenarioId() + " " + r.verdict() + " " + r.note())
                        .isEmpty();
                Map<String, Map<String, Coverage.Facet>> coverage = report.coverage();
                for (String row : ROWS) {
                    assertThat(coverage).containsKey(row);
                    assertThat(coverage.get(row).get("events").status()).as(row + " events: " + coverage.get(row).get("events").describe())
                            .isEqualTo(Coverage.Status.COMPARED);
                    assertThat(coverage.get(row).get("state").status()).as(row + " state: " + coverage.get(row).get("state").describe())
                            .isEqualTo(Coverage.Status.COMPARED);
                }
                // the basis per row is what the monolith does (design section 2.1, decision Q2)
                assertThat(coverage.get("LP-01").get("events").basis()).contains("registered");
                assertThat(coverage.get("LP-05").get("events").basis()).contains("registered");
                assertThat(coverage.get("CR-01").get("events").basis()).contains("published");
                assertThat(coverage.get("CR-04").get("events").basis()).isEqualTo("monolith emits none");
                assertThat(coverage.get("CR-08").get("events").basis()).isEqualTo("monolith emits none");
                assertThat(report.scope()).isEqualTo(ParityReport.SCOPE_FULL);
            } finally {
                a.close();
                b.close();
            }
        }
    }
}
