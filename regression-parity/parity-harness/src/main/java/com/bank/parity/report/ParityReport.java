package com.bank.parity.report;

import com.bank.parity.classify.Classified;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.run.ScenarioResult;
import com.bank.parity.run.StepResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/** Aggregated run outcome; writes parity-report.json (machine) and parity-report.md (people). */
public final class ParityReport {

    private final String runId;
    private final List<ScenarioResult> scenarios;
    private final Map<String, String> metadata;
    private final Map<String, IntentionalDifference> registry;
    private final Map<String, String> revisions;

    /**
     * What a run compares: HTTP status, the bodies and the headers a step lists in compareHeaders. Domain
     * events and stored state are not compared (ADR-029 section 2.3), so no run is full parity yet.
     */
    public static final String SCOPE = "response-only";

    /** What ADR-029 section 2.3 asks for and no run compares yet; a cut-over run fails while this is not empty. */
    public static final List<String> NOT_COMPARED = List.of("domain events", "stored state after commands");

    /**
     * What the gate demands (governance ruling 2026-10-08, ADR-029 section 2.5). Every gate fails on NOT_RUNNABLE.
     * {@code allowNotRunnable}: for local debugging only, a run whose only failures are NOT_RUNNABLE scenarios is
     * INCOMPLETE (exit 0) instead of FAILED; never PASSED, and never a matrix parity label. {@code cutover}: also
     * every accepted difference must come from a rule the registry marks {@code approved} (no cut-over on proposed
     * or pending rules); cannot be combined with allowNotRunnable.
     */
    public record Gate(boolean allowNotRunnable, boolean cutover) {
        public static final Gate PARITY = new Gate(false, false);
        public static final Gate CUTOVER = new Gate(false, true);
        public static final Gate ALLOW_NOT_RUNNABLE = new Gate(true, false);

        public Gate {
            if (allowNotRunnable && cutover) {
                throw new IllegalArgumentException("a cut-over run cannot allow NOT_RUNNABLE scenarios");
            }
        }

        public String mode() {
            return cutover ? "cutover" : allowNotRunnable ? "allow-not-runnable" : "parity";
        }
    }

    /** The gate verdict. INCOMPLETE: only NOT_RUNNABLE scenarios failed and the run allowed them (exit 0). */
    public enum Outcome { PASSED, FAILED, INCOMPLETE }

    private ParityReport(String runId, List<ScenarioResult> scenarios, Map<String, String> metadata,
                         Map<String, IntentionalDifference> registry, Map<String, String> revisions) {
        this.runId = runId;
        this.scenarios = List.copyOf(scenarios);
        this.metadata = new LinkedHashMap<>(metadata);
        this.registry = Map.copyOf(registry);
        this.revisions = new TreeMap<>(revisions);
    }

    /** The commits this run tested, by name (monolith, service ids); written as a JSON object. */
    public ParityReport withRevisions(Map<String, String> revisions) {
        return new ParityReport(runId, scenarios, metadata, registry, revisions);
    }

    public static ParityReport of(List<ScenarioResult> scenarios, String runId) {
        return new ParityReport(runId, scenarios, Map.of(), Map.of(), Map.of());
    }

    public static ParityReport of(List<ScenarioResult> scenarios, String runId, Map<String, String> metadata) {
        return new ParityReport(runId, scenarios, metadata, Map.of(), Map.of());
    }

    /** With the registry, so the report can name each used rule's owner, decision and approval state. */
    public static ParityReport of(List<ScenarioResult> scenarios, String runId, Map<String, String> metadata,
                                  Map<String, IntentionalDifference> registry) {
        return new ParityReport(runId, scenarios, metadata, registry, Map.of());
    }

    /** One accepted-difference rule this run relied on, and the scenarios that used it. */
    public record RuleUse(String id, String approval, String owner, String decision, List<String> scenarios) {
    }

    /** Rules that accepted at least one difference, in rule-id order. */
    public List<RuleUse> rulesUsed() {
        Map<String, Set<String>> uses = new TreeMap<>();
        for (ScenarioResult s : scenarios) {
            for (StepResult st : s.steps()) {
                for (Classified c : st.differences()) {
                    if (c.verdict() == Verdict.INTENTIONAL && c.ruleId() != null) {
                        uses.computeIfAbsent(c.ruleId(), k -> new LinkedHashSet<>()).add(s.scenarioId());
                    }
                }
            }
        }
        List<RuleUse> used = new ArrayList<>();
        uses.forEach((id, scenarioIds) -> {
            IntentionalDifference rule = registry.get(id);
            String approval = rule == null ? null : approvalOf(rule);
            used.add(new RuleUse(id, approval, rule == null ? null : rule.owner(), rule == null ? null : rule.decision(),
                    List.copyOf(scenarioIds)));
        });
        return used;
    }

    private static String approvalOf(IntentionalDifference rule) {
        return rule.approval() == null || rule.approval().state() == null
                ? null : rule.approval().state().name().toLowerCase();
    }

    public List<ScenarioResult> scenarios() {
        return scenarios;
    }

    public Map<Verdict, Integer> totals() {
        Map<Verdict, Integer> totals = new EnumMap<>(Verdict.class);
        for (Verdict v : Verdict.values()) {
            totals.put(v, 0);
        }
        scenarios.forEach(s -> totals.merge(s.verdict(), 1, Integer::sum));
        return totals;
    }

    /**
     * Gate: every scenario executed and none has an unaccepted difference.
     */
    public boolean passed() {
        return passed(Gate.PARITY);
    }

    public boolean passed(Gate gate) {
        return outcome(gate) == Outcome.PASSED;
    }

    public Outcome outcome(Gate gate) {
        List<String> failures = gateFailures(gate);
        if (failures.isEmpty()) {
            return Outcome.PASSED;
        }
        Set<String> notRunnableLines = scenarios.stream().filter(s -> s.verdict() == Verdict.NOT_RUNNABLE)
                .map(s -> s.scenarioId() + " " + Verdict.NOT_RUNNABLE).collect(Collectors.toSet());
        boolean onlyNotRunnable = notRunnableLines.containsAll(failures);
        return gate.allowNotRunnable() && onlyNotRunnable ? Outcome.INCOMPLETE : Outcome.FAILED;
    }

    public int notRunnable() {
        return (int) scenarios.stream().filter(s -> s.verdict() == Verdict.NOT_RUNNABLE).count();
    }

    public List<String> gateFailures() {
        return gateFailures(Gate.PARITY);
    }

    /** Why the gate fails, one line per reason; empty when it passes. */
    public List<String> gateFailures(Gate gate) {
        List<String> reasons = new ArrayList<>();
        if (scenarios.isEmpty()) {
            reasons.add("no scenarios were selected");
            return reasons;
        }
        if (scenarios.stream().allMatch(s -> s.verdict() == Verdict.NOT_RUNNABLE)) {
            reasons.add("no scenario executed: all " + scenarios.size() + " are NOT_RUNNABLE");
        }
        for (ScenarioResult s : scenarios) {
            if (s.verdict().failsGate() || s.verdict() == Verdict.NOT_RUNNABLE) {
                reasons.add(s.scenarioId() + " " + s.verdict());
            }
        }
        if (gate.cutover()) {
            if (!NOT_COMPARED.isEmpty()) {
                reasons.add(SCOPE + " parity (--cutover): not compared: " + String.join(", ", NOT_COMPARED)
                        + " (ADR-029 section 2.3)");
            }
            for (RuleUse use : rulesUsed()) {
                if (use.approval() == null) {
                    reasons.add(use.id() + " is not in the registry (--cutover): used by " + String.join(", ", use.scenarios()));
                } else if (!"approved".equals(use.approval())) {
                    reasons.add(use.id() + " is " + use.approval() + ", not approved (--cutover): used by "
                            + String.join(", ", use.scenarios()));
                }
            }
        }
        return reasons;
    }

    public void write(Path dir) {
        write(dir, Gate.PARITY);
    }

    public void write(Path dir, Gate gate) {
        try {
            Files.createDirectories(dir);
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("runId", runId);
            json.put("metadata", metadata);
            json.put("scope", SCOPE);
            json.put("notCompared", NOT_COMPARED);
            json.put("revisions", revisions);
            json.put("passed", passed(gate));
            json.put("verdict", outcome(gate));
            json.put("notRunnable", notRunnable());
            json.put("mode", gate.mode());
            json.put("requireAll", !gate.allowNotRunnable());
            json.put("cutover", gate.cutover());
            json.put("gateFailures", gateFailures(gate));
            json.put("totals", totals());
            json.put("rulesUsed", rulesUsed());
            json.put("scenarios", scenarios);
            new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
                    .writeValue(dir.resolve("parity-report.json").toFile(), json);
            Files.writeString(dir.resolve("parity-report.md"), markdown(gate));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write report to " + dir, e);
        }
    }

    String markdown() {
        return markdown(Gate.PARITY);
    }

    String markdown(Gate gate) {
        StringBuilder md = new StringBuilder();
        md.append("# Parity report ").append(runId).append("\n\n");
        metadata.forEach((k, v) -> md.append("- ").append(k).append(": ").append(v).append('\n'));
        revisions.forEach((k, v) -> md.append("- revision ").append(k).append(": ").append(v).append('\n'));
        md.append("- scope: ").append(SCOPE)
                .append(" (HTTP status, bodies and listed headers; not compared: ").append(String.join(", ", NOT_COMPARED))
                .append(")\n");
        List<String> failures = gateFailures(gate);
        md.append("\nGate: ").append(outcome(gate))
                .append(" (every scenario must run and every difference must be an accepted intentional difference")
                .append(gate.cutover() ? "; --cutover: every rule used must be approved" : "").append(")\n\n");
        if (notRunnable() > 0) {
            md.append("Not runnable: ").append(notRunnable())
                    .append(". These numbers may not be used as a matrix parity label.\n\n");
        }
        int shown = 0;
        for (String reason : failures) {
            if (shown++ == 20) {
                md.append("- ... ").append(failures.size() - 20).append(" more\n");
                break;
            }
            md.append("- ").append(reason).append('\n');
        }
        if (!failures.isEmpty()) {
            md.append('\n');
        }

        md.append("## Summary\n\n| Context | Scenarios |");
        for (Verdict v : Verdict.values()) {
            md.append(' ').append(v).append(" |");
        }
        md.append("\n|---|---|");
        md.append("---|".repeat(Verdict.values().length)).append('\n');
        Map<String, Map<Verdict, Integer>> byContext = new TreeMap<>();
        for (ScenarioResult s : scenarios) {
            byContext.computeIfAbsent(s.context(), c -> new EnumMap<>(Verdict.class)).merge(s.verdict(), 1, Integer::sum);
        }
        byContext.forEach((ctx, counts) -> {
            md.append("| ").append(ctx).append(" | ").append(counts.values().stream().mapToInt(Integer::intValue).sum()).append(" |");
            for (Verdict v : Verdict.values()) {
                md.append(' ').append(counts.getOrDefault(v, 0)).append(" |");
            }
            md.append('\n');
        });

        md.append("\n## Accepted-difference rules used\n\n");
        List<RuleUse> used = rulesUsed();
        if (used.isEmpty()) {
            md.append("None.\n");
        } else {
            md.append("A cut-over run (--cutover) passes only when every rule here is approved.\n\n")
                    .append("| Rule | Approval | Owner | Decision | Scenarios |\n|---|---|---|---|---|\n");
            for (RuleUse use : used) {
                md.append("| ").append(use.id()).append(" | ").append(use.approval() == null ? "not in registry" : use.approval())
                        .append(" | ").append(text(use.owner())).append(" | ").append(text(use.decision())).append(" | ")
                        .append(String.join(", ", use.scenarios())).append(" |\n");
            }
        }

        section(md, "Regressions", "Differences no accepted rule covers; each one blocks cut-over.",
                s -> s.verdict() == Verdict.REGRESSION || s.verdict() == Verdict.ADDITIVE, false);
        section(md, "Errors and catalog mismatches", "A target was unreachable, or the monolith did not behave as the catalog says.",
                s -> s.verdict() == Verdict.ERROR || s.verdict() == Verdict.ORACLE_MISMATCH, false);
        section(md, "Intentional differences", "Accepted changes, by rule id (see intentional-differences.yaml).",
                s -> s.steps().stream().anyMatch(st -> st.differences().stream().anyMatch(c -> c.verdict() == Verdict.INTENTIONAL)),
                true);
        md.append("\n## Not runnable\n\n");
        scenarios.stream().filter(s -> s.verdict() == Verdict.NOT_RUNNABLE).forEach(s ->
                md.append("- ").append(s.scenarioId()).append(" (").append(s.context()).append(") ").append(s.title())
                        .append(": ").append(s.note()).append('\n'));
        md.append("\n## Matching\n\n");
        scenarios.stream().filter(s -> s.verdict() == Verdict.MATCH).forEach(s ->
                md.append("- ").append(s.scenarioId()).append(' ').append(s.title()).append('\n'));
        return md.toString();
    }

    private void section(StringBuilder md, String title, String blurb, Predicate<ScenarioResult> filter,
                         boolean intentionalOnly) {
        md.append("\n## ").append(title).append("\n\n").append(blurb).append("\n\n");
        boolean any = false;
        for (ScenarioResult s : scenarios) {
            if (!filter.test(s)) {
                continue;
            }
            any = true;
            md.append("### ").append(s.scenarioId()).append(" ").append(s.title())
                    .append(" (").append(s.context());
            if (s.alignmentRow() != null) {
                md.append(", row ").append(s.alignmentRow());
            }
            md.append(")\n\n");
            if (s.note() != null && !intentionalOnly) {
                md.append("Note: ").append(s.note()).append("\n\n");
            }
            md.append("| Step | Operation | Status M/S | Path | Kind | Monolith | Services | Rule |\n|---|---|---|---|---|---|---|---|\n");
            for (StepResult st : s.steps()) {
                for (Classified c : st.differences()) {
                    boolean intentional = c.verdict() == Verdict.INTENTIONAL;
                    if (intentional != intentionalOnly) {
                        continue;
                    }
                    md.append("| ").append(st.stepId()).append(" | ").append(st.operation()).append(" | ")
                            .append(st.monolithStatus()).append('/').append(st.serviceStatus()).append(" | `")
                            .append(c.difference().path()).append("` | ").append(c.difference().kind()).append(" | ")
                            .append(cell(c.difference().monolithValue())).append(" | ")
                            .append(cell(c.difference().serviceValue())).append(" | ")
                            .append(c.ruleId() == null ? "" : c.ruleId()).append(" |\n");
                }
            }
            md.append('\n');
        }
        if (!any) {
            md.append("None.\n");
        }
    }

    private static String text(String value) {
        return value == null ? "" : value.replace("|", "\\|").replace("\n", " ");
    }

    private static String cell(String value) {
        if (value == null) {
            return "";
        }
        String v = value.replace("|", "\\|").replace("\n", " ");
        return "`" + (v.length() > 80 ? v.substring(0, 80) + "..." : v) + "`";
    }
}
