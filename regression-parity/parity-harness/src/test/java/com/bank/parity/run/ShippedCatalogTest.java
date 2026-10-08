package com.bank.parity.run;

import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.scenario.Step;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** The catalog the suite ships: it loads under the strict registry rules and every rule points at real scenarios. */
class ShippedCatalogTest {

    private static final Path CATALOG = Path.of("../catalog");

    @Test
    void theShippedCatalogLoadsAndEveryRuleNamesExistingScenariosAndSteps() {
        ParityRun.Catalog catalog = ParityRun.Catalog.load(CATALOG);
        List<Scenario> scenarios = ScenarioCatalog.load(CATALOG.resolve("scenarios"));
        Set<String> scenarioIds = new HashSet<>();
        Set<String> stepIds = new HashSet<>();
        for (Scenario s : scenarios) {
            scenarioIds.add(s.id());
            for (Step st : s.steps()) {
                stepIds.add(s.id() + "/" + st.id());
            }
        }

        List<String> dangling = new ArrayList<>();
        for (IntentionalDifference rule : catalog.classifier().rules()) {
            if (rule.match() == null) {
                continue;
            }
            if (rule.match().scenarios() != null) {
                rule.match().scenarios().stream().filter(id -> !scenarioIds.contains(id))
                        .forEach(id -> dangling.add(rule.id() + " scenario " + id));
            }
            if (rule.match().steps() != null) {
                rule.match().steps().stream().filter(id -> !stepIds.contains(id))
                        .forEach(id -> dangling.add(rule.id() + " step " + id));
            }
        }

        assertThat(scenarios).isNotEmpty();
        assertThat(catalog.classifier().rules()).isNotEmpty();
        assertThat(dangling).isEmpty();
    }
}
