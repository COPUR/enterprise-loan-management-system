package com.bank.parity.scenario;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScenarioCatalogTest {

    private static final Path FIXTURE = Path.of("src/test/resources/catalog-fixture/scenarios");

    @Test
    void loadsScenariosWithStepsCapturesAndTags() {
        List<Scenario> scenarios = ScenarioCatalog.load(FIXTURE);

        assertThat(scenarios).extracting(Scenario::id).containsExactly("FX-01", "FX-02");
        Scenario first = scenarios.getFirst();
        assertThat(first.context()).isEqualTo("demo");
        assertThat(first.tags()).containsExactly("happy-path");
        assertThat(first.steps()).hasSize(2);
        Step create = first.steps().getFirst();
        assertThat(create.operation()).isEqualTo("demo.create");
        assertThat(create.actor()).isEqualTo("banker");
        assertThat(create.captures()).containsEntry("thingId", "$.id");
        assertThat(create.compare().name()).isEqualTo("STATUS_AND_BODY");
        assertThat(first.steps().get(1).pathParams()).containsEntry("thingId", "${thingId}");
        Step get = first.steps().get(1);
        assertThat(get.headers()).containsEntry("X-Consent-ID", "C-1");
        assertThat(get.query()).containsExactly(java.util.Map.entry("type", "pca"), java.util.Map.entry("segment", "RETAIL"));
        assertThat(get.compareHeaders()).containsExactly("X-OF-Cache");
        assertThat(get.pauseMs()).isEqualTo(1500L);
        assertThat(create.pauseMs()).isZero();
        assertThat(create.expectEvents()).containsExactly("thingCreated");
        assertThat(get.expectEvents()).isEmpty();
        // what the services side must write: per step, and per scenario over all its windows
        assertThat(create.expectServiceEvents()).containsExactly(java.util.Map.entry("thingCreated", 1));
        assertThat(get.expectServiceEvents()).isEmpty();
        assertThat(first.expectServiceEvents()).isEmpty();
        assertThat(scenarios.get(1).expectServiceEvents()).containsExactly(java.util.Map.entry("thingCreated", 0));
    }

    /** An expected count below zero means nothing; the load says which scenario. */
    @Test
    void aNegativeExpectedServiceEventCountIsRefused() {
        assertThatThrownBy(() -> ScenarioCatalog.load(Path.of("src/test/resources/catalog-invalid-expect")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FX-BAD").hasMessageContaining("expectServiceEvents");
    }

    /** A misspelt key must fail the load, or a guard such as expectEvents would be silently dropped. */
    @Test
    void anUnknownKeyInAScenarioOrStepIsRefused() {
        assertThatThrownBy(() -> ScenarioCatalog.load(Path.of("src/test/resources/catalog-unknown-key/step")))
                .hasMessageContaining("expectEvent")
                .hasMessageContaining("typo.yaml");
        assertThatThrownBy(() -> ScenarioCatalog.load(Path.of("src/test/resources/catalog-unknown-key/scenario")))
                .hasMessageContaining("\"tag\"");
    }

    @Test
    void filtersByContextAndId() {
        assertThat(ScenarioCatalog.load(FIXTURE, "demo", null)).hasSize(2);
        assertThat(ScenarioCatalog.load(FIXTURE, "other", null)).isEmpty();
        assertThat(ScenarioCatalog.load(FIXTURE, null, "FX-02")).extracting(Scenario::id).containsExactly("FX-02");
    }

    @Test
    void sameAsMustNameAnEarlierStepOfTheScenario() {
        assertThatThrownBy(() -> ScenarioCatalog.load(Path.of("src/test/resources/catalog-same-as")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SA-01 step other: sameAs unknown is not an earlier step");
    }

    @Test
    void duplicateIdsAreRejected() {
        assertThatThrownBy(() -> ScenarioCatalog.load(Path.of("src/test/resources/catalog-duplicates")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FX-01");
    }

    /** Section 1.4: a migrated scenario has a projection spec instead of steps; the expander writes the steps. */
    @Test
    void aMigratedScenarioLoadsItsSpecAndHasNoStepsUntilExpanded() {
        List<Scenario> scenarios = ScenarioCatalog.load(Path.of("src/test/resources/catalog-migrated/scenarios"));

        Scenario m = scenarios.getFirst();
        assertThat(m.id()).isEqualTo("LN-M01");
        assertThat(m.alignmentRow()).isEqualTo("LP-02");
        assertThat(m.steps()).isEmpty();
        assertThat(m.migrated()).isNotNull();
        assertThat(m.migrated().source()).isEqualTo("monolith-db");
        assertThat(m.migrated().key()).isEqualTo("loanId");
        assertThat(m.migrated().sample().allUpTo()).isEqualTo(2);
        assertThat(m.migrated().sample().size()).isEqualTo(1);
        assertThat(m.migrated().sample().minMax()).isTrue();
        assertThat(m.migrated().reads()).extracting(MigratedSpec.Read::operation).containsExactly("loan.get", "loan.schedule");
        assertThat(m.migrated().reads().getFirst().projection()).isEqualTo("migrated/loan-get.sql");
        assertThat(m.migrated().derived()).containsEntry("$.status", "INT-LP02-STATUS").containsEntry("$.currency", "INT-CURRENCY");
        assertThat(m.migrated().ignore()).containsExactly("$.createdAt");
        assertThat(m.derived()).isEqualTo(m.migrated().derived());
        Scenario defaults = scenarios.get(1);
        assertThat(defaults.migrated().sample()).isEqualTo(new MigratedSpec.Sample(200, 20, true));
        assertThat(ScenarioCatalog.load(FIXTURE).getFirst().migrated()).isNull();
    }

    @Test
    void aMigratedScenarioWithStepsOrAMisspeltSampleKeyIsRefused() {
        assertThatThrownBy(() -> ScenarioCatalog.load(Path.of("src/test/resources/catalog-migrated-invalid/steps")))
                .hasMessageContaining("LN-M09").hasMessageContaining("steps");
        assertThatThrownBy(() -> ScenarioCatalog.load(Path.of("src/test/resources/catalog-migrated-invalid/sample")))
                .hasMessageContaining("allUpTo");
    }
}
