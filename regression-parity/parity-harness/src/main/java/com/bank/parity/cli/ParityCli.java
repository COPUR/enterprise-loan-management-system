package com.bank.parity.cli;

import com.bank.parity.auth.KeycloakTokenProvider;
import com.bank.parity.auth.LocalJwtIssuer;
import com.bank.parity.auth.TokenProvider;
import com.bank.parity.report.ParityReport;
import com.bank.parity.run.ParityRun;
import com.bank.parity.run.ScenarioResult;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.target.HttpTarget;

import java.io.PrintStream;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Entry point: exit 0 when the gate passes, 1 when it fails, 2 on bad usage. */
public final class ParityCli {

    private ParityCli() {
    }

    public static void main(String[] argv) {
        System.exit(run(argv, System.out));
    }

    static int run(String[] argv, PrintStream out) {
        ParityCliArgs args;
        try {
            args = ParityCliArgs.parse(argv);
        } catch (IllegalArgumentException e) {
            out.println(e.getMessage());
            return 2;
        }
        ParityRun.Catalog catalog = ParityRun.Catalog.load(args.catalog());
        List<Scenario> scenarios = ScenarioCatalog.load(args.catalog().resolve("scenarios"), args.context(), args.scenario());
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
                    Map.of("monolith", args.monolithUrl()), tokens);
            HttpTarget services = new HttpTarget("services", catalog.serviceRoutes(), args.serviceUrls(), tokens);
            List<ScenarioResult> results = new ParityRun(catalog, Map.of("currency", args.currency(), "runId", runId))
                    .run(scenarios, monolith, services, r -> out.println(r.verdict() + "  " + r.scenarioId() + "  " + r.title()));

            Map<String, String> meta = new LinkedHashMap<>();
            meta.put("monolith", args.monolithUrl());
            meta.put("services", args.serviceUrls().toString());
            meta.put("auth", args.localIssuer() ? "local issuer" : args.tokenEndpoint() != null ? args.tokenEndpoint() : "none");
            meta.put("currency", args.currency());
            meta.put("scenarios", String.valueOf(results.size()));
            ParityReport report = ParityReport.of(results, runId, meta);
            report.write(args.out());
            boolean passed = report.passed(args.requireAll());
            out.println("totals " + report.totals());
            out.println("report " + args.out().toAbsolutePath().resolve("parity-report.md"));
            out.println(passed ? "PARITY PASSED" : "PARITY FAILED");
            return passed ? 0 : 1;
        } finally {
            if (issuer != null) {
                issuer.close();
            }
        }
    }
}
