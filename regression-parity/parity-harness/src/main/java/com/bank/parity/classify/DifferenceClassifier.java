package com.bank.parity.classify;

import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.json.PathPattern;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Looks a difference up in the registry of accepted changes. */
public final class DifferenceClassifier {

    private record Registry(List<IntentionalDifference> differences) {
    }

    private final List<IntentionalDifference> rules;

    public DifferenceClassifier(List<IntentionalDifference> rules) {
        this.rules = List.copyOf(rules);
    }

    private static final Pattern EXACT_STATUS = Pattern.compile("[1-5][0-9][0-9]");
    private static final Set<String> AUTHORIZATION_STATUSES = Set.of("401", "403", "429");

    /**
     * Loads and validates the registry. Unknown keys are refused (a typo must not widen a rule), and every rule
     * that accepts anything must name its owner, decision, approval state and scenario ids, pin exact statuses
     * for STATUS differences and paths for the others; 401, 403 and 429 are accepted only by rules with tags.
     */
    public static DifferenceClassifier load(Path yaml) {
        ObjectMapper mapper = JsonMapper.builder(new YAMLFactory())
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
                .build();
        Registry registry;
        try {
            registry = mapper.readValue(yaml.toFile(), Registry.class);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read intentional differences " + yaml + ": " + e.getMessage(), e);
        }
        List<IntentionalDifference> rules = registry.differences() == null ? List.of() : registry.differences();
        List<String> problems = new ArrayList<>();
        rules.forEach(rule -> validate(rule, problems));
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("invalid intentional differences " + yaml + ":\n  " + String.join("\n  ", problems));
        }
        return new DifferenceClassifier(rules);
    }

    private static void validate(IntentionalDifference rule, List<String> problems) {
        IntentionalDifference.Match m = rule.match();
        if (m == null) {
            return;
        }
        String id = rule.id();
        if (blank(rule.owner())) {
            problems.add(id + ": owner is required");
        }
        if (blank(rule.decision())) {
            problems.add(id + ": decision is required");
        }
        if (rule.approval() == null || rule.approval().state() == null) {
            problems.add(id + ": approval is required");
        }
        if (m.scenarios().isEmpty() || m.scenarios().stream().anyMatch(s -> s.contains("*"))) {
            problems.add(id + ": scenarios must list scenario ids");
        }
        if (m.kinds().isEmpty()) {
            problems.add(id + ": kinds are required");
        }
        if (m.kinds().isEmpty() || m.kinds().contains(DifferenceKind.STATUS)) {
            if (m.monolithStatus() == null || !EXACT_STATUS.matcher(m.monolithStatus()).matches()) {
                problems.add(id + ": monolithStatus must be an exact code");
            }
            if (m.serviceStatus() == null || !EXACT_STATUS.matcher(m.serviceStatus()).matches()) {
                problems.add(id + ": serviceStatus must be an exact code");
            } else if (AUTHORIZATION_STATUSES.contains(m.serviceStatus()) && m.tags().isEmpty()) {
                problems.add(id + ": accepting " + m.serviceStatus() + " needs an authorization tag");
            }
        }
        if (m.kinds().stream().anyMatch(k -> k != DifferenceKind.STATUS) && m.paths().isEmpty()) {
            problems.add(id + ": paths are required");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    public List<IntentionalDifference> rules() {
        return rules;
    }

    /** @return the rule with this id, or null */
    public IntentionalDifference rule(String id) {
        return rules.stream().filter(r -> r.id().equals(id)).findFirst().orElse(null);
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
        if (!m.steps().isEmpty() && (ctx.stepId() == null
                || !m.steps().contains(ctx.scenarioId() + "/" + ctx.stepId()))) {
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
        if (!m.paths().isEmpty() && m.paths().stream().noneMatch(p -> PathPattern.of(p).matchesOrIsAncestorOf(diff.path()))) {
            return false;
        }
        for (Map.Entry<String, List<String>> pinned : m.serviceValues().entrySet()) {
            if (PathPattern.of(pinned.getKey()).matchesOrIsAncestorOf(diff.path())
                    && !pinned.getValue().contains(String.valueOf(diff.serviceValue()))) {
                return false;
            }
        }
        return true;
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
