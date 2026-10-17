package com.bank.parity.migrated;

import com.bank.parity.run.MigratedRun;
import com.bank.parity.scenario.MigratedSpec;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which migrated keys a run reads (section 1.4): every key when the projection holds at most {@code all-up-to}
 * rows; otherwise the smallest and largest key (so the boundaries are always read) plus {@code size} keys ranked
 * by {@code md5(seed || key)}, deterministic for one run id and spread differently for the next.
 */
public final class SampleSelector {

    private SampleSelector() {
    }

    public static MigratedRun.Sample select(List<String> keys, MigratedSpec.Sample spec, String seed) {
        List<String> sorted = new ArrayList<>(new LinkedHashSet<>(keys));
        sorted.sort(null);
        if (sorted.size() <= spec.allUpTo()) {
            return new MigratedRun.Sample(seed, sorted.size(), sorted);
        }
        Set<String> chosen = new LinkedHashSet<>();
        if (spec.minMax() && !sorted.isEmpty()) {
            chosen.add(sorted.getFirst());
            chosen.add(sorted.getLast());
        }
        List<String> ranked = new ArrayList<>(sorted);
        ranked.removeAll(chosen);
        ranked.sort(Comparator.comparing((String k) -> rank(seed, k)).thenComparing(Comparator.naturalOrder()));
        ranked.stream().limit(spec.size()).forEach(chosen::add);
        List<String> selected = sorted.stream().filter(chosen::contains).toList();
        return new MigratedRun.Sample(seed, sorted.size(), selected);
    }

    /** {@code md5(seed || key)} as lower-case hex: the rank of a key within one run. */
    static String rank(String seed, String key) {
        try {
            MessageDigest md5 = MessageDigest.getInstance("MD5");
            return HexFormat.of().formatHex(md5.digest((seed + key).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 is not available", e);
        }
    }
}
