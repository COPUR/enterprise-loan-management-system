package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJisrSettlement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJisrSettlementRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class JpaCbdcJisrSettlementAdapter implements CbdcJisrSettlementRepository {

    private static final String INSERT_LEG_SQL = """
            INSERT INTO cbdc_jisr_bilateral_legs
                (leg_id, settlement_id, leg_side, ledger_entry_id, currency, amount_minor, leg_status, posted_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_LEGS_FOR_SETTLEMENT_SQL = """
            SELECT leg_id, settlement_id, leg_side, ledger_entry_id, currency, amount_minor, leg_status, posted_at
            FROM cbdc_jisr_bilateral_legs
            WHERE settlement_id = ?
            ORDER BY leg_side ASC
            """;

    private final SpringDataCbdcJisrSettlementRepository jpa;
    private final JdbcTemplate jdbcTemplate;

    public JpaCbdcJisrSettlementAdapter(
            SpringDataCbdcJisrSettlementRepository jpa,
            JdbcTemplate jdbcTemplate
    ) {
        this.jpa = jpa;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public CbdcJisrSettlement saveNew(CbdcJisrSettlement settlement) {
        CbdcJisrSettlementEntity saved = jpa.saveAndFlush(CbdcJisrSettlementEntity.fromDomain(settlement, true));
        insertLegsBatch(settlement.legs());
        return saved.toDomain(settlement.legs());
    }

    @Override
    public CbdcJisrSettlement saveUpdated(CbdcJisrSettlement settlement) {
        CbdcJisrSettlementEntity existing = jpa.findByIdForUpdate(settlement.settlementId())
                .orElseThrow();
        existing.applyUpdate(settlement);
        jpa.saveAndFlush(existing);
        if (!settlement.legs().isEmpty()) {
            jdbcTemplate.update("DELETE FROM cbdc_jisr_bilateral_legs WHERE settlement_id = ?",
                    settlement.settlementId());
            insertLegsBatch(settlement.legs());
        }
        return existing.toDomain(settlement.legs());
    }

    @Override
    public Optional<CbdcJisrSettlement> findByCorridorAndIdempotencyKey(String corridorId, String idempotencyKey) {
        return jpa.findByCorridorIdAndIdempotencyKey(corridorId, idempotencyKey)
                .map(e -> e.toDomain(findLegs(e.getSettlementId())));
    }

    @Override
    public Optional<CbdcJisrSettlement> findByIdForUpdate(String settlementId) {
        return jpa.findByIdForUpdate(settlementId)
                .map(e -> e.toDomain(findLegs(e.getSettlementId())));
    }

    @Override
    public List<CbdcJisrSettlement> findByCorridorKeyset(
            String corridorId,
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    ) {
        int capped = Math.min(Math.max(limit, 1), 100);
        boolean hasCreated = cursorCreatedAt != null;
        boolean hasSettlement = cursorSettlementId != null && !cursorSettlementId.isBlank();
        if (hasCreated != hasSettlement) {
            throw new CbdcJourneyException(400, "invalid_cursor",
                    "Both cursorCreatedAt and cursorSettlementId must be supplied together");
        }
        List<CbdcJisrSettlementEntity> rows = hasCreated
                ? jpa.findCorridorPageAfterCursor(
                        corridorId, cursorCreatedAt, cursorSettlementId.trim(), PageRequest.of(0, capped))
                : jpa.findFirstCorridorPage(corridorId, PageRequest.of(0, capped));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<String, List<CbdcJisrSettlement.Leg>> legsBySettlement = loadLegsForBatch(
                rows.stream().map(CbdcJisrSettlementEntity::getSettlementId).toList());
        return rows.stream()
                .map(r -> r.toDomain(legsBySettlement.getOrDefault(r.getSettlementId(), List.of())))
                .toList();
    }

    private void insertLegsBatch(List<CbdcJisrSettlement.Leg> legs) {
        if (legs == null || legs.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(INSERT_LEG_SQL, new org.springframework.jdbc.core.BatchPreparedStatementSetter() {
            @Override
            public void setValues(java.sql.PreparedStatement ps, int i) throws java.sql.SQLException {
                CbdcJisrSettlement.Leg leg = legs.get(i);
                ps.setString(1, leg.legId());
                ps.setString(2, leg.settlementId());
                ps.setString(3, leg.legSide().name());
                ps.setString(4, leg.ledgerEntryId());
                ps.setString(5, leg.currency());
                ps.setBigDecimal(6, new java.math.BigDecimal(leg.amountMinor()));
                ps.setString(7, leg.legStatus().name());
                ps.setTimestamp(8, leg.postedAt() != null ? Timestamp.from(leg.postedAt()) : null);
            }

            @Override
            public int getBatchSize() {
                return legs.size();
            }
        });
    }

    private List<CbdcJisrSettlement.Leg> findLegs(String settlementId) {
        return jdbcTemplate.query(SELECT_LEGS_FOR_SETTLEMENT_SQL, (rs, rowNum) -> mapLeg(rs), settlementId);
    }

    private Map<String, List<CbdcJisrSettlement.Leg>> loadLegsForBatch(List<String> settlementIds) {
        String placeholders = String.join(",", Collections.nCopies(settlementIds.size(), "?"));
        String sql = """
                SELECT leg_id, settlement_id, leg_side, ledger_entry_id, currency, amount_minor, leg_status, posted_at
                FROM cbdc_jisr_bilateral_legs
                WHERE settlement_id IN (%s)
                ORDER BY settlement_id, leg_side ASC
                """.formatted(placeholders);
        Map<String, List<CbdcJisrSettlement.Leg>> grouped = new HashMap<>();
        jdbcTemplate.query(sql, rs -> {
            CbdcJisrSettlement.Leg leg = mapLeg(rs);
            grouped.computeIfAbsent(leg.settlementId(), k -> new java.util.ArrayList<>()).add(leg);
        }, settlementIds.toArray());
        return grouped;
    }

    private static CbdcJisrSettlement.Leg mapLeg(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp posted = rs.getTimestamp("posted_at");
        return new CbdcJisrSettlement.Leg(
                rs.getString("leg_id"),
                rs.getString("settlement_id"),
                CbdcJisrSettlement.LegSide.valueOf(rs.getString("leg_side")),
                rs.getString("ledger_entry_id"),
                rs.getString("currency"),
                rs.getBigDecimal("amount_minor").toBigInteger(),
                CbdcJisrSettlement.LegStatus.valueOf(rs.getString("leg_status")),
                posted != null ? posted.toInstant() : null
        );
    }
}
