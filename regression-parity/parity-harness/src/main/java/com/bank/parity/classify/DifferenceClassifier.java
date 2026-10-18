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

    private static final Pattern STATUS_PIN_PATH = Pattern.compile("\\$(\\.[A-Za-z_][A-Za-z0-9_]*)*");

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
    /** The largest minor unit an amountAtScale pin may name (ISO 4217 stops at 4, e.g. CLF). */
    private static final int MAX_AMOUNT_SCALE = 4;
    /**
     * A plain decimal as an amount is written: digits with an optional fraction, no exponent, no trailing text.
     * A leading minus is a figure (a debit); a leading plus is refused (round-13 DevSecOps should-fix: "+25" is
     * not how any side writes an amount, so it is not read as 25).
     */
    private static final Pattern PLAIN_DECIMAL = Pattern.compile("-?[0-9]+(\\.[0-9]+)?");
    private static final String FREE_PATTERN_PREFIX = "re:";
    private static final String SHAPE_PREFIX = "shape:";
    /**
     * The only value shapes a rule may pin instead of an exact value, matched against the compact JSON value. A free
     * regular expression is refused: no list of probes proves a crafted pattern pins anything.
     */
    private static final Map<String, Pattern> SHAPES = new java.util.TreeMap<>(Map.of(
            "currency", Pattern.compile("\"[A-Z]{3}\""),
            "iso-date", Pattern.compile("\"\\d{4}-\\d{2}-\\d{2}\""),
            "iso-instant", Pattern.compile("\"\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,9})?Z\""),
            "uuid", Pattern.compile("\"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\""),
            // a service-generated aggregate id the scenario never sees in a response (RISK-<uuid>, CMP-<uuid>):
            // an upper-case prefix, a dash and a UUID in either case
            "prefixed-uuid", Pattern.compile("\"[A-Z][A-Z0-9]*-[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\"")));

    /**
     * Loads and validates the registry. Unknown keys are refused (a typo must not widen a rule); every rule, with or
     * without a match, must name its owner, decision and approval state (an approved one its approver and date);
     * every rule that accepts anything must list scenario ids, pin exact statuses for STATUS differences and paths
     * for the others; 401, 403 and 429 are accepted only by rules with tags.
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
        String id = rule.id();
        // governance fields first: a match-less rule documents a derivation (cited from a migrated scenario) and
        // gates --cutover like any other, so it needs the same owner, decision and signed approval (review m2)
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
        if (m == null) {
            return;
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
        if (m.kinds().contains(DifferenceKind.STATE_NOT_PERSISTED)) {
            problems.add(id + ": STATE_NOT_PERSISTED cannot be accepted (a side's read-back must agree with its own answer)");
        }
        if (m.kinds().contains(DifferenceKind.DERIVED)) {
            problems.add(id + ": DERIVED is never matched; a derived field cites a match-less rule from the scenario");
        }
        if (m.kinds().contains(DifferenceKind.SERVICE_EVENT_EXPECTED)) {
            problems.add(id + ": SERVICE_EVENT_EXPECTED cannot be accepted (the scenario says what the services side must write)");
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
        if (m.amountAtScale() != null) {
            // an amount-at-scale pin holds both sides of a VALUE difference (equal figures, the service's at the
            // currency's minor unit); it says nothing about a TYPE, MISSING or ADDED difference, so those kinds
            // cannot ride on it (round-13 DevSecOps finding: a serviceValues pin alone never reads the monolith side)
            if (m.amountAtScale() < 0 || m.amountAtScale() > MAX_AMOUNT_SCALE) {
                problems.add(id + ": amountAtScale must be 0.." + MAX_AMOUNT_SCALE + " (a currency's minor unit), not " + m.amountAtScale());
            }
            if (!m.kinds().equals(Set.of(DifferenceKind.VALUE))) {
                problems.add(id + ": amountAtScale holds a VALUE difference only; kinds must be [VALUE]");
            }
            // every rule with a match already names its scenarios; an amount-at-scale pin is further held to the
            // steps it was seen on, so a scale change elsewhere in the scenario stays a regression (round-13
            // DevSecOps should-fix)
            if (m.steps().isEmpty()) {
                problems.add(id + ": an amountAtScale rule must list steps (SCENARIO/stepId)");
            }
        }
        if (m.kinds().stream().anyMatch(VALUE_KINDS::contains) && !m.paths().isEmpty() && m.amountAtScale() == null) {
            if (m.serviceValues().isEmpty() && m.stepValues().isEmpty()) {
                problems.add(id + ": VALUE, TYPE and ADDED_IN_SERVICE rules must pin serviceValues or stepValues");
            } else {
                // every listed path must be pinned somewhere, or a second path would accept any value; under
                // stepValues a step accepts only the paths its own entry (or serviceValues) pins, see applies()
                for (String path : m.paths()) {
                    boolean pinned = m.serviceValues().containsKey(path)
                            || m.stepValues().values().stream().anyMatch(v -> v.containsKey(path));
                    if (!pinned) {
                        problems.add(id + ": path " + path + " is not pinned in serviceValues or in any stepValues entry");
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
        validateMonolithPins(id, m, problems);
        if (acceptsStatus(m)) {
            java.util.stream.Stream.concat(m.serviceValues().keySet().stream(),
                            m.stepValues().values().stream().flatMap(v -> v.keySet().stream()))
                    .filter(path -> !STATUS_PIN_PATH.matcher(path).matches())
                    .distinct()
                    .forEach(path -> problems.add(id + ": a STATUS rule pins the service body only at $ or $.field paths, not " + path));
        }
    }

    /**
     * A monolith-side pin ({@code monolithValues}, {@code monolithStepValues}) is held to the rule's own shape: it
     * reads the monolith's value of a paired difference, so it cannot ride on a STATUS rule (whose monolith side is
     * monolithStatus) or an ADDED_IN_SERVICE one (the monolith has no value there); every path it pins must be one
     * of the rule's paths, every step one of the rule's steps, and every pin lists at least one exact value or named
     * shape (round-13 DevSecOps finding: a service-side pin alone never reads the monolith side).
     */
    private static void validateMonolithPins(String id, IntentionalDifference.Match m, List<String> problems) {
        if (m.monolithValues().isEmpty() && m.monolithStepValues().isEmpty()) {
            return;
        }
        if (m.kinds().contains(DifferenceKind.STATUS) || m.kinds().contains(DifferenceKind.ADDED_IN_SERVICE)) {
            problems.add(id + ": monolithValues and monolithStepValues hold paired differences only"
                    + " (VALUE, TYPE, MISSING_IN_SERVICE); kinds must not include STATUS or ADDED_IN_SERVICE");
        }
        m.monolithValues().forEach((path, values) -> {
            if (!m.paths().contains(path)) {
                problems.add(id + ": monolithValues path " + path + " is not in paths");
            }
            checkMonolithPin(id, "monolithValues", path, values, problems);
        });
        m.monolithStepValues().forEach((key, byPath) -> {
            int slash = key.indexOf('/');
            if (slash <= 0 || slash == key.length() - 1) {
                problems.add(id + ": monolithStepValues key " + key + " must be SCENARIO/stepId");
            } else if (!m.steps().contains(key)) {
                problems.add(id + ": monolithStepValues key " + key + " is not in steps");
            }
            byPath.forEach((path, values) -> {
                if (!m.paths().contains(path)) {
                    problems.add(id + ": monolithStepValues path " + path + " on " + key + " is not in paths");
                }
                checkMonolithPin(id, "monolithStepValues", path, values, problems);
            });
        });
    }

    private static void checkMonolithPin(String id, String field, String path, List<String> values, List<String> problems) {
        if (values == null || values.isEmpty()) {
            problems.add(id + ": " + field + " path " + path + " pins no value");
            return;
        }
        checkPatterns(id, field, values, problems);
    }

    private static void validateExpiry(IntentionalDifference rule, java.time.LocalDate today, List<String> problems) {
        if (rule.expires() == null) {
            if (rule.approval() != null && rule.approval().state() == IntentionalDifference.Approval.State.PENDING_DECISION) {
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
            if (v.startsWith(FREE_PATTERN_PREFIX)) {
                problems.add(id + ": " + field + " value " + v + " is a free pattern; use a named shape ("
                        + shapeNames() + ") or an exact value");
            } else if (v.startsWith(SHAPE_PREFIX) && !SHAPES.containsKey(v.substring(SHAPE_PREFIX.length()))) {
                problems.add(id + ": " + field + " value " + v + " is not a known shape (" + shapeNames() + ")");
            }
        }
    }

    private static String shapeNames() {
        return String.join(", ", SHAPES.keySet().stream().map(n -> SHAPE_PREFIX + n).toList());
    }

    private static boolean allows(String pinned, String actual) {
        if (pinned.startsWith(SHAPE_PREFIX)) {
            Pattern shape = SHAPES.get(pinned.substring(SHAPE_PREFIX.length()));
            return shape != null && shape.matcher(actual).matches();
        }
        return pinned.equals(actual);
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
        if (diff.kind() == DifferenceKind.NOT_UNIFORM || diff.kind() == DifferenceKind.STATE_NOT_PERSISTED
                || diff.kind() == DifferenceKind.DERIVED || diff.kind() == DifferenceKind.SERVICE_EVENT_EXPECTED) {
            return new Classified(diff, Verdict.REGRESSION, null);
        }
        for (IntentionalDifference rule : rules) {
            if (rule.match() != null && applies(rule.match(), ctx, diff)) {
                return new Classified(diff, Verdict.INTENTIONAL, rule.id());
            }
        }
        // what a service-only event carries (its key, a field) is the service's behaviour nobody vouched for: a
        // REGRESSION, not an additive extra, until a rule pins it (round-12 re-check, RM1)
        Verdict verdict = diff.kind() == DifferenceKind.ADDED_IN_SERVICE && !isEventLeafPath(diff.path())
                ? Verdict.ADDITIVE : Verdict.REGRESSION;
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
            return status(m.monolithStatus(), diff.monolithValue()) && status(m.serviceStatus(), diff.serviceValue())
                    && serviceBodyAllowed(m, ctx);
        }
        if (!m.paths().isEmpty() && m.paths().stream().noneMatch(p -> PathPattern.of(p).matchesOrIsAncestorOf(diff.path()))) {
            return false;
        }
        if (m.amountAtScale() != null && !amountAtScale(m.amountAtScale(), diff)) {
            return false;
        }
        Map<String, List<String>> forStep = ctx.stepId() == null ? null : m.stepValues().get(ctx.scenarioId() + "/" + ctx.stepId());
        if (diff.kind() == DifferenceKind.ADDED_IN_SERVICE && isEventLeafPath(diff.path())
                && !pinsLeaf(m.serviceValues(), diff.path()) && (forStep == null || !pinsLeaf(forStep, diff.path()))) {
            // a count pin says how many, nothing about what the events carry: a rule accepts a service-only event's
            // key or field leaf only where it pins that leaf itself (round-12 re-check, RM1)
            return false;
        }
        if (!pinnedValuesAllow(m.serviceValues(), diff)) {
            return false;
        }
        if (!monolithPinnedValuesAllow(m.monolithValues(), diff)) {
            return false;
        }
        if (!m.monolithStepValues().isEmpty()) {
            // the monolith side per step, mirroring stepValues: only a listed step is accepted, and on it only a path
            // its own entry (or monolithValues) pins, at a monolith value that entry lists
            Map<String, List<String>> monolithForStep = ctx.stepId() == null ? null
                    : m.monolithStepValues().get(ctx.scenarioId() + "/" + ctx.stepId());
            if (monolithForStep == null || !monolithPinnedValuesAllow(monolithForStep, diff)
                    || !(pins(m.monolithValues(), diff.path()) || pins(monolithForStep, diff.path()))) {
                return false;
            }
        }
        if (!m.stepValues().isEmpty()) {
            // a step accepts only what its own entry (or serviceValues) pins: an entry pinning one event name does
            // not accept another listed name on that step (review round 12, M6); for a service-only event's leaf the
            // step's own entry must name the event (its count, or the leaf), or a key pinned once in serviceValues
            // would accept the event on a step that never accepted its count
            if (forStep == null || !pinnedValuesAllow(forStep, diff)) {
                return false;
            }
            return isEventLeafPath(diff.path()) ? pins(forStep, diff.path())
                    : pins(m.serviceValues(), diff.path()) || pins(forStep, diff.path());
        }
        return true;
    }

    /**
     * An amount-at-scale pin reads both sides of a VALUE difference: the monolith's and the service's values must be
     * plain decimals (a JSON string or number), numerically equal, and the service's must carry exactly {@code scale}
     * decimal places. So "25" -> "25.00" passes at scale 2; "26" -> "25.00", "250" -> "25.00", "25" -> "25.01",
     * "25" -> "250" and "25" -> "25.0" do not. Any other kind of difference is never held by it.
     */
    private static boolean amountAtScale(int scale, Difference diff) {
        if (diff.kind() != DifferenceKind.VALUE) {
            return false;
        }
        java.math.BigDecimal monolith = plainDecimal(diff.monolithValue());
        java.math.BigDecimal service = plainDecimal(diff.serviceValue());
        return monolith != null && service != null && monolith.compareTo(service) == 0 && service.scale() == scale;
    }

    /** @return the compact JSON value (a quoted string or a bare number) as a decimal, or null when it is neither */
    private static java.math.BigDecimal plainDecimal(String compactJson) {
        if (compactJson == null) {
            return null;
        }
        String text = compactJson.length() >= 2 && compactJson.startsWith("\"") && compactJson.endsWith("\"")
                ? compactJson.substring(1, compactJson.length() - 1) : compactJson;
        return PLAIN_DECIMAL.matcher(text).matches() ? new java.math.BigDecimal(text) : null;
    }

    private static boolean pins(Map<String, List<String>> pinned, String path) {
        return pinned.keySet().stream().anyMatch(p -> PathPattern.of(p).matchesOrIsAncestorOf(path));
    }

    /** A pin on the leaf itself (or an ancestor below the count path): {@code $events.<name>[*].key}, never the count. */
    private static boolean pinsLeaf(Map<String, List<String>> pinned, String path) {
        return pinned.keySet().stream().anyMatch(p -> !isEventCountPath(p) && PathPattern.of(p).matchesOrIsAncestorOf(path));
    }

    /** {@code $events.<name>}: a per-name count path, whose pin is the count and says nothing about the events' fields. */
    private static boolean isEventCountPath(String path) {
        String prefix = "$events.";
        if (!path.startsWith(prefix) || path.startsWith(prefix + "unmapped.")) {
            return false;
        }
        String name = path.substring(prefix.length());
        return !name.isEmpty() && name.indexOf('[') < 0 && name.indexOf('.') < 0;
    }

    /** {@code $events.<name>[i].key} or {@code [i].<field>}: what one event of a mapped name carries. */
    private static boolean isEventLeafPath(String path) {
        String prefix = "$events.";
        if (!path.startsWith(prefix) || path.startsWith(prefix + "unmapped.")) {
            return false;
        }
        String rest = path.substring(prefix.length());
        int bracket = rest.indexOf('[');
        return bracket > 0 && rest.substring(0, bracket).indexOf('.') < 0;
    }

    /**
     * A rule that accepts a status change and pins values also checks the service's body on that status change:
     * each pinned field must be there and hold an allowed value, so a rule accepting 200 -> 422 does not accept
     * every 422, and one accepting 500 -> 200 does not accept every 200.
     */
    private static boolean serviceBodyAllowed(IntentionalDifference.Match m, DifferenceContext ctx) {
        if (!acceptsStatus(m) || (m.serviceValues().isEmpty() && m.stepValues().isEmpty())) {
            return true;
        }
        if (!bodyHolds(m.serviceValues(), ctx.serviceBody())) {
            return false;
        }
        if (m.stepValues().isEmpty()) {
            return true;
        }
        Map<String, List<String>> forStep = ctx.stepId() == null ? null : m.stepValues().get(ctx.scenarioId() + "/" + ctx.stepId());
        return forStep != null && bodyHolds(forStep, ctx.serviceBody());
    }

    private static boolean bodyHolds(Map<String, List<String>> pinned, com.fasterxml.jackson.databind.JsonNode body) {
        for (Map.Entry<String, List<String>> entry : pinned.entrySet()) {
            com.fasterxml.jackson.databind.JsonNode node = body;
            String path = entry.getKey();
            if (path.length() > 1) {
                for (String field : path.substring(2).split("\\.")) {
                    node = node == null ? null : node.get(field);
                }
            }
            if (node == null || node.isMissingNode()) {
                return false;
            }
            String actual = node.toString();
            if (entry.getValue().stream().noneMatch(v -> allows(v, actual))) {
                return false;
            }
        }
        return true;
    }

    private static boolean acceptsStatus(IntentionalDifference.Match m) {
        return m.kinds().contains(DifferenceKind.STATUS);
    }

    /**
     * Each pin whose path is the difference's or an ancestor of it must allow the service value. An event count pin
     * ({@code $events.<name>}) on a service-only event (ADDED_IN_SERVICE) is the exception: it pins the count only,
     * and the key and field leaves beneath it ({@code $events.<name>[i].key}, ...) are held by pins of their own
     * ({@code $events.<name>[*].key}), which {@link #applies} requires before a leaf is accepted at all. For a
     * paired comparison (VALUE, TYPE) the count pin is an ordinary ancestor pin: a rule pinning a count accepts no
     * field difference beneath it (round-12 re-check, r3).
     */
    private static boolean pinnedValuesAllow(Map<String, List<String>> pinned, Difference diff) {
        String actual = String.valueOf(diff.serviceValue());
        for (Map.Entry<String, List<String>> entry : pinned.entrySet()) {
            boolean constrains = isEventCountPath(entry.getKey()) && diff.kind() == DifferenceKind.ADDED_IN_SERVICE
                    ? entry.getKey().equals(diff.path())
                    : PathPattern.of(entry.getKey()).matchesOrIsAncestorOf(diff.path());
            if (constrains && entry.getValue().stream().noneMatch(v -> allows(v, actual))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Each monolith-side pin whose path is the difference's or an ancestor of it must allow the monolith's value,
     * with the same exact-or-shape semantics as a service pin ({@link #allows}). A difference the monolith has no
     * value for is never allowed by a pin that covers its path.
     */
    private static boolean monolithPinnedValuesAllow(Map<String, List<String>> pinned, Difference diff) {
        String actual = diff.monolithValue();
        for (Map.Entry<String, List<String>> entry : pinned.entrySet()) {
            if (PathPattern.of(entry.getKey()).matchesOrIsAncestorOf(diff.path())
                    && (actual == null || entry.getValue().stream().noneMatch(v -> allows(v, actual)))) {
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
