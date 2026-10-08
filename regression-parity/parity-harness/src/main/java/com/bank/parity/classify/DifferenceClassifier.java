package com.bank.parity.classify;

import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.json.PathPattern;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

/** Looks a difference up in the registry of accepted changes. */
public final class DifferenceClassifier {

    private record Registry(List<IntentionalDifference> differences) {
    }

    private final List<IntentionalDifference> rules;

    public DifferenceClassifier(List<IntentionalDifference> rules) {
        this.rules = List.copyOf(rules);
    }

    public static DifferenceClassifier load(Path yaml) {
        ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
        try {
            Registry registry = mapper.readValue(yaml.toFile(), Registry.class);
            return new DifferenceClassifier(registry.differences() == null ? List.of() : registry.differences());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read intentional differences " + yaml, e);
        }
    }

    public List<IntentionalDifference> rules() {
        return rules;
    }

    public Classified classify(DifferenceContext ctx, Difference diff) {
        for (IntentionalDifference rule : rules) {
            if (rule.match() != null && applies(rule.match(), ctx, diff)) {
                return new Classified(diff, Verdict.INTENTIONAL, rule.id());
            }
        }
        Verdict verdict = diff.kind() == DifferenceKind.ADDED_IN_SERVICE ? Verdict.ADDITIVE : Verdict.REGRESSION;
        return new Classified(diff, verdict, null);
    }

    private static boolean applies(IntentionalDifference.Match m, DifferenceContext ctx, Difference diff) {
        if (!m.operations().isEmpty() && m.operations().stream().noneMatch(g -> glob(g, ctx.operation()))) {
            return false;
        }
        if (!m.scenarios().isEmpty() && m.scenarios().stream().noneMatch(g -> glob(g, ctx.scenarioId()))) {
            return false;
        }
        if (!m.tags().isEmpty() && m.tags().stream().noneMatch(ctx.tags()::contains)) {
            return false;
        }
        if (!m.kinds().isEmpty() && !m.kinds().contains(diff.kind())) {
            return false;
        }
        if (diff.kind() == DifferenceKind.STATUS) {
            return status(m.monolithStatus(), diff.monolithValue()) && status(m.serviceStatus(), diff.serviceValue());
        }
        return m.paths().isEmpty() || m.paths().stream().anyMatch(p -> PathPattern.of(p).matchesOrIsAncestorOf(diff.path()));
    }

    private static boolean status(String expected, String actual) {
        if (expected == null || expected.isBlank()) {
            return true;
        }
        if (actual == null) {
            return false;
        }
        if (expected.endsWith("xx")) {
            return actual.startsWith(expected.substring(0, 1));
        }
        return expected.equals(actual);
    }

    private static boolean glob(String glob, String value) {
        if (value == null) {
            return false;
        }
        String regex = Pattern.quote(glob).replace("*", "\\E.*\\Q");
        return value.matches(regex);
    }
}
