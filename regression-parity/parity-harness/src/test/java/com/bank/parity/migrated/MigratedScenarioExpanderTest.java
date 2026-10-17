package com.bank.parity.migrated;

import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.json.ExactJson;
import com.bank.parity.run.MigratedRun;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.scenario.Step;
import com.bank.parity.target.Exchange;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Section 1.5: a migrated spec becomes one step per (read, sampled key) against a projection target. */
class MigratedScenarioExpanderTest {

    private static final Path CATALOG = Path.of("src/test/resources/catalog-migrated");

    /** Rows per projection file, in place of JDBC. */
    private static final class FakeProjectionSource implements ProjectionSource {
        final List<String> asked = new java.util.ArrayList<>();

        @Override
        public Projection project(Path sql, String currency) {
            asked.add(sql.getFileName() + ":" + currency);
            Map<String, JsonNode> rows = new LinkedHashMap<>();
            for (String key : List.of("33333333-3333-3333-3333-333333333333", "11111111-1111-1111-1111-111111111111",
                    "22222222-2222-2222-2222-222222222222")) {
                rows.put(key, ExactJson.parse("{\"loanId\":\"" + key + "\",\"file\":\"" + sql.getFileName() + "\",\"currency\":\"" + currency + "\"}"));
            }
            return new Projection(rows, Map.of("database", "parity_test", "pg_current_snapshot", "1:1:", "rowCount", "3"));
        }
    }

    private static IntentionalDifference matchless(String id) {
        return new IntentionalDifference(id, "documents a derivation", "lending squad", "runbook", null, null);
    }

    private static final DifferenceClassifier REGISTRY = new DifferenceClassifier(List.of(
            matchless("INT-LP02-STATUS"), matchless("INT-CURRENCY")));

    private static Scenario spec(String id) {
        return ScenarioCatalog.load(CATALOG.resolve("scenarios"), null, id).getFirst();
    }

    @Test
    void expandsOneStepPerReadAndSampledKeyWithTheKeyAsPathParam() {
        FakeProjectionSource source = new FakeProjectionSource();
        MigratedScenarioExpander expander = new MigratedScenarioExpander(source, CATALOG, "USD", "run-7");

        MigratedScenarioExpander.Expanded expanded = expander.expand(spec("LN-M01"));
        Scenario scenario = expanded.scenario();

        assertThat(source.asked).containsExactly("loan-get.sql:USD", "loan-schedule.sql:USD");
        // 3 keys above all-up-to 2: min, max and a pick of 1 = 3, for each of the 2 reads
        assertThat(scenario.steps()).hasSize(6);
        assertThat(scenario.id()).isEqualTo("LN-M01");
        assertThat(scenario.alignmentRow()).isEqualTo("LP-02");
        assertThat(scenario.tags()).contains("migrated");
        assertThat(scenario.derived()).containsEntry("$.status", "INT-LP02-STATUS");
        assertThat(scenario.migrated()).isNotNull();
        Step first = scenario.steps().getFirst();
        assertThat(first.id()).isEqualTo("get@11111111-1111-1111-1111-111111111111");
        assertThat(first.operation()).isEqualTo("loan.get");
        assertThat(first.actor()).isEqualTo("banker");
        assertThat(first.pathParams()).containsExactly(Map.entry("loanId", "11111111-1111-1111-1111-111111111111"));
        assertThat(first.expectStatus()).isEqualTo(200);
        assertThat(first.ignore()).containsExactly("$.createdAt");
        assertThat(scenario.steps().get(3).id()).isEqualTo("schedule@11111111-1111-1111-1111-111111111111");
        assertThat(scenario.steps().get(3).operation()).isEqualTo("loan.schedule");

        MigratedRun info = expanded.info();
        assertThat(info.monolithSide()).isEqualTo("legacy-rows");
        assertThat(info.snapshot()).containsEntry("database", "parity_test").containsEntry("rowCount", "3");
        assertThat(info.sample().seed()).isEqualTo("run-7");
        assertThat(info.sample().total()).isEqualTo(3);
        assertThat(info.sample().selected()).hasSize(3);
        assertThat(info.currency()).isEqualTo("USD (declared; the monolith stores none)");

        Exchange hit = expanded.monolith().execute("loan.schedule", "banker", Map.of("loanId", "22222222-2222-2222-2222-222222222222"), null, Map.of());
        assertThat(hit.status()).isEqualTo(200);
        assertThat(hit.body().get("file").asText()).isEqualTo("loan-schedule.sql");
    }

    @Test
    void validationRefusesADerivedRuleMissingFromTheRegistryAMissingProjectionAndAStatusRuleOnAMigratedScenario() {
        List<Scenario> scenarios = ScenarioCatalog.load(CATALOG.resolve("scenarios"));

        MigratedScenarioExpander.validate(scenarios, REGISTRY, CATALOG);

        DifferenceClassifier without = new DifferenceClassifier(List.of(matchless("INT-CURRENCY")));
        assertThatThrownBy(() -> MigratedScenarioExpander.validate(scenarios, without, CATALOG))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("LN-M01").hasMessageContaining("$.status").hasMessageContaining("INT-LP02-STATUS");
        assertThatThrownBy(() -> MigratedScenarioExpander.validate(scenarios, REGISTRY, Path.of("src/test/resources/catalog-fixture")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("migrated/loan-get.sql");
        DifferenceClassifier status = new DifferenceClassifier(List.of(matchless("INT-LP02-STATUS"), matchless("INT-CURRENCY"),
                new IntentionalDifference("INT-NOPE", "a 404 for a migrated key would hide a lost record",
                        new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-M01"),
                                Set.of(DifferenceKind.STATUS), List.of(), "200", "404"))));
        assertThatThrownBy(() -> MigratedScenarioExpander.validate(scenarios, status, CATALOG))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INT-NOPE").hasMessageContaining("STATUS").hasMessageContaining("migrated");
    }

    /** Review m3: a derived field cites a match-less rule; approving a matching rule must not approve a derivation too. */
    @Test
    void validationRefusesADerivedPathThatCitesAMatchingRule() {
        List<Scenario> scenarios = ScenarioCatalog.load(CATALOG.resolve("scenarios"));
        DifferenceClassifier matching = new DifferenceClassifier(List.of(matchless("INT-LP02-STATUS"),
                new IntentionalDifference("INT-CURRENCY", "the LP-01 currency rule",
                        new IntentionalDifference.Match(List.of("loan.*"), List.of(), List.of("LN-01"), List.of(),
                                Set.of(DifferenceKind.ADDED_IN_SERVICE), List.of("$.currency"), null, null,
                                Map.of("$.currency", List.of("\"USD\""))))));

        assertThatThrownBy(() -> MigratedScenarioExpander.validate(scenarios, matching, CATALOG))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("LN-M01").hasMessageContaining("$.currency").hasMessageContaining("INT-CURRENCY")
                .hasMessageContaining("match-less");
    }
}
