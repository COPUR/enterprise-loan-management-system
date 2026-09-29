package com.enterprise.openfinance.connect.chain;

import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import io.debezium.config.Configuration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Replays the committed definitions through the masking Debezium applies before it logs a task
 * configuration. Debezium 3.6.0.Final BaseSourceTask.start logs Configuration.withMaskedPasswords()
 * of the resolved task settings at INFO, and its OpenLineage emitter uses the same masked map, so a
 * secret that survives this masking reaches the log pipeline (HLD 11.3, 11.5, 18.3; UAE-C10).
 */
class TaskConfigurationLogMaskingChainTest {

    private static final String MASK = "********";

    /**
     * custom.sanitize.pattern replaces Debezium's default pattern, so the committed pattern extends the
     * default of the pinned Debezium version instead of dropping any of its terms.
     */
    @ParameterizedTest
    @EnumSource(Definition.class)
    void sanitizePatternKeepsEveryDebeziumDefaultTerm(Definition definition) {
        assertThat(definition.load().get(Configuration.CUSTOM_SANITIZE_PATTERN_KEY))
                .as("%s %s", definition.name(), Configuration.CUSTOM_SANITIZE_PATTERN_KEY)
                .startsWith(Configuration.PASSWORD_PATTERN.pattern() + "|");
    }

    @ParameterizedTest
    @EnumSource(Definition.class)
    void loggedTaskConfigurationCarriesNoResolvedSecret(Definition definition) {
        Map<String, String> resolved = ChainFixtures.resolvedConfig(definition);
        assertThat(resolved)
                .as("%s resolved settings", definition.name())
                .containsEntry("transforms.privacy.hash.salt", ChainFixtures.HASH_SALT)
                .containsEntry("database.password", ChainFixtures.DATABASE_PASSWORD);

        Map<String, String> logged = Configuration.from(resolved).withMaskedPasswords().asMap();

        assertThat(logged)
                .as("%s logged settings", definition.name())
                .containsEntry("transforms.privacy.hash.salt", MASK)
                .containsEntry("database.password", MASK);
        assertThat(logged)
                .as("%s logged settings carrying a secret", definition.name())
                .allSatisfy((key, value) -> assertThat(value)
                        .as(key)
                        .doesNotContain(ChainFixtures.HASH_SALT)
                        .doesNotContain(ChainFixtures.DATABASE_PASSWORD));
    }
}
