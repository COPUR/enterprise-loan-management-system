package com.bank.parity.report;

import com.bank.parity.classify.Classified;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.run.Coverage;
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
     * What a run compared, computed from every executed scenario's {@link Coverage} (design section 4):
     * {@code response-only} when no scenario compared events or state, {@code full} when every row compared
     * both (or they did not apply), {@code mixed} otherwise. A cut-over run passes only when it is {@code full}.
     */
    public static final String SCOPE_RESPONSE_ONLY = "response-only";
    public static final String SCOPE_MIXED = "mixed";
    public static final String SCOPE_FULL = "full";
    private static final String FACET_EVENTS = "events";
    private static final String FACET_STATE = "state";
    private static final String MONOLITH_EMITS_NONE = "monolith emits none";
    /** The runner's reason for a write without a read-back, followed by the operations, comma-separated. */
    private static final String NO_READ_BACK = "no read-back for ";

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

    /** Scenarios that ran (NOT_RUNNABLE ones compared nothing, and fail every gate on their own). */
    private List<ScenarioResult> executed() {
        return scenarios.stream().filter(s -> s.verdict() != Verdict.NOT_RUNNABLE).toList();
    }

    private static String rowOf(ScenarioResult s) {
        return s.alignmentRow() != null ? s.alignmentRow() : s.scenarioId();
    }

    /** The scenarios of a row each name the operations they left unread; the row names each operation once. */
    private static List<String> foldReadBackReasons(List<String> reasons) {
        java.util.TreeSet<String> operations = new java.util.TreeSet<>();
        List<String> folded = new ArrayList<>();
        int at = -1;
        for (String reason : reasons) {
            if (reason.startsWith(NO_READ_BACK)) {
                operations.addAll(java.util.Arrays.asList(reason.substring(NO_READ_BACK.length()).split(",\\s*")));
                if (at < 0) {
                    at = folded.size();
                    folded.add(null);
                }
            } else {
                folded.add(reason);
            }
        }
        if (at >= 0) {
            folded.set(at, NO_READ_BACK + String.join(", ", operations));
        }
        return folded;
    }

    /**
     * Coverage per alignment row and facet ({@code events}, {@code state}): a row's facet is COMPARED only if
     * every executed scenario of the row compared it; any NOT_COMPARED wins (reasons joined); all NOT_APPLICABLE
     * stays NOT_APPLICABLE. Rows in alignment-row order.
     */
    public Map<String, Map<String, Coverage.Facet>> coverage() {
        Map<String, List<ScenarioResult>> byRow = new TreeMap<>();
        executed().forEach(s -> byRow.computeIfAbsent(rowOf(s), r -> new ArrayList<>()).add(s));
        Map<String, Map<String, Coverage.Facet>> out = new TreeMap<>();
        byRow.forEach((row, results) -> {
            Map<String, Coverage.Facet> facets = new LinkedHashMap<>();
            facets.put(FACET_EVENTS, merge(results.stream().map(s -> s.coverage().events()).toList()));
            facets.put(FACET_STATE, merge(results.stream().map(s -> s.coverage().state()).toList()));
            out.put(row, facets);
        });
        return out;
    }

    private static Coverage.Facet merge(List<Coverage.Facet> facets) {
        List<String> reasons = foldReadBackReasons(facets.stream().filter(f -> f.status() == Coverage.Status.NOT_COMPARED)
                .map(Coverage.Facet::reason).filter(java.util.Objects::nonNull).distinct().toList());
        if (!reasons.isEmpty()) {
            return Coverage.Facet.notCompared(String.join("; ", reasons));
        }
        List<String> bases = facets.stream().filter(Coverage.Facet::compared)
                .map(Coverage.Facet::basis).filter(java.util.Objects::nonNull).distinct().toList();
        if (facets.stream().anyMatch(Coverage.Facet::compared)) {
            // "monolith emits none" names a row where no scenario saw a basis; beside a real basis it says nothing
            List<String> named = bases.stream().filter(b -> !b.equals(MONOLITH_EMITS_NONE)).toList();
            // a basis another scenario qualified ("... (journal.post: services side only)") is said in the qualified form only
            List<String> qualified = named.stream()
                    .filter(b -> named.stream().noneMatch(o -> !o.equals(b) && o.startsWith(b + " ("))).toList();
            return Coverage.Facet.compared(String.join(", ", qualified.isEmpty() ? bases : qualified));
        }
        List<String> why = facets.stream().map(Coverage.Facet::reason).filter(java.util.Objects::nonNull).distinct().toList();
        return Coverage.Facet.notApplicable(String.join("; ", why));
    }

    public String scope() {
        Map<String, Map<String, Coverage.Facet>> coverage = coverage();
        if (coverage.isEmpty()) {
            return SCOPE_RESPONSE_ONLY;
        }
        boolean anyCompared = coverage.values().stream().flatMap(f -> f.values().stream()).anyMatch(Coverage.Facet::compared);
        boolean allCovered = coverage.values().stream().flatMap(f -> f.values().stream())
                .allMatch(f -> f.status() != Coverage.Status.NOT_COMPARED);
        return allCovered ? SCOPE_FULL : anyCompared ? SCOPE_MIXED : SCOPE_RESPONSE_ONLY;
    }

    /** One line per row and facet not compared ({@code LP-01 domain events: oracle recorder off}); empty only when nothing is missing. */
    public List<String> notCompared() {
        List<String> out = new ArrayList<>();
        coverage().forEach((row, facets) -> facets.forEach((name, facet) -> {
            if (facet.status() == Coverage.Status.NOT_COMPARED) {
                out.add(row + " " + facetName(name) + ": " + facet.reason());
            }
        }));
        return out;
    }

    private static String facetName(String facet) {
        return FACET_EVENTS.equals(facet) ? Coverage.EVENTS : Coverage.STATE;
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
            coverage().forEach((row, facets) -> facets.forEach((name, facet) -> {
                if (facet.status() == Coverage.Status.NOT_COMPARED) {
                    reasons.add(row + " not compared (--cutover): " + facetName(name) + " (" + facet.reason()
                            + "; ADR-029 section 2.3)");
                }
            }));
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

    /**
     * Whether this report may be cited as cut-over evidence (ADR-029 section 2.5): only a {@code --cutover} run that
     * PASSED and relied on approved rules only. Anything else says why, so a report-only run, or one that applied a
     * proposed or pending rule, is never mistaken for cut-over evidence.
     */
    public record Evidence(boolean cutoverEvidence, List<String> reasons) {
        public static final String REPORT_ONLY = "report-only run (--cutover off)";
        public static final String GATE_FAILED = "cut-over gate FAILED";
        public static final String UNAPPROVED_RULES = "unapproved rules applied: ";
        private static final String NOT_EVIDENCE = "not cut-over evidence";

        /** The first line of the markdown report, or empty for cut-over evidence. */
        public String banner(Gate gate) {
            if (cutoverEvidence) {
                return "";
            }
            return "> **" + (gate.cutover() ? "FAILED" : "REPORT-ONLY") + " \u2014 " + NOT_EVIDENCE + ".** "
                    + String.join("; ", reasons);
        }
    }

    public Evidence evidence(Gate gate) {
        List<String> reasons = new ArrayList<>();
        if (!gate.cutover()) {
            reasons.add(Evidence.REPORT_ONLY);
        } else if (outcome(gate) != Outcome.PASSED) {
            reasons.add(Evidence.GATE_FAILED);
        }
        List<String> unapproved = rulesUsed().stream().filter(use -> !"approved".equals(use.approval()))
                .map(use -> use.id() + " (" + (use.approval() == null ? "not in registry" : use.approval()) + ")").toList();
        if (!unapproved.isEmpty()) {
            reasons.add(Evidence.UNAPPROVED_RULES + String.join(", ", unapproved));
        }
        return new Evidence(reasons.isEmpty(), List.copyOf(reasons));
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
            json.put("scope", scope());
            json.put("coverage", coverage());
            json.put("notCompared", notCompared());
            json.put("revisions", revisions);
            json.put("passed", passed(gate));
            json.put("verdict", outcome(gate));
            json.put("notRunnable", notRunnable());
            json.put("mode", gate.mode());
            json.put("requireAll", !gate.allowNotRunnable());
            json.put("cutover", gate.cutover());
            json.put("gateFailures", gateFailures(gate));
            json.put("evidence", evidence(gate));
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
        // first line, before the title: nobody cites a report-only or failed run as cut-over evidence by its numbers
        String banner = evidence(gate).banner(gate);
        if (!banner.isEmpty()) {
            md.append(banner).append("\n\n");
        }
        md.append("# Parity report ").append(runId).append("\n\n");
        metadata.forEach((k, v) -> md.append("- ").append(k).append(": ").append(v).append('\n'));
        revisions.forEach((k, v) -> md.append("- revision ").append(k).append(": ").append(v).append('\n'));
        md.append("- scope: ").append(scope())
                .append(" (HTTP status, bodies and listed headers always; domain events and stored state per row, see Coverage)\n");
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

        md.append("\n## Coverage\n\nWhat each row compared beyond responses (ADR-029 section 2.3). A cut-over run fails on every "
                + "`not compared` cell.\n\n| Row | Domain events | Stored state |\n|---|---|---|\n");
        coverage().forEach((row, facets) -> md.append("| ").append(row).append(" | ")
                .append(text(facets.get(FACET_EVENTS).describe())).append(" | ")
                .append(text(facets.get(FACET_STATE).describe())).append(" |\n"));
        List<ScenarioResult> migrated = scenarios.stream().filter(s -> s.migrated() != null).toList();
        if (!migrated.isEmpty()) {
            md.append("\nMigrated reads (monolith side = legacy rows through the catalog projection, never monolith behaviour):\n\n")
                    .append("| Scenario | Snapshot | Sample | Currency |\n|---|---|---|---|\n");
            migrated.forEach(s -> md.append("| ").append(s.scenarioId()).append(" | ").append(text(s.migrated().snapshot().toString()))
                    .append(" | seed ").append(text(s.migrated().sample().seed())).append(", ").append(s.migrated().sample().selected().size())
                    .append(" of ").append(s.migrated().sample().total()).append(" | ").append(text(s.migrated().currency())).append(" |\n"));
        }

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
