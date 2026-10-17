package com.bank.parity.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The gate around a run: filters that select nothing, token failures, runs where nothing executed. */
class ParityCliTest {

    private static final String CATALOG = "src/test/resources/cli-catalog";

    @TempDir
    Path out;

    private final ByteArrayOutputStream console = new ByteArrayOutputStream();

    private int run(String... extra) {
        List<String> argv = new ArrayList<>(List.of("--monolith-url", "http://127.0.0.1:1", "--service-url",
                "svc-demo=http://127.0.0.1:1", "--catalog", CATALOG, "--out", out.toString(), "--run-id", "t"));
        argv.addAll(List.of(extra));
        return ParityCli.run(argv.toArray(String[]::new), new PrintStream(console, true, StandardCharsets.UTF_8));
    }

    private String console() {
        return console.toString(StandardCharsets.UTF_8);
    }

    @Test
    void aTypoedContextIsAUsageErrorThatListsTheKnownContexts() {
        assertThat(run("--context", "dmeo")).isEqualTo(2);
        assertThat(console()).contains("dmeo").contains("known contexts").contains("demo").contains("bulk");
        assertThat(out.resolve("parity-report.json")).doesNotExist();
    }

    @Test
    void aContextWithoutScenariosIsAnError() {
        assertThat(run("--context", "bulk")).isEqualTo(2);
        assertThat(console()).contains("bulk").contains("no scenarios");
    }

    @Test
    void scenarioAndRowFiltersThatMatchNothingAreErrors() {
        assertThat(run("--scenario", "DEMO-99")).isEqualTo(2);
        assertThat(console()).contains("DEMO-99");
        assertThat(run("--row", "NOPE-1")).isEqualTo(2);
        assertThat(console()).contains("NOPE-1");
    }

    @Test
    void aRunWhereNothingExecutedFailsTheGate() throws Exception {
        assertThat(run("--scenario", "DEMO-02")).isEqualTo(1);
        assertThat(console()).contains("PARITY FAILED");
        JsonNode report = new ObjectMapper().readTree(Files.readString(out.resolve("parity-report.json")));
        assertThat(report.get("totals").get("NOT_RUNNABLE").asInt()).isEqualTo(1);
        assertThat(report.get("passed").asBoolean()).isFalse();
    }

    @Test
    void theWrittenVerdictIsTheOneTheCliExitsWithUnderRequireAll() throws Exception {
        HttpServer both = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        both.createContext("/things/T-1", ex -> {
            byte[] body = "{\"id\":\"T-1\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        both.start();
        String url = "http://127.0.0.1:" + both.getAddress().getPort();
        try {
            // DEMO-01 matches, DEMO-02 has no route: NOT_RUNNABLE fails the default gate; --allow-not-runnable
            // makes it INCOMPLETE (exit 0), never PASSED
            int strict = run("--monolith-url", url, "--service-url", "svc-demo=" + url, "--context", "demo");
            JsonNode strictReport = new ObjectMapper().readTree(Files.readString(out.resolve("parity-report.json")));
            int allow = run("--monolith-url", url, "--service-url", "svc-demo=" + url, "--context", "demo",
                    "--allow-not-runnable");
            JsonNode allowReport = new ObjectMapper().readTree(Files.readString(out.resolve("parity-report.json")));

            assertThat(strict).isEqualTo(1);
            assertThat(strictReport.get("passed").asBoolean()).isFalse();
            assertThat(strictReport.get("mode").asText()).isEqualTo("parity");
            assertThat(strictReport.get("verdict").asText()).isEqualTo("FAILED");
            assertThat(allow).isZero();
            assertThat(allowReport.get("passed").asBoolean()).isFalse();
            assertThat(allowReport.get("verdict").asText()).isEqualTo("INCOMPLETE");
            assertThat(console()).contains("PARITY FAILED").contains("gate mode: allow-not-runnable")
                    .contains("not runnable: 1 (not usable as a matrix parity label)").contains("PARITY INCOMPLETE")
                    .doesNotContain("PARITY PASSED");

            int recorded = run("--monolith-url", url, "--service-url", "svc-demo=" + url, "--scenario", "DEMO-01",
                    "--revision", "monolith=abc1234");
            JsonNode recordedReport = new ObjectMapper().readTree(Files.readString(out.resolve("parity-report.json")));
            assertThat(recorded).isZero();
            assertThat(recordedReport.get("revisions").get("monolith").asText()).isEqualTo("abc1234");
            assertThat(recordedReport.get("cutover").asBoolean()).isFalse();
        } finally {
            both.stop(0);
        }
    }

    @Test
    void aTokenEndpointThatRejectsTheClientMakesTheScenarioAnErrorAndStillWritesTheReport() throws Exception {
        HttpServer keycloak = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        keycloak.createContext("/token", ex -> {
            byte[] body = "{\"error\":\"unauthorized_client\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(401, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        keycloak.start();
        try {
            int exit = run("--row", "DEMO-01", "--scenario", "DEMO-01", "--token-endpoint",
                    "http://127.0.0.1:" + keycloak.getAddress().getPort() + "/token");

            assertThat(exit).isEqualTo(1);
            JsonNode report = new ObjectMapper().readTree(Files.readString(out.resolve("parity-report.json")));
            JsonNode scenario = report.get("scenarios").get(0);
            assertThat(scenario.get("verdict").asText()).isEqualTo("ERROR");
            assertThat(scenario.get("note").asText()).contains("401");
            assertThat(Files.readString(out.resolve("parity-report.md"))).contains("Gate: FAILED");
        } finally {
            keycloak.stop(0);
        }
    }

    @Test
    void anUnreachableTokenEndpointIsAnErrorNotACrash() throws Exception {
        assertThat(run("--scenario", "DEMO-01", "--token-endpoint", "http://127.0.0.1:1/token")).isEqualTo(1);
        JsonNode report = new ObjectMapper().readTree(Files.readString(out.resolve("parity-report.json")));
        assertThat(report.get("scenarios").get(0).get("verdict").asText()).isEqualTo("ERROR");
    }

    private static HttpServer serve(String body) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/things/T-1", ex -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        return server;
    }

    @Test
    void cutoverFailsOnAProposedRuleThatTheOrdinaryGateAccepts() throws Exception {
        HttpServer monolith = serve("{\"id\":\"T-1\"}");
        HttpServer service = serve("{\"id\":\"T-1\",\"extra\":1}");
        String m = "http://127.0.0.1:" + monolith.getAddress().getPort();
        String sv = "svc-demo=http://127.0.0.1:" + service.getAddress().getPort();
        try {
            int ordinary = run("--monolith-url", m, "--service-url", sv, "--catalog", "src/test/resources/cli-catalog-cutover",
                    "--context", "probe", "--require-all");
            assertThat(ordinary).isZero();
            assertThat(console()).contains("gate mode: parity");

            int cutover = run("--monolith-url", m, "--service-url", sv, "--catalog", "src/test/resources/cli-catalog-cutover",
                    "--context", "probe", "--cutover", "--revision", "monolith=abc1234", "--revision", "demo=def5678");
            JsonNode report = new ObjectMapper().readTree(Files.readString(out.resolve("parity-report.json")));

            assertThat(cutover).isEqualTo(1);
            assertThat(console()).contains("gate mode: cutover")
                    .contains("gate: INT-PROBE-EXTRA is proposed, not approved (--cutover): used by PROBE-01");
            assertThat(report.get("cutover").asBoolean()).isTrue();
            assertThat(report.get("passed").asBoolean()).isFalse();
            assertThat(report.get("scope").asText()).isEqualTo("response-only");
            assertThat(report.get("revisions").get("monolith").asText()).isEqualTo("abc1234");
            assertThat(report.get("revisions").get("demo").asText()).isEqualTo("def5678");
        } finally {
            monolith.stop(0);
            service.stop(0);
        }
    }

    @Test
    void cutoverRunsWholeContextsOnly() {
        assertThat(run("--scenario", "DEMO-01", "--cutover", "--revision", "monolith=a", "--revision", "demo=b"))
                .isEqualTo(2);
        assertThat(console()).contains("--cutover").contains("--scenario");
        assertThat(run("--row", "DEMO-01", "--cutover", "--revision", "monolith=a", "--revision", "demo=b"))
                .isEqualTo(2);
    }

    @Test
    void cutoverNeedsTheRevisionOfTheMonolithAndOfEveryService() {
        assertThat(run("--context", "demo", "--cutover", "--revision", "monolith=a")).isEqualTo(2);
        assertThat(console()).contains("--revision").contains("svc-demo");
        assertThat(out.resolve("parity-report.json")).doesNotExist();
    }

    @Test
    void cutoverRevisionsMustBeCommitShas() {
        assertThat(run("--context", "demo", "--cutover", "--revision", "monolith=a", "--revision", "demo=b")).isEqualTo(2);
        assertThat(console()).contains("commit SHAs").contains("monolith=a").contains("demo=b");
        assertThat(out.resolve("parity-report.json")).doesNotExist();
    }

    /** Section 1.5: migrated scenarios read legacy rows, so a run without --monolith-db cannot play them. */
    @Test
    void aMigratedScenarioWithoutMonolithDbIsNotRunnableAndNamesTheFlag() throws Exception {
        int strict = run("--catalog", "src/test/resources/cli-catalog-migrated", "--service-url", "svc-loan=http://127.0.0.1:1");
        JsonNode report = new ObjectMapper().readTree(Files.readString(out.resolve("parity-report.json")));

        assertThat(strict).isEqualTo(1);
        assertThat(console()).contains("NOT_RUNNABLE  LN-M01").contains("--monolith-db");
        assertThat(report.get("totals").get("NOT_RUNNABLE").asInt()).isEqualTo(1);
        assertThat(report.get("scenarios").get(0).get("note").asText()).contains("--monolith-db");
    }

    /** A monolith database the run cannot open is a setup error, never a parity verdict. */
    @Test
    void anUnreachableMonolithDbIsASetupError() {
        assertThat(run("--catalog", "src/test/resources/cli-catalog-migrated", "--service-url", "svc-loan=http://127.0.0.1:1",
                "--monolith-db", "jdbc:postgresql://127.0.0.1:1/legacy?user=parity_ro")).isEqualTo(2);
        assertThat(console()).contains("--monolith-db").doesNotContain("PARITY ");
    }

    /**
     * Sections 2 and 3: events.yaml, stores.yaml and state.yaml in the catalog wire the event sources and the
     * read-back; what a run could not compare is per row in the report, never silently response-only.
     */
    @Test
    void eventsAndStateFromTheCatalogAreWiredAndWhatWasNotComparedIsPerRow() throws Exception {
        HttpServer both = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> oracleAuth = new ArrayList<>();
        both.createContext("/things", ex -> {
            byte[] body = "{\"id\":\"T-1\",\"name\":\"x\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        both.createContext("/__oracle/events", ex -> {
            oracleAuth.add(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
            ex.sendResponseHeaders(404, -1);
            ex.close();
        });
        both.start();
        String url = "http://127.0.0.1:" + both.getAddress().getPort();
        try {
            int exit = run("--catalog", "src/test/resources/cli-catalog-events", "--monolith-url", url, "--service-url",
                    "svc-demo=" + url, "--local-issuer");
            JsonNode report = new ObjectMapper().readTree(Files.readString(out.resolve("parity-report.json")));

            assertThat(exit).isZero();
            JsonNode row = report.get("coverage").get("DEMO-01");
            assertThat(row.get("events").get("status").asText()).isEqualTo("NOT_COMPARED");
            assertThat(row.get("events").get("reason").asText()).contains("oracle recorder off").contains("no --service-db for svc-demo")
                    // review M2: the outbox svc-demo fans out to must be read as well, with or without its own --service-url
                    .contains("no --service-db for svc-other (svc-demo fans out to it)");
            assertThat(row.get("state").get("status").asText()).isEqualTo("COMPARED");
            assertThat(report.get("scope").asText()).isEqualTo("mixed");
            assertThat(console()).contains("not compared: DEMO-01 domain events");
            // the recorder probe carried the run's monolith token: 404 means off, not unauthenticated
            assertThat(oracleAuth).isNotEmpty().allMatch(a -> a.startsWith("Bearer "));
            assertThat(report.get("scenarios").get(0).get("steps")).extracting(n -> n.get("stepId").asText())
                    .containsExactly("create", "create~state", "get");
        } finally {
            both.stop(0);
        }
    }

    /**
     * A called service that stores.yaml declares {@code none} (no outbox at all) makes the services side an empty
     * but available window; one the file does not mention (neither an outbox nor {@code none}) makes the facet
     * not compared with that reason (review round 12, m2): nothing is read silently.
     */
    @Test
    void aCalledServiceDeclaredWithoutAnOutboxIsSilentAndAnUndeclaredOneIsNotCompared() {
        com.bank.parity.events.OutboxStores stores = com.bank.parity.events.OutboxStores.load(
                Path.of("src/test/resources/stores-fixture/none.yaml"));

        try (com.bank.parity.events.CompositeEventSource quiet = ParityCli.serviceEvents(ParityCliArgs.parse(new String[] {
                "--monolith-url", "http://m", "--service-url", "svc-quiet=http://q"}), stores, k -> null)) {
            assertThat(quiet.unavailable()).isEmpty();
            assertThat(quiet.silentByDeclaration()).hasValue("no outbox declared for svc-quiet");
        }
        try (com.bank.parity.events.CompositeEventSource unknown = ParityCli.serviceEvents(ParityCliArgs.parse(new String[] {
                "--monolith-url", "http://m", "--service-url", "svc-quiet=http://q", "--service-url", "svc-mystery=http://x"}), stores, k -> null)) {
            assertThat(unknown.unavailable()).hasValueSatisfying(reason ->
                    assertThat(reason).contains("svc-mystery").contains("stores.yaml"));
            assertThat(unknown.describe()).contains("svc-quiet");
        }
    }

    @Test
    void aServiceDbNeedsAnOutboxInStoresYamlForAServiceTheRunCalls() {
        assertThat(run("--service-db", "svc-demo=jdbc:postgresql://127.0.0.1:1/demo?user=parity_ro")).isEqualTo(2);
        assertThat(console()).contains("svc-demo").contains("stores.yaml");
        assertThat(run("--catalog", "src/test/resources/cli-catalog-events", "--service-db",
                "svc-lonely=jdbc:postgresql://127.0.0.1:1/demo?user=parity_ro")).isEqualTo(2);
        assertThat(console()).contains("svc-lonely").contains("--service-url");
        // review M2: an outbox a called service fans out to is read without a --service-url of its own
        assertThat(run("--catalog", "src/test/resources/cli-catalog-events", "--service-db",
                "svc-other=jdbc:postgresql://127.0.0.1:1/demo?user=parity_ro")).isEqualTo(2);
        assertThat(console()).contains("--service-db svc-other:").doesNotContain("svc-other needs --service-url");
    }

    @Test
    void anUnreachableServiceDbIsASetupError() {
        assertThat(run("--catalog", "src/test/resources/cli-catalog-events", "--service-db",
                "svc-demo=jdbc:postgresql://127.0.0.1:1/demo?user=parity_ro")).isEqualTo(2);
        assertThat(console()).contains("--service-db svc-demo").doesNotContain("PARITY ");
    }

    @Test
    void aReadBackTableNamingAnUnroutedReadIsASetupError() {
        assertThat(run("--catalog", "src/test/resources/cli-catalog-state-invalid")).isEqualTo(2);
        assertThat(console()).contains("invalid catalog").contains("demo.fetch");
    }

    @Test
    void anInvalidRegistryIsASetupErrorNotAParityFailure(@TempDir Path catalog) throws Exception {
        Path source = Path.of("src/test/resources/cli-catalog-cutover");
        try (var files = Files.walk(source)) {
            for (Path f : files.toList()) {
                Path target = catalog.resolve(source.relativize(f).toString());
                if (Files.isDirectory(f)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(f, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        Files.writeString(catalog.resolve("intentional-differences.yaml"),
                Files.readString(catalog.resolve("intentional-differences.yaml")).replace("    owner: probe squad\n", ""));

        int exit = run("--catalog", catalog.toString(), "--context", "probe");

        assertThat(exit).isEqualTo(2);
        assertThat(console()).contains("invalid catalog").contains("INT-PROBE-EXTRA: owner is required");
    }
}
