package com.bank.parity.migrated;

import com.bank.parity.run.MigratedRun;
import com.bank.parity.scenario.MigratedSpec;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Section 1.4 sample: everything up to a size, else min, max and a seeded md5 pick, deterministic per run id. */
class SampleSelectorTest {

    private static final List<String> KEYS = IntStream.range(0, 300).mapToObj(i -> "%08d-1111-1111-1111-111111111111".formatted(i)).toList();

    @Test
    void allKeysUpToTheLimitInProjectionOrder() {
        MigratedRun.Sample sample = SampleSelector.select(List.of("c", "a", "b"), new MigratedSpec.Sample(200, 20, true), "run-1");

        assertThat(sample.total()).isEqualTo(3);
        assertThat(sample.selected()).containsExactly("a", "b", "c");
        assertThat(sample.seed()).isEqualTo("run-1");
    }

    @Test
    void aboveTheLimitMinMaxAndASeededPickOfTheSizeDeterministically() {
        MigratedSpec.Sample spec = new MigratedSpec.Sample(200, 20, true);
        MigratedRun.Sample first = SampleSelector.select(KEYS, spec, "run-1");
        MigratedRun.Sample again = SampleSelector.select(KEYS, spec, "run-1");
        MigratedRun.Sample other = SampleSelector.select(KEYS, spec, "run-2");

        assertThat(first.total()).isEqualTo(300);
        assertThat(first.selected()).hasSize(22).contains(KEYS.getFirst(), KEYS.getLast()).isSorted();
        assertThat(first.selected()).isEqualTo(again.selected());
        assertThat(other.selected()).hasSize(22).isNotEqualTo(first.selected());
        assertThat(SampleSelector.select(KEYS, new MigratedSpec.Sample(200, 20, false), "run-1").selected()).hasSize(20);
    }

    @Test
    void thePickIsTheLowestMd5OfSeedAndKey() {
        MigratedSpec.Sample spec = new MigratedSpec.Sample(0, 1, false);
        List<String> keys = List.of("k1", "k2", "k3");
        String expected = keys.stream().min(java.util.Comparator.comparing(k -> SampleSelector.rank("seed", k))).orElseThrow();

        assertThat(SampleSelector.select(keys, spec, "seed").selected()).containsExactly(expected);
        assertThat(SampleSelector.rank("seed", "k1")).hasSize(32).matches("[0-9a-f]{32}");
    }
}
