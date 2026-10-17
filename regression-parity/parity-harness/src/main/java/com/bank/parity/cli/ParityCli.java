package com.bank.parity.cli;

import com.bank.parity.auth.KeycloakTokenProvider;
import com.bank.parity.auth.LocalJwtIssuer;
import com.bank.parity.auth.TokenProvider;
import com.bank.parity.auth.ActorRegistry;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.events.CompositeEventSource;
import com.bank.parity.events.EventSource;
import com.bank.parity.events.OracleEventSource;
import com.bank.parity.events.OutboxEventSource;
import com.bank.parity.events.OutboxStores;
import com.bank.parity.migrated.JdbcProjectionSource;
import com.bank.parity.migrated.MigratedScenarioExpander;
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
        String serviceDbError = serviceDbError(args, catalog.stores());
        if (serviceDbError != null) {
            out.println(serviceDbError);
            return 2;
        }

        // databases first: a wrong URL or a writable role is a setup error found before anything runs
        CompositeEventSource serviceEvents = null;
        MigratedScenarioExpander expander = null;
        try {
            if (catalog.events() != null) {
                serviceEvents = serviceEvents(args, catalog.stores(), System::getenv);
            }
            if (args.monolithDb() != null) {
                JdbcProjectionSource legacyRows = new JdbcProjectionSource(args.monolithDb(),
                        ParityCliArgs.password("monolith", System::getenv),
                        catalog.stores() == null ? List.of() : catalog.stores().monolithReadTables());
                try {
                    legacyRows.check();
                } catch (RuntimeException e) {
                    throw new IllegalStateException("--monolith-db " + e.getMessage(), e);
                }
                expander = new MigratedScenarioExpander(legacyRows, args.catalog(), args.currency(), runId);
            }
        } catch (RuntimeException e) {
            if (serviceEvents != null) {
                serviceEvents.close();
            }
            out.println(e.getMessage());
            return 2;
        }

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
            ParityRun run = new ParityRun(catalog, Map.of("currency", args.currency(), "runId", runId));
            EventSource monolithEvents = null;
            if (serviceEvents != null) {
                // the oracle recorder answers 404 (off) only to an authenticated caller: always send the run's token
                String actor = oracleActor(catalog.actors());
                TokenProvider provider = tokens;
                monolithEvents = new OracleEventSource(args.monolithUrl(), () -> provider.tokenFor(actor, Map.of(), "monolith"));
                run = run.withEvents(catalog.events(), monolithEvents, serviceEvents, args.eventSettleMs());
            }
            if (expander != null) {
                run = run.withMigrated(expander);
            }
            List<ScenarioResult> results = run.run(scenarios, monolith, services, r -> out.println(r.verdict() + "  "
                    + r.scenarioId() + "  " + r.title() + (r.verdict().failsGate() || r.verdict() == Verdict.NOT_RUNNABLE
                    ? (r.note() == null ? "" : "  (" + r.note() + ")") : "")));

            Map<String, String> meta = new LinkedHashMap<>();
            meta.put("monolith", args.monolithUrls().toString());
            meta.put("services", args.serviceUrls().toString());
            meta.put("monolithDb", args.monolithDb() == null ? "none" : ParityCliArgs.withoutCredentials(args.monolithDb()));
            meta.put("serviceDbs", args.serviceDbs().isEmpty() ? "none" : args.serviceDbs().entrySet().stream()
                    .map(e -> e.getKey() + "=" + ParityCliArgs.withoutCredentials(e.getValue())).collect(Collectors.joining(", ")));
            meta.put("events", monolithEvents == null ? "not configured (no events.yaml)"
                    : monolithEvents.describe() + " vs " + serviceEvents.describe() + "; settle " + args.eventSettleMs() + " ms");
            meta.put("readBack", catalog.readBack() == null ? "none (no state.yaml)" : catalog.readBack().all().size() + " operations");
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
            out.println("gate mode: " + gate.mode() + "; scope: " + report.scope());
            report.notCompared().forEach(line -> out.println("not compared: " + line));
            out.println("totals " + report.totals() + "; not runnable: " + report.notRunnable()
                    + (report.notRunnable() > 0 ? " (not usable as a matrix parity label)" : ""));
            report.gateFailures(gate).stream().limit(20).forEach(r -> out.println("gate: " + r));
            ParityReport.Evidence evidence = report.evidence(gate);
            out.println("cut-over evidence: " + (evidence.cutoverEvidence() ? "yes" : "no (" + String.join("; ", evidence.reasons()) + ")"));
            out.println("report " + args.out().toAbsolutePath().resolve("parity-report.md"));
            // INCOMPLETE exits 0 (governance ruling 2026-10-08, local debugging only): CI reads the verdict
            ParityReport.Outcome outcome = report.outcome(gate);
            out.println("PARITY " + outcome);
            return outcome == ParityReport.Outcome.FAILED ? 1 : 0;
        } finally {
            if (issuer != null) {
                issuer.close();
            }
            if (serviceEvents != null) {
                serviceEvents.close();
            }
        }
    }

    /**
     * A {@code --service-db} is for an outbox the run can reach: a called service's own, or one a called service fans
     * out to (stores.yaml, review M2); anything else is a typo.
     */
    static String serviceDbError(ParityCliArgs args, OutboxStores stores) {
        List<String> reachable = stores == null ? List.of() : stores.reachableFrom(args.serviceUrls().keySet());
        for (String id : args.serviceDbs().keySet()) {
            if (stores == null || stores.outbox(id).isEmpty()) {
                return "--service-db " + id + ": no outbox for " + id + " in the catalog's stores.yaml";
            }
            if (!reachable.contains(id)) {
                return "--service-db " + id + " needs --service-url " + id + "=URL";
            }
        }
        return null;
    }

    /**
     * The services side of the event comparison: every outbox a step of this run can reach (each called service's
     * own and, transitively, the ones it fans out to), read through its {@code --service-db}; one without is listed
     * as missing, which makes the facet not compared for the whole run. A called service declared {@code none} in
     * stores.yaml contributes an empty window by declaration; one stores.yaml does not mention at all is listed as
     * missing too (review round 12, m2): the facet says so instead of reading nothing silently.
     */
    static CompositeEventSource serviceEvents(ParityCliArgs args, OutboxStores stores,
                                              java.util.function.Function<String, String> env) {
        Map<String, EventSource> parts = new LinkedHashMap<>();
        List<String> missing = new java.util.ArrayList<>();
        List<String> withoutOutbox = new java.util.ArrayList<>();
        List<String> required = stores == null ? List.of() : stores.reachableFrom(args.serviceUrls().keySet());
        if (stores != null) {
            // a called service stores.yaml declares none for records nothing by design; one it neither declares none
            // nor gives an outbox has an unknown recording, so the facet is not compared until the file says
            for (String id : args.serviceUrls().keySet().stream().sorted().toList()) {
                if (stores.declaresNone(id)) {
                    withoutOutbox.add(id);
                } else if (stores.outbox(id).isEmpty()) {
                    missing.add(id + " is not in stores.yaml (no outbox, not declared none)");
                }
            }
        }
        for (String id : required) {
            OutboxStores.Outbox outbox = stores.outbox(id).orElseThrow();
            String url = args.serviceDbs().get(id);
            if (url == null) {
                List<String> via = stores.fannedOutBy(id, args.serviceUrls().keySet());
                missing.add("no --service-db for " + id
                        + (args.serviceUrls().containsKey(id) || via.isEmpty() ? "" : " (" + String.join(", ", via) + " fans out to it)"));
                continue;
            }
            OutboxEventSource source = new OutboxEventSource(id, url, ParityCliArgs.password(id, env),
                    outbox.table(), outbox.seq());
            try {
                source.check();
            } catch (RuntimeException e) {
                source.close();
                parts.values().forEach(p -> ((OutboxEventSource) p).close());
                throw new IllegalStateException("--service-db " + id + ": " + e.getMessage(), e);
            }
            parts.put(id, source);
        }
        return new CompositeEventSource(parts, missing, withoutOutbox);
    }

    /** The actor whose token the oracle recorder probe carries: the banker, or else the first fixed-subject actor. */
    static String oracleActor(ActorRegistry actors) {
        if (actors.all().containsKey("banker")) {
            return "banker";
        }
        return actors.all().values().stream().filter(a -> a.subjectVariable() == null).map(a -> a.name()).findFirst()
                .orElseThrow(() -> new IllegalStateException("no actor without a subject variable to call the oracle recorder"));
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
