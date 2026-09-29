package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads the committed Open Finance connector definitions exactly as Kafka Connect receives them.
 *
 * <p>The payment connector exists as the flat local reference JSON and as the JSON block of the
 * provider Helm ConfigMap; the consent connector is a {@code {name, config}} registration document.
 * Tests share this loader so the unit and connector-chain suites assert the same bytes.</p>
 */
public final class ConnectorConfigs {

    /** Value substituted for {@code .Values.global.environment}, the chart default. */
    public static final String HELM_ENVIRONMENT = "production";
    /** The rendering of the chart's default, empty {@code kafkaConnect.connector.quarantineEntries}. */
    public static final String HELM_QUARANTINE_ENTRIES = "\"\"";

    private static final String REPOSITORY_ROOT = "openfinance.repositoryRoot";
    private static final String HELM_BLOCK_MARKER = "  connector.json: |";
    private static final String HELM_BLOCK_INDENT = "    ";
    private static final Map<String, String> HELM_EXPRESSIONS = Map.of(
            "{{ .Values.global.environment }}", HELM_ENVIRONMENT,
            "{{ join \",\" $quarantine | toJson }}", HELM_QUARANTINE_ENTRIES
    );
    private static final Pattern ENV_REFERENCE = Pattern.compile("\\$\\{env:([A-Za-z_][A-Za-z0-9_]*)}");
    // A duplicated key would otherwise silently override an earlier setting.
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    /** The committed connector definitions. */
    public enum Definition {
        PAYMENT_LOCAL("infrastructure/kafka-connect/connectors/open-finance-outbox-postgres.json"),
        CONSENT("services/openfinance-consent-authorization-service/deploy/debezium-connector.json"),
        PAYMENT_HELM("open-finance-context/open-finance-infrastructure/helm/open-finance-provider/templates/connector-config.yaml");

        private final String relativePath;

        Definition(String relativePath) {
            this.relativePath = relativePath;
        }

        public Path path() {
            return repositoryRoot().resolve(relativePath);
        }

        /** Connector configuration with {@code ${env:...}} references left unresolved. */
        public Map<String, String> load() {
            return switch (this) {
                case PAYMENT_LOCAL -> flat(read(path()));
                case CONSENT -> flat(registration(read(path())));
                case PAYMENT_HELM -> flat(renderHelmBlock(read(path())));
            };
        }
    }

    private ConnectorConfigs() {
    }

    /**
     * Resolves {@code ${env:NAME}} references the way the worker's EnvVarConfigProvider does. Every
     * referenced variable must be supplied; other {@code ${...}} text (such as EventRouter's
     * {@code ${routedByValue}}) is left untouched.
     */
    public static Map<String, String> resolve(Map<String, String> config, Map<String, String> environment) {
        Map<String, String> resolved = new LinkedHashMap<>();
        config.forEach((key, value) -> {
            Matcher matcher = ENV_REFERENCE.matcher(value);
            StringBuilder result = new StringBuilder();
            while (matcher.find()) {
                String replacement = environment.get(matcher.group(1));
                if (replacement == null) {
                    throw new IllegalArgumentException("No test value for ${env:" + matcher.group(1) + "} in " + key);
                }
                matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
            }
            matcher.appendTail(result);
            resolved.put(key, result.toString());
        });
        return resolved;
    }

    /** The names of the environment variables {@code config} references through {@code ${env:NAME}}. */
    public static Set<String> environmentReferences(Map<String, String> config) {
        Set<String> names = new TreeSet<>();
        config.values().forEach(value -> {
            Matcher matcher = ENV_REFERENCE.matcher(value);
            while (matcher.find()) {
                names.add(matcher.group(1));
            }
        });
        return names;
    }

    /** The entries under {@code prefix}, with the prefix removed, like {@code originalsWithPrefix}. */
    public static Map<String, Object> withPrefix(Map<String, String> config, String prefix) {
        Map<String, Object> result = new LinkedHashMap<>();
        config.forEach((key, value) -> {
            if (key.startsWith(prefix)) {
                result.put(key.substring(prefix.length()), value);
            }
        });
        return result;
    }

    /** A comma-separated Connect list value, trimmed, without empty entries. */
    public static List<String> list(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(entry -> !entry.isEmpty())
                .toList();
    }

    public static Path repositoryRoot() {
        String root = System.getProperty(REPOSITORY_ROOT);
        if (root == null || root.isBlank()) {
            throw new IllegalStateException("System property " + REPOSITORY_ROOT + " is not set");
        }
        return Path.of(root);
    }

    static String renderHelmBlock(String template) {
        List<String> lines = template.lines().toList();
        int marker = lines.indexOf(HELM_BLOCK_MARKER);
        if (marker < 0) {
            throw new IllegalStateException("Helm template has no '" + HELM_BLOCK_MARKER.trim() + "' block");
        }
        StringBuilder block = new StringBuilder();
        for (String line : lines.subList(marker + 1, lines.size())) {
            if (!line.isEmpty() && !line.startsWith(HELM_BLOCK_INDENT)) {
                break;
            }
            block.append(line.isEmpty() ? line : line.substring(HELM_BLOCK_INDENT.length())).append('\n');
        }
        String rendered = block.toString();
        for (Map.Entry<String, String> expression : HELM_EXPRESSIONS.entrySet()) {
            rendered = rendered.replace(expression.getKey(), expression.getValue());
        }
        if (rendered.contains("{{")) {
            throw new IllegalStateException("Helm connector.json contains an unknown template expression");
        }
        return rendered;
    }

    private static String registration(String document) {
        try {
            JsonNode registration = JSON.readTree(document);
            if (!registration.path("name").isTextual() || !registration.path("config").isObject()) {
                throw new IllegalStateException("Connector registration must be {name, config}");
            }
            return JSON.writeValueAsString(registration.get("config"));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static Map<String, String> flat(String json) {
        try {
            JsonNode config = JSON.readTree(json);
            if (!config.isObject()) {
                throw new IllegalStateException("Connector configuration must be a JSON object");
            }
            Map<String, String> result = new LinkedHashMap<>();
            for (Map.Entry<String, JsonNode> entry : config.properties()) {
                if (!entry.getValue().isTextual()) {
                    throw new IllegalStateException("Connector setting " + entry.getKey() + " must be a JSON string");
                }
                result.put(entry.getKey(), entry.getValue().textValue());
            }
            return result;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
