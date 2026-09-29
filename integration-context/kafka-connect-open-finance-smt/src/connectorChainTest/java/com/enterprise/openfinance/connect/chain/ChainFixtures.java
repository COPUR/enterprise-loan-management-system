package com.enterprise.openfinance.connect.chain;

import com.enterprise.openfinance.connect.ConnectorConfigs;
import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

/** Synthetic test inputs shared by the connector-chain tests. No value is a real identifier or secret. */
final class ChainFixtures {

    /** At least 16 UTF-8 bytes, as the privacy SMT requires for HASH rules. */
    static final String HASH_SALT = "chain-test-salt-0123456789abcdef";

    /** The test value of both database passwords. */
    static final String DATABASE_PASSWORD = "chain-test-only";

    /** Reads JSON numbers as exact decimals and keeps trailing zeros, like the SMTs. */
    static final ObjectMapper EXACT = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .configure(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES, false)
            .build();

    private static final Map<String, String> ENVIRONMENT = Map.ofEntries(
            Map.entry("OPF_DB_HOST", "postgres.test"),
            Map.entry("OPF_DB_PORT", "5432"),
            Map.entry("OPF_DB_USER", "chain_test"),
            Map.entry("OPF_DB_PASSWORD", DATABASE_PASSWORD),
            Map.entry("OPF_DB_NAME", "openfinance"),
            Map.entry("OPF_DB_SSL_MODE", "verify-full"),
            Map.entry("OPF_DB_SSL_ROOT_CERT", "/etc/opf/ca.crt"),
            Map.entry("OPF_CONSENT_DB_HOST", "postgres.test"),
            Map.entry("OPF_CONSENT_DB_PORT", "5432"),
            Map.entry("OPF_CONSENT_DB_USER", "chain_test"),
            Map.entry("OPF_CONSENT_DB_PASSWORD", DATABASE_PASSWORD),
            Map.entry("OPF_CONSENT_DB_NAME", "consent_authorization"),
            Map.entry("OPF_CONSENT_DB_SSL_MODE", "verify-full"),
            Map.entry("OPF_CONSENT_DB_SSL_ROOT_CERT", "/etc/opf/consent-ca.crt"),
            Map.entry("OPF_PII_HASH_SALT", HASH_SALT)
    );

    private ChainFixtures() {
    }

    /** The committed definition with its {@code ${env:...}} references resolved from test values. */
    static Map<String, String> resolvedConfig(Definition definition) {
        return ConnectorConfigs.resolve(definition.load(), ENVIRONMENT);
    }

    /** A fixture under {@code contracts/events/open-finance/examples}, byte for byte. */
    static String example(String fileName) {
        try {
            return Files.readString(ConnectorConfigs.repositoryRoot()
                    .resolve("contracts/events/open-finance/examples")
                    .resolve(fileName), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    static ObjectNode object(String json) {
        try {
            return (ObjectNode) EXACT.readTree(json);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** Removes {@code field} from a copy of {@code node}. */
    static ObjectNode without(JsonNode node, String field) {
        ObjectNode copy = ((ObjectNode) node).deepCopy();
        copy.remove(field);
        return copy;
    }

    static BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isNumber()) {
            throw new AssertionError(field + " is not a JSON number: " + value);
        }
        return value.decimalValue();
    }
}
