package com.bank.parity.events;

import com.bank.parity.cli.ParityCliArgs;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * The read-only guard every parity JDBC connection goes through (design section 2.2): the session is made read-only
 * on the server ({@code SET SESSION CHARACTERISTICS AS TRANSACTION READ ONLY}, so every transaction, autocommit or
 * not, refuses writes) besides {@code setReadOnly(true)}, and any role that could INSERT, UPDATE, DELETE or
 * TRUNCATE the tables the run reads is refused (review m1). The run is evidence about the services; it must not be
 * able to alter them.
 */
public final class ReadOnlyGuard {

    private static final Pattern TABLE = Pattern.compile("[a-z_][a-z0-9_]*(\\.[a-z_][a-z0-9_]*)?");
    /** The privileges that alter a table; any one of them disqualifies a parity role. */
    static final List<String> WRITE_PRIVILEGES = List.of("INSERT", "UPDATE", "DELETE", "TRUNCATE");

    private ReadOnlyGuard() {
    }

    /** A qualified table name from the catalog, refused unless it is plain {@code schema.table} identifiers. */
    public static String table(String name) {
        if (name == null || !TABLE.matcher(name).matches()) {
            throw new IllegalArgumentException("not a plain table name: " + name);
        }
        return name;
    }

    public static Connection connect(String url, Optional<String> password) throws SQLException {
        Properties props = new Properties();
        password.ifPresent(p -> props.setProperty("password", p));
        Connection c = DriverManager.getConnection(url, props);
        try {
            c.setReadOnly(true);
            // the driver's read-only flag covers explicit transactions only; the server-side session characteristic
            // covers autocommit statements too
            try (Statement st = c.createStatement()) {
                st.execute("SET SESSION CHARACTERISTICS AS TRANSACTION READ ONLY");
            }
        } catch (SQLException | RuntimeException e) {
            c.close();
            throw e;
        }
        return c;
    }

    /**
     * Refuses the connection when {@code current_user} may INSERT, UPDATE, DELETE or TRUNCATE any listed table,
     * naming the table and every privilege it holds, so the operator knows what to revoke.
     */
    public static void refuseIfWritable(Connection c, String url, List<String> tables) throws SQLException {
        for (String table : tables) {
            List<String> held = new ArrayList<>();
            for (String privilege : WRITE_PRIVILEGES) {
                try (PreparedStatement ps = c.prepareStatement("SELECT has_table_privilege(current_user, ?, ?)")) {
                    ps.setString(1, table(table));
                    ps.setString(2, privilege);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next() && rs.getBoolean(1)) {
                            held.add(privilege);
                        }
                    }
                }
            }
            if (!held.isEmpty()) {
                throw new IllegalStateException("refusing " + ParityCliArgs.withoutCredentials(url) + ": its role can "
                        + String.join(", ", held) + " " + table + "; a parity run needs a read-only role (SELECT only)");
            }
        }
    }
}
