package com.bank.parity.db;

import com.bank.parity.events.OutboxEventSource;
import com.bank.parity.events.ReadOnlyGuard;
import com.bank.parity.events.RecordedEvent;
import com.bank.parity.events.Watermark;
import com.bank.parity.migrated.JdbcProjectionSource;
import com.bank.parity.migrated.ProjectionSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

/**
 * The JDBC adapters against a real PostgreSQL ({@code PARITY_TEST_PG_URL}, a superuser or database owner such as
 * {@code jdbc:postgresql://127.0.0.1:5433/postgres?user=postgres}; password from {@code PARITY_TEST_PG_PASSWORD}).
 * Run by {@code parityDbTest}, never by {@code test}; it fails, not skips, when the database is unreachable.
 * Creates one {@code parity_test_<hex>} database and two login roles, {@code parity_test_ro_<hex>} (SELECT only) and
 * {@code parity_test_up_<hex>} (SELECT and UPDATE, never INSERT), and drops all three.
 */
class JdbcAdaptersDbTest {

    private static String adminUrl;
    private static String adminPassword;
    private static String base;
    private static String adminQuery;
    private static String database;
    private static String role;
    private static String rolePassword;
    private static String updateRole;
    private static String updateRolePassword;
    private static Connection admin;

    private static String roUrl() {
        return base + "/" + database + "?user=" + role;
    }

    private static String updateUrl() {
        return base + "/" + database + "?user=" + updateRole;
    }

    private static String ownerUrl() {
        return base + "/" + database + (adminQuery.isEmpty() ? "" : "?" + adminQuery);
    }

    @BeforeAll
    static void createDatabaseAndRole() throws Exception {
        adminUrl = System.getenv("PARITY_TEST_PG_URL");
        if (adminUrl == null || adminUrl.isBlank()) {
            fail("PARITY_TEST_PG_URL is not set: parityDbTest needs a reachable PostgreSQL and never skips");
        }
        adminPassword = Optional.ofNullable(System.getenv("PARITY_TEST_PG_PASSWORD")).orElse("");
        int q = adminUrl.indexOf('?');
        String noQuery = q < 0 ? adminUrl : adminUrl.substring(0, q);
        adminQuery = q < 0 ? "" : adminUrl.substring(q + 1);
        base = noQuery.substring(0, noQuery.lastIndexOf('/'));
        String hex = HexFormat.of().formatHex(java.security.SecureRandom.getInstanceStrong().generateSeed(4));
        database = "parity_test_" + hex;
        role = "parity_test_ro_" + hex;
        rolePassword = java.util.UUID.randomUUID().toString();
        updateRole = "parity_test_up_" + hex;
        updateRolePassword = java.util.UUID.randomUUID().toString();
        try {
            admin = DriverManager.getConnection(adminUrl, props(adminPassword));
        } catch (SQLException e) {
            fail("PARITY_TEST_PG_URL " + adminUrl.replaceAll("password=[^&]*", "password=***") + " is unreachable: " + e.getMessage());
        }
        try (Statement st = admin.createStatement()) {
            st.execute("CREATE DATABASE " + database);
            st.execute("CREATE ROLE " + role + " LOGIN PASSWORD '" + rolePassword + "'");
            st.execute("ALTER ROLE " + role + " SET default_transaction_read_only = on");
            st.execute("CREATE ROLE " + updateRole + " LOGIN PASSWORD '" + updateRolePassword + "'");
        }
        try (Connection owner = DriverManager.getConnection(ownerUrl(), props(adminPassword)); Statement st = owner.createStatement()) {
            st.execute("CREATE TABLE loans (id varchar(36) PRIMARY KEY, loan_amount numeric(19,2) NOT NULL, interest_rate numeric(19,3) NOT NULL)");
            st.execute("INSERT INTO loans VALUES ('11111111-1111-1111-1111-111111111111', 6000.00, 0.100), ('22222222-2222-2222-2222-222222222222', 10000.00, 0.200)");
            st.execute("CREATE SCHEMA sc_ln_loan_lifecycle");
            st.execute("CREATE TABLE sc_ln_loan_lifecycle.outbox_event (event_id uuid PRIMARY KEY, created_seq bigint GENERATED ALWAYS AS IDENTITY,"
                    + " aggregate_type varchar(64) NOT NULL, aggregate_id varchar(64) NOT NULL, event_type varchar(128) NOT NULL,"
                    + " topic varchar(249) NOT NULL, payload jsonb NOT NULL, CONSTRAINT uq_outbox_created_seq UNIQUE (created_seq))");
            st.execute("GRANT USAGE ON SCHEMA sc_ln_loan_lifecycle TO " + role);
            st.execute("GRANT SELECT ON loans, sc_ln_loan_lifecycle.outbox_event TO " + role);
            st.execute("GRANT USAGE ON SCHEMA sc_ln_loan_lifecycle TO " + updateRole);
            st.execute("GRANT SELECT, UPDATE ON loans, sc_ln_loan_lifecycle.outbox_event TO " + updateRole);
        }
    }

    @AfterAll
    static void dropDatabaseAndRole() throws Exception {
        if (admin == null) {
            return;
        }
        try (Statement st = admin.createStatement()) {
            if (database != null && database.startsWith("parity_test_")) {
                st.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
            if (role != null && role.startsWith("parity_test_ro_")) {
                st.execute("DROP ROLE IF EXISTS " + role);
            }
            if (updateRole != null && updateRole.startsWith("parity_test_up_")) {
                st.execute("DROP ROLE IF EXISTS " + updateRole);
            }
        }
        admin.close();
    }

    private static java.util.Properties props(String password) {
        java.util.Properties p = new java.util.Properties();
        if (password != null && !password.isEmpty()) {
            p.setProperty("password", password);
        }
        return p;
    }

    private static void insertOutbox(String eventType, String aggregateId, String payload) throws Exception {
        try (Connection owner = DriverManager.getConnection(ownerUrl(), props(adminPassword)); Statement st = owner.createStatement()) {
            st.execute("INSERT INTO sc_ln_loan_lifecycle.outbox_event (event_id, aggregate_type, aggregate_id, event_type, topic, payload) VALUES ('"
                    + java.util.UUID.randomUUID() + "', 'Loan', '" + aggregateId + "', '" + eventType + "', 'evt.ln.loan.v1', '" + payload + "'::jsonb)");
        }
    }

    @Test
    void aProjectionReadsEveryRowWithItsScaleInsideOneRepeatableReadSnapshot(@TempDir Path dir) throws Exception {
        Path first = dir.resolve("loan-get.sql");
        Files.writeString(first, "WITH run AS (SELECT ?::text AS currency)\nSELECT l.id AS key, json_build_object('loanId', l.id,"
                + " 'principalAmount', l.loan_amount, 'flatTotalRate', l.interest_rate, 'currency', (SELECT currency FROM run)) AS body"
                + " FROM loans l ORDER BY l.id");
        Path second = dir.resolve("loan-count.sql");
        Files.writeString(second, "SELECT 'all' AS key, json_build_object('rows', count(*), 'currency', ?::text) AS body FROM loans");
        AtomicInteger between = new AtomicInteger();
        JdbcProjectionSource source = new JdbcProjectionSource(roUrl(), Optional.of(rolePassword), List.of("loans"), () -> {
            if (between.getAndIncrement() == 0) {
                try {
                    try (Connection owner = DriverManager.getConnection(ownerUrl(), props(adminPassword)); Statement st = owner.createStatement()) {
                        st.execute("INSERT INTO loans VALUES ('33333333-3333-3333-3333-333333333333', 1350.00, 0.300)");
                    }
                } catch (SQLException e) {
                    throw new IllegalStateException(e);
                }
            }
        });

        Map<Path, ProjectionSource.Projection> all = source.projectAll(List.of(first, second), "USD");

        ProjectionSource.Projection loans = all.get(first);
        assertThat(loans.rows()).containsOnlyKeys("11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222");
        assertThat(loans.rows().get("11111111-1111-1111-1111-111111111111").get("principalAmount").toString()).isEqualTo("6000.00");
        assertThat(loans.rows().get("22222222-2222-2222-2222-222222222222").get("flatTotalRate").toString()).isEqualTo("0.200");
        assertThat(loans.rows().get("11111111-1111-1111-1111-111111111111").get("currency").asText()).isEqualTo("USD");
        assertThat(loans.snapshot()).containsEntry("database", database).containsEntry("rowCount", "2").containsKey("pg_current_snapshot");
        // the row inserted between the two statements is outside the snapshot: both reads see the same rows
        assertThat(all.get(second).rows().get("all").get("rows").asLong()).isEqualTo(2L);
        assertThat(all.get(second).snapshot().get("pg_current_snapshot")).isEqualTo(loans.snapshot().get("pg_current_snapshot"));
        // and a later projection sees it
        assertThat(source.project(second, "USD").rows().get("all").get("rows").asLong()).isEqualTo(3L);
    }

    @Test
    void aRoleThatCanInsertIsRefusedForBothAdapters() {
        assertThatThrownBy(() -> new JdbcProjectionSource(ownerUrl(), Optional.of(adminPassword), List.of("loans"))
                .project(Path.of("nothing.sql"), "USD"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("INSERT").hasMessageContaining("loans").hasMessageNotContaining(adminPassword.isEmpty() ? "password=" : adminPassword);
        try (OutboxEventSource owner = new OutboxEventSource("svc-ln-loan-lifecycle", ownerUrl(), Optional.of(adminPassword),
                "sc_ln_loan_lifecycle.outbox_event", "created_seq")) {
            assertThatThrownBy(owner::check).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("INSERT").hasMessageContaining("sc_ln_loan_lifecycle.outbox_event");
        }
        try (OutboxEventSource ro = new OutboxEventSource("svc-ln-loan-lifecycle", roUrl(), Optional.of(rolePassword),
                "sc_ln_loan_lifecycle.outbox_event", "created_seq")) {
            ro.check();
            assertThat(ro.unavailable()).isEmpty();
            assertThat(ro.describe()).contains("sc_ln_loan_lifecycle.outbox_event").doesNotContain(rolePassword);
        }
    }

    /** Review m1: a role that cannot INSERT but can UPDATE, DELETE or TRUNCATE could still alter the evidence. */
    @Test
    void aRoleThatCanUpdateIsRefusedNamingThePrivilege() {
        assertThatThrownBy(() -> new JdbcProjectionSource(updateUrl(), Optional.of(updateRolePassword), List.of("loans"))
                .project(Path.of("nothing.sql"), "USD"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("UPDATE").hasMessageContaining("loans").hasMessageNotContaining("INSERT")
                .hasMessageNotContaining(updateRolePassword);
        try (OutboxEventSource update = new OutboxEventSource("svc-ln-loan-lifecycle", updateUrl(), Optional.of(updateRolePassword),
                "sc_ln_loan_lifecycle.outbox_event", "created_seq")) {
            assertThatThrownBy(update::check).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("UPDATE").hasMessageContaining("sc_ln_loan_lifecycle.outbox_event");
        }
        // the owner holds all four: every one is named, so the operator knows what to revoke
        assertThatThrownBy(() -> new JdbcProjectionSource(ownerUrl(), Optional.of(adminPassword), List.of("loans"))
                .project(Path.of("nothing.sql"), "USD"))
                .hasMessageContaining("INSERT, UPDATE, DELETE, TRUNCATE");
    }

    /**
     * Review m1: beyond the privilege check, the session itself is read-only ({@code SET SESSION CHARACTERISTICS AS
     * TRANSACTION READ ONLY}), so even an owner's connection through the guard cannot write, in autocommit or not.
     */
    @Test
    void aGuardedConnectionIsReadOnlyForItsWholeSessionEvenForTheOwner() throws Exception {
        try (Connection c = ReadOnlyGuard.connect(ownerUrl(), Optional.of(adminPassword)); Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("SHOW transaction_read_only")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).as("transaction_read_only in autocommit").isEqualTo("on");
            }
            assertThatThrownBy(() -> st.execute("INSERT INTO loans VALUES ('44444444-4444-4444-4444-444444444444', 1.00, 0.100)"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("read-only");
            c.setAutoCommit(false);
            assertThatThrownBy(() -> st.execute("DELETE FROM loans WHERE id = '11111111-1111-1111-1111-111111111111'"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("read-only");
            c.rollback();
        }
        try (Connection owner = DriverManager.getConnection(ownerUrl(), props(adminPassword)); Statement st = owner.createStatement();
             ResultSet rs = st.executeQuery("SELECT count(*) FROM loans WHERE id = '44444444-4444-4444-4444-444444444444'")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getLong(1)).as("nothing was written").isZero();
        }
    }

    @Test
    void theOutboxWindowIsEveryRowAfterTheWatermarkInCreatedSeqOrder() throws Exception {
        insertOutbox("Lending.Loan.Created.v1", "LOAN-A", "{\"eventType\":\"Lending.Loan.Created.v1\",\"aggregateId\":\"LOAN-A\",\"data\":{\"principalAmount\":{\"amount\":\"10000.00\",\"currency\":\"USD\"}}}");
        try (OutboxEventSource source = new OutboxEventSource("svc-ln-loan-lifecycle", roUrl(), Optional.of(rolePassword),
                "sc_ln_loan_lifecycle.outbox_event", "created_seq")) {
            Watermark before = source.watermark();
            assertThat(source.since(before)).isEmpty();

            insertOutbox("Lending.Loan.Approved.v1", "LOAN-A", "{\"aggregateId\":\"LOAN-A\",\"data\":{}}");
            insertOutbox("Lending.Loan.Disbursed.v1", "LOAN-A", "{\"aggregateId\":\"LOAN-A\",\"data\":{\"principalAmount\":{\"amount\":\"10000.00\",\"currency\":\"USD\"}}}");
            List<RecordedEvent> window = source.since(before);

            assertThat(before.position("svc-ln-loan-lifecycle")).isGreaterThanOrEqualTo(1L);
            assertThat(window).extracting(RecordedEvent::type).containsExactly("Lending.Loan.Approved.v1", "Lending.Loan.Disbursed.v1");
            assertThat(window.get(1).seq()).isEqualTo(window.getFirst().seq() + 1);
            assertThat(window.get(1).basis()).isEqualTo("outbox");
            assertThat(window.get(1).aggregateType()).isEqualTo("Loan");
            assertThat(window.get(1).aggregateId()).isEqualTo("LOAN-A");
            assertThat(window.get(1).payload().get("data").get("principalAmount").get("amount").asText()).isEqualTo("10000.00");
            assertThat(source.watermark().position("svc-ln-loan-lifecycle")).isEqualTo(window.get(1).seq());
            assertThat(source.since(source.watermark())).isEmpty();
        }
    }
}
