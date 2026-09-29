package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the Flyway catalogue that the provider ships: Flyway owns the schema, so every
 * migration must be packaged, uniquely versioned and contiguous. The obsolete
 * {@code V20260802_01} naming and silently dropped files both fail here.
 */
@Tag("unit")
class OpenFinanceMigrationCatalogTest {

    private static final String LOCATION = "classpath*:db/migration/openfinance/*.sql";
    private static final Pattern FILE_NAME = Pattern.compile("^V(\\d{1,2})__[a-z0-9_]+\\.sql$");

    @Test
    void shouldShipContiguousVersionedMigrations() throws IOException {
        Map<String, Resource> migrations = migrations();

        assertThat(migrations.keySet())
                .isNotEmpty()
                .allSatisfy(name -> assertThat(name).matches(FILE_NAME));

        List<Integer> versions = migrations.keySet().stream()
                .map(OpenFinanceMigrationCatalogTest::version)
                .sorted()
                .toList();
        assertThat(versions)
                .as("Flyway versions must be unique and contiguous from 1")
                .containsExactlyElementsOf(IntStream.rangeClosed(1, versions.size()).boxed().toList());

        Resource v3 = migrations.entrySet().stream()
                .filter(entry -> version(entry.getKey()) == 3)
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);

        assertThat(v3).as("V3 event_dlt_audit migration is packaged").isNotNull();
        assertThat(v3.getContentAsString(StandardCharsets.UTF_8))
                .as("PRIMARY KEY matches the ON CONFLICT target of JdbcDltAuditTrail")
                .contains("CREATE TABLE open_finance.event_dlt_audit")
                .contains("PRIMARY KEY (event_id, consumer_group)")
                .contains("original_topic VARCHAR(249)");
    }

    private static Map<String, Resource> migrations() throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver().getResources(LOCATION);
        return Arrays.stream(resources)
                .collect(Collectors.toMap(Resource::getFilename, Function.identity()));
    }

    private static int version(String fileName) {
        Matcher matcher = FILE_NAME.matcher(fileName);
        assertThat(matcher.matches()).as("migration file name %s", fileName).isTrue();
        return Integer.parseInt(matcher.group(1));
    }
}
