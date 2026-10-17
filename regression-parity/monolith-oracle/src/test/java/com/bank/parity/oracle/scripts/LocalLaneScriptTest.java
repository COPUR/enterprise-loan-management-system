package com.bank.parity.oracle.scripts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The commands regression-parity/scripts/local-lane.sh and scripts/migrated/step-3a.sh would run, under
 * PARITY_DRY_RUN=true (printed one per line, exit 3, nothing touched), like CompareMonolithScriptTest. The
 * scripts live beside the harness but their test sits here because the harness module is owned by another
 * change in flight.
 */
class LocalLaneScriptTest {

    private static final Path LANE = Path.of("../scripts/local-lane.sh");
    private static final Path STEP_3A = Path.of("../scripts/migrated/step-3a.sh");
    /** A dry run prints the commands and exits 3, so it can never pass as a real lane. */
    private static final int DRY_RUN_EXIT = 3;
    // obviously fake values, built from parts so no scanner reads them as credentials
    private static final String PG_SECRET = String.join("-", "fake", "pg", "value");
    private static final String RO_SECRET = String.join("-", "fake", "ro", "value");

    private record Result(int exit, List<String> lines, String stdout, String stderr) {
        String all() {
            return stdout + "\n" + stderr;
        }
    }

    private static Result run(Path script, Map<String, String> env, String... args) throws IOException, InterruptedException {
        List<String> cmd = new java.util.ArrayList<>(List.of("bash", script.toString()));
        cmd.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().keySet().removeIf(k -> k.startsWith("PARITY_") || k.startsWith("PG"));
        pb.environment().put("PARITY_DRY_RUN", "true");
        pb.environment().put("PGPASSWORD", PG_SECRET);
        pb.environment().put("PARITY_RO_PASSWORD", RO_SECRET);
        pb.environment().putAll(env);
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Result(p.waitFor(), out.lines().toList(), out, err);
    }

    /** The value printed on the line after each {@code flag} (the dry run prints one argument per line). */
    private static List<String> valuesOf(List<String> lines, String flag) {
        List<String> values = new java.util.ArrayList<>();
        for (int i = 0; i + 1 < lines.size(); i++) {
            if (lines.get(i).equals(flag)) {
                values.add(lines.get(i + 1));
            }
        }
        return values;
    }

    private static Map<String, String> withCurrency(Map<String, String> more) {
        Map<String, String> env = new HashMap<>(Map.of("PARITY_CURRENCY", "USD"));
        env.putAll(more);
        return env;
    }

    /** Fake service checkouts holding only db/backfill/run-backfill.sh, which the backfill phase requires. */
    private static Map<String, String> serviceDirs(Path dir) throws IOException {
        Map<String, String> env = new HashMap<>();
        for (String svc : List.of("loan", "customer")) {
            Path backfill = dir.resolve(svc).resolve("db/backfill");
            Files.createDirectories(backfill);
            Path script = backfill.resolve("run-backfill.sh");
            Files.writeString(script, "#!/usr/bin/env bash\nexit 0\n");
            Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
            env.put("PARITY_SVC_" + svc.toUpperCase() + "_DIR", dir.resolve(svc).toString());
        }
        Path fixtures = dir.resolve("customer/db/fixtures");
        Files.createDirectories(fixtures);
        Files.writeString(fixtures.resolve("parity_seed_customers.sql"), "-- the CUST-* customers of the behaviour scenarios\n");
        return env;
    }

    @Test
    void prepareCreatesTheSixDatabasesTheReadOnlyRoleAndLoadsTheMonolithDdlByName() throws Exception {
        Result r = run(LANE, Map.of(), "prepare");

        assertThat(r.exit()).as(r.stderr()).isEqualTo(DRY_RUN_EXIT);
        for (String db : List.of("parity_monolith", "parity_ln", "parity_cus", "parity_pay", "parity_rsk", "parity_cmp")) {
            assertThat(r.stdout()).contains("DROP DATABASE IF EXISTS " + db).contains("CREATE DATABASE " + db);
        }
        assertThat(r.stdout()).contains("parity_ro").contains("default_transaction_read_only = on");
        int v1 = r.stdout().indexOf("V1__Create_customers_table.sql");
        int v2 = r.stdout().indexOf("V2__Create_loans_table.sql");
        int v3 = r.stdout().indexOf("V3__Create_loan_installments_table.sql");
        int v4 = r.stdout().indexOf("V4__Create_payments_table.sql");
        int seed = r.stdout().indexOf("catalog/migrated/seed/monolith-data.sql");
        assertThat(List.of(v1, v2, v3, v4, seed)).as("DDL V1-V4 then the seed, in order").isSorted().allMatch(i -> i >= 0);
        assertThat(r.stdout()).doesNotContain("V1__Create_customer_management_schema.sql");
        assertThat(r.stdout()).contains("-p 5433").contains("-h 127.0.0.1");
    }

    @Test
    void portsDatabaseNamesAndTheReadOnlyRoleAreConfigurableForARound10Lane() throws Exception {
        Map<String, String> env = withCurrency(Map.of("PGPORT", "5434", "PARITY_DB_PREFIX", "r10", "PARITY_RO_ROLE", "r10_ro",
                "PARITY_ORACLE_PORT", "18080", "PARITY_PORT_LN", "18101", "PARITY_PORT_CUS", "18102",
                "PARITY_PORT_PAY", "18103", "PARITY_PORT_RSK", "18104", "PARITY_PORT_CMP", "18105"));

        Result prepare = run(LANE, env, "prepare");
        Result run = run(LANE, env, "run");

        assertThat(prepare.stdout()).contains("CREATE DATABASE r10_monolith").contains("CREATE DATABASE r10_cmp").contains("-p 5434")
                .doesNotContain("parity_monolith").doesNotContain("parity_ro");
        assertThat(prepare.stdout()).as("the role the lane creates and grants").contains("rolname = 'r10_ro'").contains("TO r10_ro");
        assertThat(run.lines()).contains("--monolith-url", "http://127.0.0.1:18080",
                "svc-ln-loan-lifecycle=http://127.0.0.1:18101", "svc-cus-profile-kyc=http://127.0.0.1:18102",
                "svc-pay-initiation-settlement=http://127.0.0.1:18103", "svc-rsk-decisioning=http://127.0.0.1:18104",
                "svc-cmp-evidence=http://127.0.0.1:18105");
        assertThat(run.stdout()).contains("jdbc:postgresql://127.0.0.1:5434/r10_ln?user=r10_ro");
    }

    @Test
    void aRoleNameThatIsNotAPlainIdentifierIsRefused() throws Exception {
        Result r = run(LANE, Map.of("PARITY_RO_ROLE", "ro; DROP ROLE postgres"), "prepare");

        assertThat(r.exit()).isEqualTo(2);
        assertThat(r.stderr()).contains("PARITY_RO_ROLE");
        assertThat(r.stdout()).isEmpty();
    }

    /**
     * psql interpolates {@code :'name'} only in SQL it reads from its input, never in {@code -c} (psql 16:
     * "syntax error at or near ':'"), and a password given as {@code -v name=value} sits in the process list.
     * The role SQL therefore goes through stdin and reads the password from the environment ({@code \getenv}).
     */
    @Test
    void prepareFeedsTheRoleSqlThroughStdinAndReadsThePasswordFromTheEnvironmentNotArgv() throws Exception {
        Result r = run(LANE, Map.of(), "prepare");

        assertThat(r.exit()).as(r.stderr()).isEqualTo(DRY_RUN_EXIT);
        assertThat(r.lines()).as("a psql variable reference on a -c line is never interpolated")
                .noneMatch(l -> l.contains(" -c ") && l.contains(":'"));
        assertThat(r.lines()).as("the password never travels as an argument, redacted or not")
                .noneMatch(l -> l.contains("ro_password="));
        assertThat(r.stdout()).contains("\\getenv ro_password PARITY_RO_PASSWORD").contains("PASSWORD %L").contains(":'ro_password'");
        int getenv = -1;
        for (int i = 0; i < r.lines().size(); i++) {
            if (r.lines().get(i).contains("\\getenv ro_password")) {
                getenv = i;
                break;
            }
        }
        int open = -1;
        for (int i = getenv; i >= 0; i--) {
            if (r.lines().get(i).endsWith("<<SQL")) {
                open = i;
                break;
            }
        }
        assertThat(open).as("the role SQL is a heredoc on a psql command").isGreaterThanOrEqualTo(0);
        assertThat(r.lines().get(open)).startsWith("psql ").contains("-d postgres").doesNotContain(" -c ");
        assertThat(r.lines().subList(open, r.lines().size())).contains("SQL");
        assertThat(r.stdout()).contains("CREATE ROLE").contains("ALTER ROLE").contains("default_transaction_read_only = on");
    }

    @Test
    void runPlaysOneInvocationPerContextWithEveryServiceOutboxAndTheLegacyRowsWhereAContextHoldsMigratedScenarios() throws Exception {
        Result r = run(LANE, withCurrency(Map.of()), "run");

        assertThat(r.exit()).as(r.stderr()).isEqualTo(DRY_RUN_EXIT);
        assertThat(r.lines()).contains("--monolith-url", "http://127.0.0.1:8080", "--local-issuer", "--currency", "USD",
                "svc-ln-loan-lifecycle=http://127.0.0.1:8091", "svc-cus-profile-kyc=http://127.0.0.1:8092",
                "svc-pay-initiation-settlement=http://127.0.0.1:8093", "svc-rsk-decisioning=http://127.0.0.1:8094",
                "svc-cmp-evidence=http://127.0.0.1:8095",
                "svc-ln-loan-lifecycle=jdbc:postgresql://127.0.0.1:5433/parity_ln?user=parity_ro",
                "svc-cus-profile-kyc=jdbc:postgresql://127.0.0.1:5433/parity_cus?user=parity_ro",
                "svc-pay-initiation-settlement=jdbc:postgresql://127.0.0.1:5433/parity_pay?user=parity_ro",
                "svc-rsk-decisioning=jdbc:postgresql://127.0.0.1:5433/parity_rsk?user=parity_ro",
                "svc-cmp-evidence=jdbc:postgresql://127.0.0.1:5433/parity_cmp?user=parity_ro",
                "jdbc:postgresql://127.0.0.1:5433/parity_monolith?user=parity_ro");
        // one invocation per context (the harness takes one --context); LN-M01 (context loan) and CU-M01 (context
        // customer) are NOT_RUNNABLE without --monolith-db, so those two contexts get the legacy snapshot
        assertThat(valuesOf(r.lines(), "--context")).containsExactly("loan", "customer", "payment", "risk", "compliance");
        assertThat(contextsWith(r.lines(), "--monolith-db")).containsExactly("loan", "customer");
        // --cutover refuses --row and --scenario (it runs whole contexts), so the lane never adds them
        assertThat(r.lines()).doesNotContain("--row", "--scenario", "--cutover");
    }

    /** The {@code --context} of each printed harness invocation whose arguments include {@code flag}, in order. */
    private static List<String> contextsWith(List<String> lines, String flag) {
        List<Boolean> flags = new java.util.ArrayList<>();
        List<String> contexts = new java.util.ArrayList<>();
        int invocation = -1;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.endsWith("/parity-harness")) {
                invocation++;
                flags.add(false);
                contexts.add(null);
            }
            if (invocation < 0) {
                continue;
            }
            if (line.equals(flag)) {
                flags.set(invocation, true);
            }
            if (line.equals("--context") && i + 1 < lines.size()) {
                contexts.set(invocation, lines.get(i + 1));
            }
        }
        List<String> with = new java.util.ArrayList<>();
        for (int i = 0; i < flags.size(); i++) {
            if (flags.get(i)) {
                with.add(contexts.get(i));
            }
        }
        return with;
    }

    @Test
    void extraArgumentsSuchAsACutOverReachEveryInvocation() throws Exception {
        Result r = run(LANE, withCurrency(Map.of()), "run", "--cutover", "--revision", "monolith=0123abc");

        assertThat(r.exit()).as(r.stderr()).isEqualTo(DRY_RUN_EXIT);
        assertThat(r.lines().stream().filter("--cutover"::equals).count()).as("one per context").isEqualTo(5);
        assertThat(valuesOf(r.lines(), "--revision")).containsOnly("monolith=0123abc").hasSize(5);
        assertThat(r.lines()).doesNotContain("--row", "--scenario");
    }

    @Test
    void backfillRunsLoanThenCustomerThenStep3aWithTheCurrencyAndNoPasswordInAnyConninfo(@TempDir Path dir) throws Exception {
        Result r = run(LANE, withCurrency(serviceDirs(dir)), "backfill");

        assertThat(r.exit()).as(r.stderr()).isEqualTo(DRY_RUN_EXIT);
        int loan = r.stdout().indexOf("loan/db/backfill/run-backfill.sh");
        int customer = r.stdout().indexOf("customer/db/backfill/run-backfill.sh");
        int step3a = r.stdout().indexOf("migrated/step-3a.sh");
        int seed = r.stdout().indexOf("customer/db/fixtures/parity_seed_customers.sql");
        assertThat(List.of(loan, customer, step3a, seed)).isSorted().allMatch(i -> i >= 0);
        assertThat(r.stdout()).contains("dbname=parity_monolith").contains("dbname=parity_ln").contains("dbname=parity_cus");
        assertThat(r.lines().stream().filter(l -> l.contains("run-backfill.sh") || l.contains("step-3a.sh")))
                .allMatch(l -> l.endsWith(" USD"));
        // the behaviour scenarios assume the customer service's CUST-* fixture (one transaction, into the customer DB)
        assertThat(r.lines().stream().filter(l -> l.contains("parity_seed_customers.sql")))
                .singleElement().satisfies(l -> assertThat(l).startsWith("psql ").contains("-d parity_cus").contains(" -1 ").contains("ON_ERROR_STOP=1"));
        assertThat(r.stdout()).doesNotContainIgnoringCase("password=");
    }

    @Test
    void backfillRefusesACustomerCheckoutWithoutTheBehaviourFixture(@TempDir Path dir) throws Exception {
        Map<String, String> env = withCurrency(serviceDirs(dir));
        Files.delete(dir.resolve("customer/db/fixtures/parity_seed_customers.sql"));

        Result r = run(LANE, env, "backfill");

        assertThat(r.exit()).isEqualTo(2);
        assertThat(r.stderr()).contains("parity_seed_customers.sql");
        assertThat(r.stdout()).isEmpty();
    }

    @Test
    void backfillRefusesMissingServiceCheckouts(@TempDir Path dir) throws Exception {
        Result r = run(LANE, withCurrency(Map.of("PARITY_SVC_LOAN_DIR", dir.toString(), "PARITY_SVC_CUSTOMER_DIR", dir.toString())), "backfill");

        assertThat(r.exit()).isEqualTo(2);
        assertThat(r.stderr()).contains("run-backfill.sh");
    }

    @Test
    void aMissingOrMalformedCurrencyIsRefusedBeforeAnythingRuns(@TempDir Path dir) throws Exception {
        for (String phase : List.of("backfill", "run")) {
            Result missing = run(LANE, serviceDirs(dir), phase);
            Result lower = run(LANE, withCurrency(Map.of("PARITY_CURRENCY", "usd")), phase);

            assertThat(missing.exit()).as(phase + " without currency").isEqualTo(2);
            assertThat(missing.stderr()).contains("PARITY_CURRENCY");
            assertThat(missing.stdout()).isEmpty();
            assertThat(lower.exit()).as(phase + " with 'usd'").isEqualTo(2);
            assertThat(lower.stderr()).contains("ISO 4217");
        }
    }

    @Test
    void anUnknownPhaseOrNoPhaseIsRefused() throws Exception {
        assertThat(run(LANE, Map.of(), "deploy").exit()).isEqualTo(2);
        assertThat(run(LANE, Map.of()).exit()).isEqualTo(2);
        assertThat(run(LANE, Map.of(), "deploy").stderr()).contains("prepare|backfill|run");
    }

    @Test
    void noPhasePrintsAPassword(@TempDir Path dir) throws Exception {
        for (String phase : List.of("prepare", "backfill", "run")) {
            Result r = run(LANE, withCurrency(serviceDirs(dir)), phase);

            assertThat(r.exit()).as(phase).isEqualTo(DRY_RUN_EXIT);
            assertThat(r.all()).as(phase).doesNotContain(PG_SECRET).doesNotContain(RO_SECRET);
        }
    }

    @Test
    void prepareRequiresTheReadOnlyRolePassword() throws Exception {
        Result r = run(LANE, Map.of("PARITY_RO_PASSWORD", ""), "prepare");

        assertThat(r.exit()).isEqualTo(2);
        assertThat(r.stderr()).contains("PARITY_RO_PASSWORD");
    }

    @Test
    void step3aRebuildsOneReservationPerOpenLegacyLoanInTheCustomerSchema() throws Exception {
        Result r = run(STEP_3A, Map.of(), "host=127.0.0.1 port=5433 dbname=parity_monolith", "host=127.0.0.1 port=5433 dbname=parity_cus", "USD");

        assertThat(r.exit()).as(r.stderr()).isEqualTo(DRY_RUN_EXIT);
        assertThat(r.stdout()).contains("REPEATABLE READ READ ONLY").contains("FROM loans WHERE NOT is_paid")
                .contains("sc_cus_profile_kyc.credit_reservation").contains("ON CONFLICT (customer_id, reference) DO NOTHING")
                .contains("SET used_credit").contains("currency=USD");
        assertThat(r.all()).doesNotContain(PG_SECRET).doesNotContainIgnoringCase("password=");
    }

    /**
     * The reconcile figures are parsed from psql's output. Without {@code -q} the command tags of the apply
     * transaction (BEGIN, INSERT, UPDATE, COMMIT) land in that output and the check fails on applied data
     * ("loans of unknown customers: BEGIN"). The dry run prints the very command the real run uses.
     */
    @Test
    void step3aReadsTheFiguresFromAQuietUnalignedPsqlSoCommandTagsCannotPolluteThem() throws Exception {
        Result r = run(STEP_3A, Map.of(), "host=127.0.0.1 port=5433 dbname=parity_monolith", "host=127.0.0.1 port=5433 dbname=parity_cus", "USD");

        assertThat(r.exit()).as(r.stderr()).isEqualTo(DRY_RUN_EXIT);
        assertThat(r.lines().stream().filter(l -> l.startsWith("psql ") && l.contains("currency=USD")))
                .as("the apply-and-verify command").singleElement()
                .satisfies(l -> assertThat(l).contains(" -q ").contains(" -At ").contains("ON_ERROR_STOP=1").endsWith("<<SQL"));
    }

    @Test
    void step3aRefusesAMissingOrMalformedCurrencyAndTheWrongArity() throws Exception {
        Result missing = run(STEP_3A, Map.of(), "dbname=a", "dbname=b");
        Result lower = run(STEP_3A, Map.of(), "dbname=a", "dbname=b", "usd");
        Result extra = run(STEP_3A, Map.of(), "dbname=a", "dbname=b", "USD", "more");

        assertThat(missing.exit()).isEqualTo(2);
        assertThat(missing.stderr()).contains("currency");
        assertThat(lower.exit()).isEqualTo(2);
        assertThat(lower.stderr()).contains("ISO 4217");
        assertThat(extra.exit()).isEqualTo(2);
    }
}
