package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.apache.kafka.common.config.AbstractConfig;
import org.apache.kafka.common.config.ConfigDef;
import org.apache.kafka.common.config.ConfigException;
import org.apache.kafka.common.config.types.Password;
import org.apache.kafka.connect.connector.ConnectRecord;
import org.apache.kafka.connect.data.Date;
import org.apache.kafka.connect.data.Decimal;
import org.apache.kafka.connect.data.Field;
import org.apache.kafka.connect.data.Schema;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.data.Time;
import org.apache.kafka.connect.data.Timestamp;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.header.Header;
import org.apache.kafka.connect.transforms.Transformation;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fail-closed PII enforcement for Open Finance provider records.
 *
 * <p>Policy rule syntax is {@code CLASSIFICATION|ACTION|path}, where action is
 * {@code MASK} or {@code HASH}. Paths support {@code *} for one segment and
 * {@code **} for zero or more segments, for example
 * {@code RESTRICTED|HASH|customers.*.nationalIdentityNumber}.</p>
 *
 * <p>Every violation throws {@link DataException} ending with {@code [eventId=..., lsn=...]}, taken
 * from the EventRouter {@code id} header when it is a canonical UUID and from the numeric
 * source-offset LSN; payload values are never included (HLD 11.5).</p>
 */
public final class OpenFinancePiiMasking<R extends ConnectRecord<R>>
        implements Transformation<R> {

    static final String CLASSIFICATION_HEADER = "classification.header";
    static final String ALLOWED_CLASSIFICATIONS = "allowed.classifications";
    static final String POLICY_RULES = "policy.rules";
    static final String CONTRACT_SCHEMA = "contract.schema";
    static final String CONTRACT_SCHEMA_RESOURCE = "contract.schema.resource";
    static final String MASK_REPLACEMENT = "mask.replacement";
    static final String HASH_SALT = "hash.salt";

    private static final String DEFAULT_CLASSIFICATION_HEADER = "dataClassification";
    private static final String EVENT_ID_HEADER = "id";
    private static final String DEFAULT_MASK = "[REDACTED]";
    private static final String HASH_PREFIX = "sha256:";
    private static final int MINIMUM_SALT_BYTES = 16;
    private static final JsonNodeFactory NODES = OpenFinanceJson.EXACT.getNodeFactory();
    private static final SchemaRegistry SCHEMA_REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    private static final ConfigDef CONFIG_DEF = new ConfigDef()
            .define(CLASSIFICATION_HEADER, ConfigDef.Type.STRING, DEFAULT_CLASSIFICATION_HEADER,
                    ConfigDef.Importance.HIGH, "Connect header containing the data classification")
            .define(ALLOWED_CLASSIFICATIONS, ConfigDef.Type.LIST, ConfigDef.NO_DEFAULT_VALUE,
                    ConfigDef.Importance.HIGH, "Classifications approved for publication")
            .define(POLICY_RULES, ConfigDef.Type.LIST, ConfigDef.NO_DEFAULT_VALUE,
                    ConfigDef.Importance.HIGH, "CLASSIFICATION|MASK|path or CLASSIFICATION|HASH|path rules")
            .define(CONTRACT_SCHEMA, ConfigDef.Type.STRING, "",
                    ConfigDef.Importance.HIGH, "Inline Draft 2020-12 JSON Schema contract")
            .define(CONTRACT_SCHEMA_RESOURCE, ConfigDef.Type.STRING, "",
                    ConfigDef.Importance.HIGH, "Classpath JSON Schema contract resource")
            .define(MASK_REPLACEMENT, ConfigDef.Type.STRING, DEFAULT_MASK,
                    ConfigDef.Importance.MEDIUM, "Replacement for masked values")
            .define(HASH_SALT, ConfigDef.Type.PASSWORD, "",
                    ConfigDef.Importance.HIGH, "Secret salt supplied through a ConfigProvider");

    private volatile RuntimePolicy runtimePolicy = RuntimePolicy.unconfigured();

    @Override
    public void configure(Map<String, ?> configs) {
        AbstractConfig config = new AbstractConfig(CONFIG_DEF, configs, false);
        String headerName = requireNonBlank(config.getString(CLASSIFICATION_HEADER), CLASSIFICATION_HEADER);
        Set<String> classifications = classifications(config.getList(ALLOWED_CLASSIFICATIONS));
        Map<String, List<PolicyRule>> rules = rules(config.getList(POLICY_RULES), classifications);
        String mask = requireNonBlank(config.getString(MASK_REPLACEMENT), MASK_REPLACEMENT);
        byte[] salt = salt(config.getPassword(HASH_SALT), rules);
        com.networknt.schema.Schema contract = contractSchema(
                config.getString(CONTRACT_SCHEMA), config.getString(CONTRACT_SCHEMA_RESOURCE));
        RuntimePolicy previous = runtimePolicy;
        runtimePolicy = new RuntimePolicy(headerName, classifications, rules, mask, salt, contract, true);
        previous.clearSalt();
    }

    @Override
    public R apply(R record) {
        try {
            return enforce(record);
        } catch (DataException exception) {
            Header eventId = record.headers().lastWithName(EVENT_ID_HEADER);
            throw RecordDiagnostics.withContext(exception,
                    eventId == null ? null : RecordDiagnostics.eventId(eventId.value()),
                    RecordDiagnostics.sourceOffsetLsn(record));
        }
    }

    private R enforce(R record) {
        if (record.value() == null) {
            return record;
        }

        RuntimePolicy policy = runtimePolicy;
        if (!policy.configured()) {
            throw new DataException("OpenFinancePiiMasking is not configured");
        }

        String classification = classification(record, policy);
        JsonNode payload = payload(record.value());
        if (!(payload instanceof ObjectNode objectPayload)) {
            throw new DataException("Open Finance payload must be a JSON object");
        }

        validateContract(policy.contract(), objectPayload);
        ObjectNode sanitized = objectPayload.deepCopy();
        sanitize(sanitized, new ArrayList<>(), policy.rules().getOrDefault(classification, List.of()), policy);
        validateContract(policy.contract(), sanitized);

        Object transformedValue = rebuild(record.value(), sanitized);
        return record.newRecord(
                record.topic(),
                record.kafkaPartition(),
                record.keySchema(),
                record.key(),
                record.valueSchema(),
                transformedValue,
                record.timestamp()
        );
    }

    @Override
    public ConfigDef config() {
        return CONFIG_DEF;
    }

    @Override
    public void close() {
        RuntimePolicy previous = runtimePolicy;
        runtimePolicy = RuntimePolicy.unconfigured();
        previous.clearSalt();
    }

    private static String classification(ConnectRecord<?> record, RuntimePolicy policy) {
        Header header = record.headers().lastWithName(policy.headerName());
        if (header == null || !(header.value() instanceof String value) || value.isBlank()) {
            throw new DataException("Required data-classification header is missing");
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!policy.classifications().contains(normalized)) {
            throw new DataException("Data classification is not approved: " + normalized);
        }
        return normalized;
    }

    private static JsonNode payload(Object value) {
        try {
            if (value instanceof String json) {
                return OpenFinanceJson.EXACT.readTree(json);
            }
            if (value instanceof byte[] json) {
                return OpenFinanceJson.EXACT.readTree(json);
            }
            if (value instanceof Struct struct) {
                return structNode(struct);
            }
            if (value instanceof Map<?, ?> || value instanceof List<?> || value instanceof JsonNode) {
                return OpenFinanceJson.EXACT.valueToTree(value);
            }
        } catch (IOException | IllegalArgumentException exception) {
            throw new DataException("Open Finance payload is not valid JSON");
        }
        throw new DataException("Unsupported Open Finance JSON payload representation");
    }

    private static JsonNode structNode(Struct struct) {
        ObjectNode object = NODES.objectNode();
        for (Field field : struct.schema().fields()) {
            object.set(field.name(), connectNode(struct.get(field), field.schema()));
        }
        return object;
    }

    /**
     * Projects a Connect value the way {@code JsonConverter} with {@code schemas.enable=false} and
     * {@code decimal.format=NUMERIC} would write it, so the contract validates the published shape.
     */
    private static JsonNode connectNode(Object value, Schema schema) {
        if (value == null) {
            return NODES.nullNode();
        }
        String logicalName = schema == null ? null : schema.name();
        if (Decimal.LOGICAL_NAME.equals(logicalName)) {
            return NODES.numberNode((BigDecimal) value);
        }
        if (Date.LOGICAL_NAME.equals(logicalName)) {
            return NODES.numberNode(Date.fromLogical(schema, (java.util.Date) value));
        }
        if (Time.LOGICAL_NAME.equals(logicalName)) {
            return NODES.numberNode(Time.fromLogical(schema, (java.util.Date) value));
        }
        if (Timestamp.LOGICAL_NAME.equals(logicalName)) {
            return NODES.numberNode(Timestamp.fromLogical(schema, (java.util.Date) value));
        }
        if (value instanceof Struct struct) {
            return structNode(struct);
        }
        if (value instanceof Map<?, ?> map) {
            Schema valueSchema = schema == null ? null : schema.valueSchema();
            ObjectNode object = NODES.objectNode();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) {
                    throw new DataException("JSON object keys must be strings");
                }
                object.set(key, connectNode(entry.getValue(), valueSchema));
            }
            return object;
        }
        if (value instanceof Iterable<?> iterable) {
            Schema valueSchema = schema == null ? null : schema.valueSchema();
            ArrayNode array = NODES.arrayNode();
            iterable.forEach(item -> array.add(connectNode(item, valueSchema)));
            return array;
        }
        if (value instanceof byte[] bytes) {
            return NODES.binaryNode(bytes);
        }
        if (value instanceof ByteBuffer buffer) {
            ByteBuffer view = buffer.duplicate();
            byte[] bytes = new byte[view.remaining()];
            view.get(bytes);
            return NODES.binaryNode(bytes);
        }
        return OpenFinanceJson.EXACT.valueToTree(value);
    }

    private static void sanitize(
            JsonNode node,
            List<String> path,
            List<PolicyRule> rules,
            RuntimePolicy policy
    ) {
        if (node instanceof ObjectNode object) {
            List<String> names = new ArrayList<>();
            object.fieldNames().forEachRemaining(names::add);
            for (String name : names) {
                path.add(name);
                Action action = action(path, rules);
                JsonNode value = object.get(name);
                if (action == null) {
                    sanitize(value, path, rules, policy);
                } else {
                    if (value == null || !value.isTextual()) {
                        throw new DataException("PII policy requires a textual value at " + displayPath(path));
                    }
                    object.put(name, action == Action.MASK
                            ? policy.maskReplacement()
                            : saltedHash(value.textValue(), policy.salt()));
                }
                path.remove(path.size() - 1);
            }
        } else if (node instanceof ArrayNode array) {
            path.add("*");
            array.forEach(item -> sanitize(item, path, rules, policy));
            path.remove(path.size() - 1);
        }
    }

    private static Action action(List<String> path, List<PolicyRule> rules) {
        Action selected = null;
        for (PolicyRule rule : rules) {
            if (rule.path().matches(path)) {
                if (selected != null && selected != rule.action()) {
                    throw new DataException("Conflicting PII policy at " + displayPath(path));
                }
                selected = rule.action();
            }
        }
        return selected;
    }

    private static void validateContract(com.networknt.schema.Schema schema, JsonNode payload) {
        List<Error> errors = schema.validate(payload, context -> context.executionConfig(
                configuration -> configuration.formatAssertionsEnabled(true)));
        if (!errors.isEmpty()) {
            Error first = errors.get(0);
            throw new DataException("Open Finance schema contract violation at "
                    + first.getInstanceLocation() + " (keyword=" + first.getKeyword() + ")");
        }
    }

    private static Object rebuild(Object original, JsonNode sanitized) {
        try {
            if (original instanceof String) {
                return OpenFinanceJson.EXACT.writeValueAsString(sanitized);
            }
            if (original instanceof byte[]) {
                return OpenFinanceJson.EXACT.writeValueAsBytes(sanitized);
            }
        } catch (JsonProcessingException exception) {
            throw new DataException("Unable to serialize sanitized Open Finance payload");
        }
        if (original instanceof JsonNode) {
            return sanitized;
        }
        return overlay(original, sanitized);
    }

    /**
     * Rebuilds a Struct, Map or List payload by overlaying the sanitized text values onto the
     * original structure. Sanitizing only replaces textual values with textual values, so every
     * other leaf keeps its original object (BigDecimal, java.util.Date, byte[], Double) exactly.
     */
    static Object overlay(Object original, JsonNode sanitized) {
        return overlay(original, sanitized, new ArrayList<>());
    }

    private static Object overlay(Object original, JsonNode sanitized, List<String> path) {
        if (original == null) {
            return null;
        }
        if (original instanceof Struct struct) {
            ObjectNode object = objectAt(sanitized, path);
            Struct result = new Struct(struct.schema());
            for (Field field : struct.schema().fields()) {
                path.add(field.name());
                result.put(field, overlay(struct.get(field), object.get(field.name()), path));
                path.remove(path.size() - 1);
            }
            return result;
        }
        if (original instanceof Map<?, ?> map) {
            ObjectNode object = objectAt(sanitized, path);
            Map<Object, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) {
                    throw new DataException("JSON object keys must be strings");
                }
                path.add(key);
                result.put(key, overlay(entry.getValue(), object.get(key), path));
                path.remove(path.size() - 1);
            }
            return result;
        }
        if (original instanceof List<?> list) {
            if (!(sanitized instanceof ArrayNode array) || array.size() != list.size()) {
                throw shapeDrift(path);
            }
            List<Object> result = new ArrayList<>(list.size());
            path.add("*");
            for (int index = 0; index < list.size(); index++) {
                result.add(overlay(list.get(index), array.get(index), path));
            }
            path.remove(path.size() - 1);
            return result;
        }
        if (original instanceof String) {
            if (sanitized == null || !sanitized.isTextual()) {
                throw shapeDrift(path);
            }
            return sanitized.textValue();
        }
        // Any other leaf whose projection is text or a container could carry a sanitized value
        // that the original object cannot hold; returning the original would publish it unmasked.
        if (sanitized == null || sanitized.isTextual() || sanitized.isContainerNode()) {
            throw shapeDrift(path);
        }
        return original;
    }

    private static ObjectNode objectAt(JsonNode sanitized, List<String> path) {
        if (!(sanitized instanceof ObjectNode object)) {
            throw shapeDrift(path);
        }
        return object;
    }

    private static DataException shapeDrift(List<String> path) {
        return new DataException("Sanitized value no longer matches the source shape at " + displayPath(path));
    }

    private static String saltedHash(String value, byte[] salt) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt);
            digest.update((byte) 0);
            String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC).trim();
            return HASH_PREFIX + HexFormat.of().formatHex(
                    digest.digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new DataException("SHA-256 is unavailable");
        }
    }

    private static Set<String> classifications(List<String> configured) {
        Set<String> result = new HashSet<>();
        for (String value : configured) {
            if (value != null && !value.isBlank()) {
                result.add(value.trim().toUpperCase(Locale.ROOT));
            }
        }
        if (result.isEmpty()) {
            throw new ConfigException(ALLOWED_CLASSIFICATIONS, configured, "at least one value is required");
        }
        return Set.copyOf(result);
    }

    private static Map<String, List<PolicyRule>> rules(
            List<String> configured,
            Set<String> classifications
    ) {
        Map<String, List<PolicyRule>> result = new HashMap<>();
        for (String value : configured) {
            String[] parts = value == null ? new String[0] : value.split("\\|", -1);
            if (parts.length != 3) {
                throw new ConfigException(POLICY_RULES, value, "expected CLASSIFICATION|ACTION|path");
            }
            String classification = parts[0].trim().toUpperCase(Locale.ROOT);
            if (!classifications.contains(classification)) {
                throw new ConfigException(POLICY_RULES, value, "classification is not allowed");
            }
            Action action;
            try {
                action = Action.valueOf(parts[1].trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new ConfigException(POLICY_RULES, value, "action must be MASK or HASH");
            }
            PathPattern path = PathPattern.parse(parts[2]);
            result.computeIfAbsent(classification, ignored -> new ArrayList<>())
                    .add(new PolicyRule(action, path));
        }
        Map<String, List<PolicyRule>> immutable = new HashMap<>();
        result.forEach((key, value) -> immutable.put(key, List.copyOf(value)));
        return Map.copyOf(immutable);
    }

    private static byte[] salt(Password password, Map<String, List<PolicyRule>> rules) {
        boolean hashingConfigured = rules.values().stream()
                .flatMap(List::stream)
                .anyMatch(rule -> rule.action() == Action.HASH);
        String value = password == null ? "" : password.value();
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (hashingConfigured && bytes.length < MINIMUM_SALT_BYTES) {
            throw new ConfigException(HASH_SALT, "[hidden]", "must contain at least 16 UTF-8 bytes");
        }
        return bytes;
    }

    private static com.networknt.schema.Schema contractSchema(String inline, String resource) {
        boolean hasInline = inline != null && !inline.isBlank();
        boolean hasResource = resource != null && !resource.isBlank();
        if (hasInline == hasResource) {
            throw new ConfigException("Exactly one of contract.schema or contract.schema.resource is required");
        }
        try {
            if (hasInline) {
                return SCHEMA_REGISTRY.getSchema(inline, InputFormat.JSON);
            }
            String location = resource.trim();
            try (InputStream input = OpenFinancePiiMasking.class.getClassLoader().getResourceAsStream(location)) {
                if (input == null) {
                    throw new ConfigException(CONTRACT_SCHEMA_RESOURCE, location, "resource was not found");
                }
                return SCHEMA_REGISTRY.getSchema(input, InputFormat.JSON);
            }
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof ConfigException configException) {
                throw configException;
            }
            throw new ConfigException("Unable to load the Open Finance schema contract");
        }
    }

    private static String requireNonBlank(String value, String key) {
        if (value == null || value.isBlank()) {
            throw new ConfigException(key, value, "must not be blank");
        }
        return value.trim();
    }

    private static String displayPath(List<String> path) {
        return path.isEmpty() ? "$" : String.join(".", path);
    }

    private enum Action {
        MASK,
        HASH
    }

    private record PolicyRule(Action action, PathPattern path) {
    }

    private record PathPattern(List<String> segments) {

        static PathPattern parse(String configured) {
            if (configured == null || configured.isBlank()) {
                throw new ConfigException(POLICY_RULES, configured, "path must not be blank");
            }
            List<String> segments = List.of(configured.trim().split("\\.", -1));
            if (segments.stream().anyMatch(segment -> segment.isBlank()
                    || !(segment.equals("*") || segment.equals("**")
                    || segment.matches("[A-Za-z0-9_-]+")))) {
                throw new ConfigException(POLICY_RULES, configured, "path contains an invalid segment");
            }
            return new PathPattern(segments);
        }

        boolean matches(List<String> actual) {
            return matches(0, 0, actual);
        }

        private boolean matches(int patternIndex, int actualIndex, List<String> actual) {
            if (patternIndex == segments.size()) {
                return actualIndex == actual.size();
            }
            String segment = segments.get(patternIndex);
            if (segment.equals("**")) {
                return matches(patternIndex + 1, actualIndex, actual)
                        || (actualIndex < actual.size() && matches(patternIndex, actualIndex + 1, actual));
            }
            return actualIndex < actual.size()
                    && (segment.equals("*") || segment.equals(actual.get(actualIndex)))
                    && matches(patternIndex + 1, actualIndex + 1, actual);
        }
    }

    private record RuntimePolicy(
            String headerName,
            Set<String> classifications,
            Map<String, List<PolicyRule>> rules,
            String maskReplacement,
            byte[] salt,
            com.networknt.schema.Schema contract,
            boolean configured
    ) {
        static RuntimePolicy unconfigured() {
            return new RuntimePolicy("", Set.of(), Map.of(), DEFAULT_MASK, new byte[0], null, false);
        }

        void clearSalt() {
            Arrays.fill(salt, (byte) 0);
        }
    }
}
