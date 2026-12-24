package com.amanahfi.cbdc.journeys.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CbdcFlywayBaselineUpgradeTest {

    @Test
    @SuppressWarnings("unchecked")
    void shouldBaselineAndMigrateExistingDdlAutoUpdateSchemaUsingApplicationConfig() throws Exception {
        Map<String, Object> yaml;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("application.yml")) {
            assertThat(in).as("application.yml on classpath").isNotNull();
            yaml = new Yaml().load(in);
        }
        Map<String, Object> spring = (Map<String, Object>) yaml.get("spring");
        Map<String, Object> flywayCfg = (Map<String, Object>) spring.get("flyway");
        boolean baselineOnMigrate = resolveEnvBoolean(String.valueOf(flywayCfg.get("baseline-on-migrate")));
        String baselineVersion = flywayCfg.containsKey("baseline-version")
                ? resolveEnvString(String.valueOf(flywayCfg.get("baseline-version")))
                : "1";

        String jdbcUrl = "jdbc:h2:mem:cbdc_upgrade_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        try (Connection conn = DriverManager.getConnection(jdbcUrl, "sa", "");
             Statement stmt = conn.createStatement()) {
            // Simulate existing MVP-1 tables created by Hibernate ddl-auto: update without flyway_schema_history
            stmt.execute("""
                    CREATE TABLE cbdc_journey_mandates (
                        mandate_id VARCHAR(128) PRIMARY KEY,
                        agent_id VARCHAR(128) NOT NULL,
                        holder_wallet_id VARCHAR(128) NOT NULL,
                        status VARCHAR(32) NOT NULL,
                        currency VARCHAR(3) NOT NULL,
                        per_tx_cap_minor NUMERIC(38, 0) NOT NULL,
                        daily_cap_minor NUMERIC(38, 0) NOT NULL,
                        daily_spent_minor NUMERIC(38, 0) NOT NULL,
                        daily_window_utc_date DATE NOT NULL,
                        hitl_threshold_minor NUMERIC(38, 0) NOT NULL,
                        allowed_journeys VARCHAR(256) NOT NULL,
                        allowed_counterparties VARCHAR(4000) NOT NULL,
                        allowed_corridors VARCHAR(4000) NOT NULL,
                        expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
                        revoked_at TIMESTAMP WITH TIME ZONE,
                        revocation_reason VARCHAR(256),
                        version BIGINT
                    )
                    """);
            stmt.execute("""
                    CREATE TABLE cbdc_ledger_wallets (
                        wallet_id VARCHAR(128) PRIMARY KEY,
                        lfi_code VARCHAR(64) NOT NULL,
                        linked_deposit_account_id VARCHAR(128) NOT NULL,
                        tier VARCHAR(16) NOT NULL,
                        currency VARCHAR(3) NOT NULL,
                        balance_minor NUMERIC(38, 0) NOT NULL,
                        deposit_swept_minor NUMERIC(38, 0) NOT NULL,
                        offline_balance_minor NUMERIC(38, 0) NOT NULL,
                        offline_cap_minor NUMERIC(38, 0) NOT NULL,
                        frozen BOOLEAN NOT NULL,
                        freeze_reason VARCHAR(256),
                        version BIGINT
                    )
                    """);
            stmt.execute("""
                    CREATE TABLE cbdc_hitl_approvals (
                        challenge_id VARCHAR(128) PRIMARY KEY,
                        journey_code VARCHAR(32) NOT NULL,
                        mandate_id VARCHAR(128) NOT NULL,
                        action_fingerprint VARCHAR(64) NOT NULL,
                        status VARCHAR(32) NOT NULL,
                        initiator_agent_id VARCHAR(128) NOT NULL,
                        approver_id VARCHAR(128),
                        decision_note VARCHAR(500),
                        consumed BOOLEAN NOT NULL,
                        expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
                        version BIGINT
                    )
                    """);
            stmt.execute("""
                    CREATE TABLE cbdc_journey_audits (
                        audit_id VARCHAR(128) PRIMARY KEY,
                        journey_code VARCHAR(32) NOT NULL,
                        decision VARCHAR(32) NOT NULL,
                        reason VARCHAR(500) NOT NULL,
                        agent_id VARCHAR(128) NOT NULL,
                        mandate_id VARCHAR(128) NOT NULL,
                        wallet_id VARCHAR(128) NOT NULL,
                        traceparent VARCHAR(64) NOT NULL,
                        occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )
                    """);
            stmt.execute("""
                    CREATE TABLE cbdc_journey_idempotency (
                        composite_key VARCHAR(256) PRIMARY KEY,
                        operation VARCHAR(128) NOT NULL,
                        idempotency_key VARCHAR(128) NOT NULL,
                        request_hash VARCHAR(64) NOT NULL,
                        denied BOOLEAN NOT NULL,
                        http_status INTEGER NOT NULL,
                        error_code VARCHAR(128),
                        error_detail VARCHAR(500),
                        response_json TEXT,
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL,
                        expires_at TIMESTAMP WITH TIME ZONE NOT NULL
                    )
                    """);
            stmt.execute("""
                    CREATE TABLE cbdc_journey_outbox (
                        ce_id VARCHAR(64) PRIMARY KEY,
                        topic VARCHAR(128) NOT NULL,
                        ce_type VARCHAR(128) NOT NULL,
                        ce_specversion VARCHAR(16) NOT NULL,
                        ce_source VARCHAR(128) NOT NULL,
                        ce_time TIMESTAMP WITH TIME ZONE NOT NULL,
                        traceparent VARCHAR(64) NOT NULL,
                        mandate_id VARCHAR(128) NOT NULL,
                        payload_json TEXT NOT NULL,
                        delivery_status VARCHAR(16) NOT NULL
                    )
                    """);
            stmt.execute("""
                    INSERT INTO cbdc_ledger_wallets
                    (wallet_id, lfi_code, linked_deposit_account_id, tier, currency,
                     balance_minor, deposit_swept_minor, offline_balance_minor, offline_cap_minor, frozen, freeze_reason, version)
                    VALUES ('wal-existing-mvp1', 'LFI-FAB', 'DEP-1', 'TIER_2', 'AED',
                            12345, 0, 0, 25000, FALSE, NULL, 0)
                    """);
        }

        Flyway flyway = Flyway.configure()
                .dataSource(jdbcUrl, "sa", "")
                .locations("classpath:db/migration")
                .baselineOnMigrate(baselineOnMigrate)
                .baselineVersion(baselineVersion)
                .load();
        var migrateResult = flyway.migrate();

        assertThat(migrateResult.migrationsExecuted).isGreaterThanOrEqualTo(5);

        try (Connection conn = DriverManager.getConnection(jdbcUrl, "sa", "");
             Statement stmt = conn.createStatement()) {
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT balance_minor FROM cbdc_ledger_wallets WHERE wallet_id = 'wal-existing-mvp1'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getLong(1)).isEqualTo(12345L);
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_deposit_accounts")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_kyc_records")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_incoming_transfers")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_p2p_transfers")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_merchant_qr_codes")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_merchant_qr_payments")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_offline_devices")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_offline_vouchers")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_programmable_escrows")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_g2p_disbursements")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_mbridge_fx_quotes")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_mbridge_pvp_settlements")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_tokenised_deposit_accounts")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_tokenised_deposit_transfers")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_tokenised_asset_dvp")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_tourist_wallets")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_privacy_payments")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_interbank_settlements")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_supervisory_reports")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_sharia_screenings")) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM cbdc_sharia_merchant_classifications")) {
                assertThat(rs.next()).isTrue();
            }
        }
    }

    private static boolean resolveEnvBoolean(String raw) {
        return Boolean.parseBoolean(resolveEnvString(raw));
    }

    private static String resolveEnvString(String raw) {
        if (raw.startsWith("${") && raw.endsWith("}") && raw.contains(":")) {
            return raw.substring(raw.indexOf(':') + 1, raw.length() - 1);
        }
        return raw;
    }
}
