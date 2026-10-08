package com.bank.parity.cli;

import com.bank.parity.auth.KeycloakTokenProvider;
import com.bank.parity.auth.LocalJwtIssuer;
import com.bank.parity.auth.TokenProvider;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.report.ParityReport;
import com.bank.parity.run.ParityRun;
import com.bank.parity.run.ScenarioResult;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.target.HttpTarget;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.stream.Collectors;

/**
 * Entry point: exit 0 when the gate passes (or is INCOMPLETE under --allow-not-runnable), 1 when it fails, 2 on bad
 * usage or an invalid catalog.
 */
public final class ParityCli {

    private ParityCli() {
    }

    public static void main(String[] argv) {
        System.exit(run(argv, System.out));
    }

    /** A filter that selects nothing is a mistake (typo, or a context whose scenarios do not exist yet). */
    static String filterError(ParityCliArgs args, Path scenarioDir, List<Scenario> selected) {
        if (!selected.isEmpty()) {
            return null;
        }
        SortedMap<String, Integer> contexts = ScenarioCatalog.contexts(scenarioDir);
        String known = "known contexts: " + contexts.entrySet().stream()
                .map(e -> e.getKey() + " (" + e.getValue() + ")").collect(Collectors.joining(", "));
        if (args.context() != null && !contexts.containsKey(args.context())) {
            return "unknown --context '" + args.context() + "'; " + known;
        }
        if (args.context() != null && contexts.get(args.context()) == 0) {
            return "--context '" + args.context() + "' has no scenarios yet; " + known;
        }
        StringBuilder filters = new StringBuilder();
        if (args.context() != null) {
            filters.append(" --context ").append(args.context());
        }
        if (args.scenario() != null) {
            filters.append(" --scenario ").append(args.scenario());
        }
        if (args.row() != null) {
            filters.append(" --row ").append(args.row());
        }
        return filters.isEmpty()
                ? "the catalog " + scenarioDir + " has no scenarios; " + known
                : "no scenario matches" + filters + "; " + known;
    }

    static int run(String[] argv, PrintStream out) {
        ParityCliArgs args;
        try {
            args = ParityCliArgs.parse(argv);
        } catch (IllegalArgumentException e) {
            out.println(e.getMessage());
            return 2;
        }
        ParityRun.Catalog catalog;
        Path scenarioDir = args.catalog().resolve("scenarios");
        List<Scenario> scenarios;
        try {
            catalog = ParityRun.Catalog.load(args.catalog());
            scenarios = ScenarioCatalog.load(scenarioDir, args.context(), args.scenario(), args.row());
        } catch (RuntimeException e) {
            // an unusable catalog is a setup error (2), never confused with a parity failure (1)
            out.println("invalid catalog " + args.catalog() + ": " + e.getMessage());
            return 2;
        }
        String filterError = filterError(args, scenarioDir, scenarios);
        if (filterError != null) {
            out.println(filterError);
            return 2;
        }
        String cutoverError = cutoverError(args);
        if (cutoverError != null) {
            out.println(cutoverError);
            return 2;
        }
        String runId = args.runId() != null ? args.runId() : "parity-" + Instant.now().toString().replace(':', '-');

        LocalJwtIssuer issuer = null;
        TokenProvider tokens;
        if (args.localIssuer()) {
            issuer = LocalJwtIssuer.start(catalog.actors(), args.issuerPort(), args.issuerKeyFile(),
                    List.copyOf(args.serviceUrls().keySet()));
            out.println("local issuer " + issuer.issuerUri());
            tokens = issuer;
        } else if (args.tokenEndpoint() != null) {
            tokens = new KeycloakTokenProvider(args.tokenEndpoint(), catalog.actors(), System::getenv);
        } else {
            tokens = (actor, vars, audience) -> Optional.empty();
        }
        try {
            HttpTarget monolith = new HttpTarget("monolith", catalog.monolithRoutes(),
                    args.monolithUrls(), tokens);
            HttpTarget services = new HttpTarget("services", catalog.serviceRoutes(), args.serviceUrls(), tokens);
            List<ScenarioResult> results = new ParityRun(catalog, Map.of("currency", args.currency(), "runId", runId))
                    .run(scenarios, monolith, services, r -> out.println(r.verdict() + "  " + r.scenarioId() + "  " + r.title()));

            Map<String, String> meta = new LinkedHashMap<>();
            meta.put("monolith", args.monolithUrls().toString());
            meta.put("services", args.serviceUrls().toString());
            meta.put("auth", args.localIssuer() ? "local issuer" : args.tokenEndpoint() != null ? args.tokenEndpoint() : "none");
            meta.put("currency", args.currency());
            meta.put("filters", "context=" + args.context() + " scenario=" + args.scenario() + " row=" + args.row());
            meta.put("scenarios", String.valueOf(results.size()));
            meta.put("cutover", String.valueOf(args.cutover()));
            Map<String, IntentionalDifference> registry = new LinkedHashMap<>();
            catalog.classifier().rules().forEach(r -> registry.put(r.id(), r));
            ParityReport report = ParityReport.of(results, runId, meta, registry).withRevisions(args.revisions());
            ParityReport.Gate gate = new ParityReport.Gate(args.allowNotRunnable(), args.cutover());
            report.write(args.out(), gate);
            out.println("gate mode: " + gate.mode()
                    + "; scope: " + ParityReport.SCOPE);
            out.println("totals " + report.totals() + "; not runnable: " + report.notRunnable()
                    + (report.notRunnable() > 0 ? " (not usable as a matrix parity label)" : ""));
            report.gateFailures(gate).stream().limit(20).forEach(r -> out.println("gate: " + r));
            out.println("report " + args.out().toAbsolutePath().resolve("parity-report.md"));
            // INCOMPLETE exits 0 (governance ruling 2026-10-08, local debugging only): CI reads the verdict
            ParityReport.Outcome outcome = report.outcome(gate);
            out.println("PARITY " + outcome);
            return outcome == ParityReport.Outcome.FAILED ? 1 : 0;
        } finally {
            if (issuer != null) {
                issuer.close();
            }
        }
    }

    /**
     * A cut-over run is evidence for whole services: it refuses scenario and row filters, and needs the commit of
     * the monolith and of every service it calls ({@code --revision ID=SHA}, ID with or without the svc- prefix), each
     * a commit SHA of 7 to 40 hex digits.
     */
    static String cutoverError(ParityCliArgs args) {
        if (!args.cutover()) {
            return null;
        }
        if (args.scenario() != null || args.row() != null) {
            return "--cutover runs whole contexts: drop --scenario and --row";
        }
        List<String> missing = new java.util.ArrayList<>();
        args.monolithUrls().keySet().forEach(id -> {
            if (!args.revisions().containsKey(id)) {
                missing.add(id);
            }
        });
        args.serviceUrls().keySet().forEach(id -> {
            String bare = id.startsWith("svc-") ? id.substring(4) : id;
            if (!args.revisions().containsKey(id) && !args.revisions().containsKey(bare)) {
                missing.add(id);
            }
        });
        if (!missing.isEmpty()) {
            return "--cutover needs --revision NAME=SHA for " + String.join(", ", missing);
        }
        // cut-over evidence names exact commits: 7 to 40 hex digits, no suffix such as a local "+wip"
        List<String> notCommits = args.revisions().entrySet().stream()
                .filter(e -> !e.getValue().matches("[0-9a-f]{7,40}"))
                .map(e -> e.getKey() + "=" + e.getValue()).toList();
        return notCommits.isEmpty() ? null
                : "--cutover needs commit SHAs (7 to 40 hex digits) in --revision: " + String.join(", ", notCommits);
    }
}
