package com.bank.parity.report;

import com.bank.parity.classify.Classified;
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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

/** Aggregated run outcome; writes parity-report.json (machine) and parity-report.md (people). */
public final class ParityReport {

    private final String runId;
    private final List<ScenarioResult> scenarios;
    private final Map<String, String> metadata;

    private ParityReport(String runId, List<ScenarioResult> scenarios, Map<String, String> metadata) {
        this.runId = runId;
        this.scenarios = List.copyOf(scenarios);
        this.metadata = new LinkedHashMap<>(metadata);
    }

    public static ParityReport of(List<ScenarioResult> scenarios, String runId) {
        return new ParityReport(runId, scenarios, Map.of());
    }

    public static ParityReport of(List<ScenarioResult> scenarios, String runId, Map<String, String> metadata) {
        return new ParityReport(runId, scenarios, metadata);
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
     * Gate: at least one scenario executed and none has an unaccepted difference; with requireAll, every
     * scenario must also have run.
     */
    public boolean passed(boolean requireAll) {
        return gateFailures(requireAll).isEmpty();
    }

    /** Why the gate fails, one line per reason; empty when it passes. */
    public List<String> gateFailures(boolean requireAll) {
        List<String> reasons = new ArrayList<>();
        if (scenarios.isEmpty()) {
            reasons.add("no scenarios were selected");
            return reasons;
        }
        if (scenarios.stream().allMatch(s -> s.verdict() == Verdict.NOT_RUNNABLE)) {
            reasons.add("no scenario executed: all " + scenarios.size() + " are NOT_RUNNABLE");
        }
        for (ScenarioResult s : scenarios) {
            if (s.verdict().failsGate()) {
                reasons.add(s.scenarioId() + " " + s.verdict());
            } else if (requireAll && s.verdict() == Verdict.NOT_RUNNABLE) {
                reasons.add(s.scenarioId() + " NOT_RUNNABLE (--require-all)");
            }
        }
        return reasons;
    }

    public void write(Path dir) {
        write(dir, false);
    }

    public void write(Path dir, boolean requireAll) {
        try {
            Files.createDirectories(dir);
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("runId", runId);
            json.put("metadata", metadata);
            json.put("passed", passed(requireAll));
            json.put("requireAll", requireAll);
            json.put("gateFailures", gateFailures(requireAll));
            json.put("totals", totals());
            json.put("scenarios", scenarios);
            new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
                    .writeValue(dir.resolve("parity-report.json").toFile(), json);
            Files.writeString(dir.resolve("parity-report.md"), markdown(requireAll));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write report to " + dir, e);
        }
    }

    String markdown() {
        return markdown(false);
    }

    String markdown(boolean requireAll) {
        StringBuilder md = new StringBuilder();
        md.append("# Parity report ").append(runId).append("\n\n");
        metadata.forEach((k, v) -> md.append("- ").append(k).append(": ").append(v).append('\n'));
        List<String> failures = gateFailures(requireAll);
        md.append("\nGate: ").append(failures.isEmpty() ? "PASSED" : "FAILED")
                .append(" (at least one scenario must run and every difference must be an accepted intentional difference")
                .append(requireAll ? "; every scenario must run" : "").append(")\n\n");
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

    private static String cell(String value) {
        if (value == null) {
            return "";
        }
        String v = value.replace("|", "\\|").replace("\n", " ");
        return "`" + (v.length() > 80 ? v.substring(0, 80) + "..." : v) + "`";
    }
}
