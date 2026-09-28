package com.enterprise.openfinance.connect;

import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariants every committed Open Finance connector definition must hold, because they are part of
 * the published wire contract (HLD 10.1, 12.3).
 */
class ConnectorConfigContractTest {

    private static final String STRING_CONVERTER = "org.apache.kafka.connect.storage.StringConverter";
    private static final String SIMPLE_HEADER_CONVERTER = "org.apache.kafka.connect.storage.SimpleHeaderConverter";

    /**
     * The key is the raw UTF-8 aggregate id, the value is the sanitized contract JSON exactly as the
     * privacy SMT validated it, and headers are plain UTF-8 strings. No converter sub-setting may
     * change the default UTF-8 encoding.
     */
    @ParameterizedTest
    @EnumSource(Definition.class)
    void convertersPinTheWireContract(Definition definition) {
        Map<String, String> config = definition.load();

        assertThat(config)
                .as(definition.name())
                .containsEntry("key.converter", STRING_CONVERTER)
                .containsEntry("value.converter", STRING_CONVERTER)
                .containsEntry("header.converter", SIMPLE_HEADER_CONVERTER)
                .containsEntry("transforms.outbox.table.expand.json.payload", "false");
        assertThat(config.keySet())
                .as("%s converter sub-settings", definition.name())
                .noneMatch(key -> key.startsWith("key.converter.")
                        || key.startsWith("value.converter.")
                        || key.startsWith("header.converter."));
    }
}
