package com.bank.parity.events;

import com.bank.parity.cli.ParityCliArgs;
import com.bank.parity.json.ExactJson;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One service's transactional outbox over JDBC (design section 2.2): the watermark is {@code max(created_seq)},
 * a window every row above it in sequence order, {@code basis = outbox}. Read-only; {@link #check()} refuses a
 * role that can INSERT into the outbox. One connection is kept open for the run.
 */
public final class OutboxEventSource implements EventSource, AutoCloseable {

    public static final String BASIS = "outbox";

    private final String serviceId;
    private final String url;
    private final Optional<String> password;
    private final String outbox;
    private final String seq;
    private Connection connection;

    /**
     * @param outbox {@code schema.table} from stores.yaml
     * @param seq    the identity column ({@code created_seq})
     */
    public OutboxEventSource(String serviceId, String url, Optional<String> password, String outbox, String seq) {
        this.serviceId = serviceId;
        this.url = url;
        this.password = password;
        this.outbox = ReadOnlyGuard.table(outbox);
        this.seq = ReadOnlyGuard.table(seq);
    }

    /** Connects and applies the read-only guard; throws when the role could write the outbox. */
    public synchronized void check() {
        try {
            ReadOnlyGuard.refuseIfWritable(connection(), url, List.of(outbox));
        } catch (SQLException e) {
            throw new IllegalStateException(describe() + ": " + e.getMessage(), e);
        }
    }

    private Connection connection() throws SQLException {
        if (connection == null || connection.isClosed()) {
            connection = ReadOnlyGuard.connect(url, password);
        }
        return connection;
    }

    @Override
    public synchronized Watermark watermark() {
        try (Statement st = connection().createStatement();
             ResultSet rs = st.executeQuery("SELECT coalesce(max(" + seq + "), 0) FROM " + outbox)) {
            rs.next();
            return new Watermark(Map.of(serviceId, rs.getLong(1)));
        } catch (SQLException e) {
            throw new IllegalStateException(describe() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized List<RecordedEvent> since(Watermark mark) {
        List<RecordedEvent> out = new ArrayList<>();
        try (PreparedStatement ps = connection().prepareStatement("SELECT " + seq + ", aggregate_type, aggregate_id, event_type,"
                + " payload::text FROM " + outbox + " WHERE " + seq + " > ? ORDER BY " + seq)) {
            ps.setLong(1, mark.position(serviceId));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new RecordedEvent(rs.getLong(1), BASIS, rs.getString(4), rs.getString(2), rs.getString(3),
                            ExactJson.parse(rs.getString(5))));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(describe() + ": " + e.getMessage(), e);
        }
        return out;
    }

    @Override
    public String describe() {
        return "outbox " + outbox + " of " + serviceId + " at " + ParityCliArgs.withoutCredentials(url);
    }

    @Override
    public synchronized void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                // nothing to recover: the run is over
            }
            connection = null;
        }
    }
}
