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
    private static final Set<DifferenceKind> VALUE_KINDS =
            Set.of(DifferenceKind.VALUE, DifferenceKind.TYPE, DifferenceKind.ADDED_IN_SERVICE);
    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final String PATTERN_PREFIX = "re:";
    /** Unrelated values of each JSON type; a pinned pattern must reject every one of them. */
    private static final List<String> CATCH_ALL_PROBES = List.of("\"parity-probe ~!\"", "\"\"", "\"x\"",
            "\"0\"", "-0.5", "0", "true", "false", "null", "{}", "[]");

    /**
     * Loads and validates the registry. Unknown keys are refused (a typo must not widen a rule), and every rule
     * that accepts anything must name its owner, decision, approval state and scenario ids, pin exact statuses
     * for STATUS differences and paths for the others; 401, 403 and 429 are accepted only by rules with tags.
     */
    public static DifferenceClassifier load(Path yaml) {
        return load(yaml, java.time.LocalDate.now(java.time.ZoneOffset.UTC));
    }

    /**
     * As {@link #load(Path)}, judging {@code expires} against {@code today}: a rule past its expiry fails the load
     * until it is renewed or removed, and a {@code pending_decision} rule must carry one (it waits on a decision).
     */
    public static DifferenceClassifier load(Path yaml, java.time.LocalDate today) {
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
        rules.forEach(rule -> validateExpiry(rule, today, problems));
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
        } else if (rule.approved()) {
            if (blank(rule.approval().approvedBy())) {
                problems.add(id + ": an approved rule needs approvedBy");
            }
            if (!isoDate(rule.approval().approvedOn())) {
                problems.add(id + ": an approved rule needs approvedOn as YYYY-MM-DD");
            }
        }
        if (m.scenarios().isEmpty() || m.scenarios().stream().anyMatch(s -> s.contains("*"))) {
            problems.add(id + ": scenarios must list scenario ids");
        }
        if (m.kinds().isEmpty()) {
            problems.add(id + ": kinds are required");
        }
        if (m.kinds().contains(DifferenceKind.NOT_UNIFORM)) {
            problems.add(id + ": NOT_UNIFORM cannot be accepted (ADR-025 item 5: one fixed answer)");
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
        if (m.kinds().stream().anyMatch(VALUE_KINDS::contains) && !m.paths().isEmpty()) {
            if (m.serviceValues().isEmpty() && m.stepValues().isEmpty()) {
                problems.add(id + ": VALUE, TYPE and ADDED_IN_SERVICE rules must pin serviceValues or stepValues");
            } else {
                // every listed path must be pinned, or a second path would accept any value
                for (String path : m.paths()) {
                    boolean pinned = m.serviceValues().containsKey(path)
                            || (!m.stepValues().isEmpty() && m.stepValues().values().stream().allMatch(v -> v.containsKey(path)));
                    if (!pinned) {
                        problems.add(id + ": path " + path + " is not pinned in serviceValues or in every stepValues entry");
                    }
                }
            }
        }
        m.stepValues().forEach((key, values) -> {
            int slash = key.indexOf('/');
            if (slash <= 0 || slash == key.length() - 1) {
                problems.add(id + ": stepValues key " + key + " must be SCENARIO/stepId");
            } else if (!m.scenarios().contains(key.substring(0, slash))) {
                problems.add(id + ": stepValues key " + key + " is not in scenarios");
            }
            values.values().forEach(list -> checkPatterns(id, "stepValues", list, problems));
        });
        m.serviceValues().values().forEach(list -> checkPatterns(id, "serviceValues", list, problems));
    }

    private static void validateExpiry(IntentionalDifference rule, java.time.LocalDate today, List<String> problems) {
        if (rule.expires() == null) {
            if (rule.match() != null && rule.approval() != null
                    && rule.approval().state() == IntentionalDifference.Approval.State.PENDING_DECISION) {
                problems.add(rule.id() + ": a pending_decision rule needs expires as YYYY-MM-DD");
            }
            return;
        }
        if (!isoDate(rule.expires())) {
            problems.add(rule.id() + ": expires must be YYYY-MM-DD");
        } else if (java.time.LocalDate.parse(rule.expires()).isBefore(today)) {
            problems.add(rule.id() + ": expired on " + rule.expires() + "; renew or remove it");
        }
    }

    private static void checkPatterns(String id, String field, List<String> values, List<String> problems) {
        for (String v : values) {
            if (v.startsWith(PATTERN_PREFIX)) {
                try {
                    Pattern pattern = Pattern.compile(v.substring(PATTERN_PREFIX.length()));
                    // a pinned shape rejects every unrelated sample; one that matches any of them pins too little
                    CATCH_ALL_PROBES.stream().filter(probe -> pattern.matcher(probe).matches()).findFirst()
                            .ifPresent(probe -> problems.add(id + ": " + field + " pattern " + v
                                    + " accepts unrelated value " + probe + "; pin the shape"));
                } catch (java.util.regex.PatternSyntaxException e) {
                    problems.add(id + ": " + field + " pattern " + v + " does not compile");
                }
            }
        }
    }

    private static boolean isoDate(String value) {
        if (value == null || !ISO_DATE.matcher(value).matches()) {
            return false;
        }
        try {
            java.time.LocalDate.parse(value);
            return true;
        } catch (java.time.format.DateTimeParseException e) {
            return false;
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
        if (diff.kind() == DifferenceKind.NOT_UNIFORM) {
            return new Classified(diff, Verdict.REGRESSION, null);
        }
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
        if (!pinnedValuesAllow(m.serviceValues(), diff)) {
            return false;
        }
        if (!m.stepValues().isEmpty()) {
            Map<String, List<String>> forStep = ctx.stepId() == null ? null : m.stepValues().get(ctx.scenarioId() + "/" + ctx.stepId());
            return forStep != null && pinnedValuesAllow(forStep, diff);
        }
        return true;
    }

    private static boolean pinnedValuesAllow(Map<String, List<String>> pinned, Difference diff) {
        String actual = String.valueOf(diff.serviceValue());
        for (Map.Entry<String, List<String>> entry : pinned.entrySet()) {
            if (PathPattern.of(entry.getKey()).matchesOrIsAncestorOf(diff.path())
                    && entry.getValue().stream().noneMatch(v -> v.startsWith(PATTERN_PREFIX)
                            ? Pattern.matches(v.substring(PATTERN_PREFIX.length()), actual) : v.equals(actual))) {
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
