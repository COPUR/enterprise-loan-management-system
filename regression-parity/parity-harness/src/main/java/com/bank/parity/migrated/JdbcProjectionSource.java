package com.bank.parity.migrated;

import com.bank.parity.cli.ParityCliArgs;
import com.bank.parity.events.ReadOnlyGuard;
import com.bank.parity.json.ExactJson;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Runs catalog projections against the monolith-shaped snapshot over JDBC, read-only at REPEATABLE READ
 * (design section 1.2): every read of one scenario sees the same rows, and the snapshot id is recorded for the
 * report. Refuses a role that can INSERT into any of the tables it reads, so a parity run can never be the
 * thing that changed the legacy data. Decimals keep their scale ({@code 6000.00} stays {@code 6000.00}).
 */
public final class JdbcProjectionSource implements ProjectionSource {

    private final String url;
    private final Optional<String> password;
    private final List<String> guardTables;
    private final Runnable betweenStatements;

    /** @param guardTables tables the projections read; INSERT privilege on any of them refuses the connection */
    public JdbcProjectionSource(String url, Optional<String> password, List<String> guardTables) {
        this(url, password, guardTables, () -> { });
    }

    /** With a hook run between two projections of one transaction (tests prove the snapshot isolation). */
    public JdbcProjectionSource(String url, Optional<String> password, List<String> guardTables, Runnable betweenStatements) {
        this.url = url;
        this.password = password;
        this.guardTables = List.copyOf(guardTables);
        this.betweenStatements = betweenStatements;
    }

    /** Connects once and applies the read-only guard, so a wrong URL or a writable role is found before any run. */
    public void check() {
        try (Connection c = ReadOnlyGuard.connect(url, password)) {
            ReadOnlyGuard.refuseIfWritable(c, url, guardTables);
        } catch (SQLException e) {
            throw new IllegalStateException(ParityCliArgs.withoutCredentials(url) + ": " + e.getMessage(), e);
        }
    }

    @Override
    public Projection project(Path sql, String currency) {
        return projectAll(List.of(sql), currency).get(sql);
    }

    @Override
    public Map<Path, Projection> projectAll(List<Path> sqls, String currency) {
        Map<Path, Projection> out = new LinkedHashMap<>();
        try (Connection c = ReadOnlyGuard.connect(url, password)) {
            ReadOnlyGuard.refuseIfWritable(c, url, guardTables);
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                st.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY");
            }
            Map<String, String> snapshot = new TreeMap<>();
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT current_database(), pg_current_snapshot()::text")) {
                rs.next();
                snapshot.put("database", rs.getString(1));
                snapshot.put("pg_current_snapshot", rs.getString(2));
            }
            boolean first = true;
            for (Path sql : sqls) {
                if (!first) {
                    betweenStatements.run();
                }
                first = false;
                Map<String, JsonNode> rows = new LinkedHashMap<>();
                try (PreparedStatement ps = c.prepareStatement(read(sql))) {
                    ps.setString(1, currency);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String key = rs.getString("key");
                            if (rows.put(key, ExactJson.parse(rs.getString("body"))) != null) {
                                throw new IllegalStateException("projection " + sql.getFileName() + " returned key " + key + " twice");
                            }
                        }
                    }
                }
                Map<String, String> own = new TreeMap<>(snapshot);
                own.put("rowCount", String.valueOf(rows.size()));
                out.put(sql, new Projection(rows, own));
            }
            c.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("projection against " + ParityCliArgs.withoutCredentials(url) + ": " + e.getMessage(), e);
        }
        return out;
    }

    private static String read(Path sql) {
        try {
            return Files.readString(sql);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read projection " + sql, e);
        }
    }
}
