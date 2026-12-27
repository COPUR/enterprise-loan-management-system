package com.amanahfi.cbdc.journeys.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Locked acceptance test for enterprise-loan-management-system / cbdc-journeys
 * Golden Principles Additions (RULE-DB-14, RULE-DB-07 addendum, RULE-SEC-10, RULE-SEC-11).
 */
class GoldenPrinciplesAdditionsLockedTest {

    private static final Pattern SESSION_STATE_BAN = Pattern.compile(
            "(?i)\\b(SET\\s+LOCAL\\s+app\\.|LISTEN\\s+[a-z_]|NOTIFY\\s+[a-z_]|pg_advisory_lock\\s*\\()");

    @Test
    void ruleDb14ForceRlsFailClosedPoliciesCompositeKeysAndSetConfigAreEnforced() throws IOException {
        Path root = resolveRepoRoot();
        String cbdcMigrations = concatMatching(
                root.resolve("amanahfi-platform/cbdc-journeys/src/main/resources/db/migration"), ".sql");
        String securitySql = concatMatching(root.resolve("security/database"), ".sql");
        String allSql = cbdcMigrations + "\n" + securitySql;

        assertThat(allSql.toUpperCase(Locale.ROOT))
                .as("RULE-DB-14: migrations/SQL must declare NOSUPERUSER, NOBYPASSRLS, ENABLE and FORCE RLS")
                .contains("NOSUPERUSER")
                .contains("NOBYPASSRLS")
                .contains("ENABLE ROW LEVEL SECURITY")
                .contains("FORCE ROW LEVEL SECURITY");
        assertThat(allSql)
                .as("RULE-DB-14: RLS policies must fail closed via NULLIF(current_setting(...))")
                .contains("NULLIF(current_setting('app.current_tenant', true), '')::uuid");
        assertThat(securitySql.toLowerCase(Locale.ROOT))
                .as("RULE-DB-14: fail-open USING (true) policies in security/database/*.sql must be removed")
                .doesNotContain("using (true)");
        assertThat(cbdcMigrations.toLowerCase(Locale.ROOT))
                .as("RULE-DB-14: composite (tenant_id, ...) primary keys must be declared in CBDC migrations")
                .contains("primary key (tenant_id,");

        String cbdcJava = concatMatching(root.resolve("amanahfi-platform/cbdc-journeys/src/main/java"), ".java");
        assertThat(cbdcJava)
                .as("RULE-DB-14: runtime persistence must call parameterized set_config('app.current_tenant', ...)")
                .contains("set_config('app.current_tenant'");
        assertThat(SESSION_STATE_BAN.matcher(cbdcJava).find())
                .as("RULE-DB-14/DB-07: string-built SET LOCAL, LISTEN/NOTIFY, or session advisory lock forbidden")
                .isFalse();
    }

    @Test
    void ruleDb07AddendumPoolingAndTlsVerifyFullAreEnforced() throws IOException {
        Path root = resolveRepoRoot();
        String cbdcAppYml = readIfPresent(
                root.resolve("amanahfi-platform/cbdc-journeys/src/main/resources/application.yml"));
        String cbdcCompose = readIfPresent(
                root.resolve("amanahfi-platform/cbdc-journeys/docker-compose.cbdc-mvp.yml"));
        String deploy = concatMatching(root.resolve("amanahfi-platform/cbdc-journeys"), ".ini");
        String combined = cbdcAppYml + "\n" + cbdcCompose + "\n" + deploy;

        assertThat(combined)
                .as("RULE-DB-07 addendum: CBDC PostgreSQL config must enforce sslmode=verify-full")
                .contains("verify-full");
        assertThat(combined)
                .as("RULE-DB-07 addendum: PgBouncer pool_mode = transaction must be configured")
                .contains("pool_mode");
        boolean preparedCompat = combined.contains("prepareThreshold=0")
                || combined.contains("max_prepared_statements");
        assertThat(preparedCompat)
                .as("RULE-DB-07 addendum: prepareThreshold=0 or max_prepared_statements required")
                .isTrue();

        String vaultSql = readIfPresent(root.resolve("security/vault/init-vault.sh"))
                + "\n" + readIfPresent(root.resolve("security/vault/vault-config.hcl"));
        assertThat(vaultSql)
                .as("RULE-DB-07 addendum: Vault DB connections must use sslmode=verify-full, not sslmode=require")
                .doesNotContain("sslmode=require");
    }

    @Test
    void ruleSec10ComplianceAuditTrailIsEnabled() throws IOException {
        Path root = resolveRepoRoot();
        String cbdcSqlAndJava = concatMatching(
                root.resolve("amanahfi-platform/cbdc-journeys/src/main/resources/db/migration"), ".sql")
                + "\n" + concatMatching(root.resolve("amanahfi-platform/cbdc-journeys/src/main/java"), ".java");
        String lower = cbdcSqlAndJava.toLowerCase(Locale.ROOT);
        boolean hasComplianceAudit = lower.contains("pgaudit")
                || (lower.contains("compliance") && cbdcSqlAndJava.contains("REQUIRES_NEW"));
        assertThat(hasComplianceAudit)
                .as("RULE-SEC-10: pgAudit extension or REQUIRES_NEW compliance audit hook required")
                .isTrue();
    }

    @Test
    void ruleSec11FailClosedTenantResolutionAndMembershipGuardAreEnforced() throws IOException {
        Path root = resolveRepoRoot();
        String cbdcSecJava = concatMatching(
                root.resolve("amanahfi-platform/cbdc-journeys/src/main/java/"
                        + "com/amanahfi/cbdc/journeys/infrastructure/security"),
                ".java");
        assertThat(cbdcSecJava)
                .as("RULE-SEC-11: CBDC security filter must resolve signed tenant_id claim")
                .contains("tenant_id");
        assertThat(cbdcSecJava)
                .as("RULE-SEC-11: CBDC security filter must verify membership for X-Tenant-Id and reject with 403")
                .contains("X-Tenant-Id")
                .contains("403");
        assertThat(cbdcSecJava)
                .as("RULE-SEC-11: CBDC security filter must clear tenant context in finally")
                .contains("finally");

        String ctxProp = readIfPresent(root.resolve(
                "shared-infrastructure/src/main/java/com/bank/infrastructure/context/"
                        + "BankingContextPropagation.java"));
        assertThat(ctxProp)
                .as("RULE-SEC-11: BankingContextPropagation must verify signed tenant_id claim")
                .contains("tenant_id");
    }

    private static Path resolveRepoRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        Path cursor = cwd;
        for (int i = 0; i < 4 && cursor != null; i++) {
            if (Files.isDirectory(cursor.resolve("amanahfi-platform"))
                    && Files.isDirectory(cursor.resolve("security"))) {
                return cursor;
            }
            cursor = cursor.getParent();
        }
        return cwd;
    }

    private static String readIfPresent(Path path) throws IOException {
        return Files.isRegularFile(path) ? Files.readString(path, StandardCharsets.UTF_8) : "";
    }

    private static String concatMatching(Path dir, String suffix) throws IOException {
        if (!Files.isDirectory(dir)) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (Stream<Path> walk = Files.walk(dir)) {
            List<Path> paths = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(suffix))
                    .sorted()
                    .toList();
            for (Path p : paths) {
                sb.append(Files.readString(p, StandardCharsets.UTF_8)).append('\n');
            }
        }
        return sb.toString();
    }
}
