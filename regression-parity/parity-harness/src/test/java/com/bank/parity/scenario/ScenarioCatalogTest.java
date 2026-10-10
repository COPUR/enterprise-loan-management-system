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
}
