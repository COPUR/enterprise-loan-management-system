package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.common.config.AbstractConfig;
import org.apache.kafka.common.config.ConfigDef;
import org.apache.kafka.connect.connector.ConnectRecord;
import org.apache.kafka.connect.data.Field;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.transforms.Transformation;

import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Validates an Open Finance outbox contract and sanitizes its JSON payload before
 * Debezium's EventRouter serializes the record to Kafka.
 */
public final class OpenFinanceContractPiiTransform<R extends ConnectRecord<R>>
        implements Transformation<R> {

    static final String ALLOWED_CONTRACTS = "allowed.contracts";
    static final String REQUIRED_FIELDS = "required.fields";
    static final String MASKED_FIELDS = "masked.fields";
    static final String EXCLUDED_FIELDS = "excluded.fields";
    static final String FIELD_RENAMES = "field.renames";
    static final String MASK_REPLACEMENT = "mask.replacement";

    private static final ConfigDef CONFIG_DEF = new ConfigDef()
            .define(ALLOWED_CONTRACTS, ConfigDef.Type.LIST, ConfigDef.NO_DEFAULT_VALUE,
                    ConfigDef.Importance.HIGH, "Allowed contract-name:version pairs")
            .define(REQUIRED_FIELDS, ConfigDef.Type.LIST, "",
                    ConfigDef.Importance.HIGH, "Required top-level public contract fields")
            .define(MASKED_FIELDS, ConfigDef.Type.LIST, "",
                    ConfigDef.Importance.HIGH, "Field names to mask recursively")
            .define(EXCLUDED_FIELDS, ConfigDef.Type.LIST, "",
                    ConfigDef.Importance.HIGH, "Field names to remove recursively")
            .define(FIELD_RENAMES, ConfigDef.Type.LIST, "",
                    ConfigDef.Importance.HIGH, "Field rename mappings in internal:external form")
            .define(MASK_REPLACEMENT, ConfigDef.Type.STRING, "[REDACTED]",
                    ConfigDef.Importance.MEDIUM, "Replacement value for masked fields");

    private final ObjectMapper objectMapper = new ObjectMapper();

    private Set<String> allowedContracts = Set.of();
    private Set<String> requiredFields = Set.of();
    private Set<String> maskedFields = Set.of();
    private Set<String> excludedFields = Set.of();
    private Map<String, String> fieldRenames = Map.of();
    private String maskReplacement = "[REDACTED]";

    @Override
    public void configure(Map<String, ?> configs) {
        AbstractConfig config = new AbstractConfig(CONFIG_DEF, configs);
        allowedContracts = immutableSet(config.getList(ALLOWED_CONTRACTS));
        requiredFields = immutableSet(config.getList(REQUIRED_FIELDS));
        maskedFields = immutableSet(config.getList(MASKED_FIELDS));
        excludedFields = immutableSet(config.getList(EXCLUDED_FIELDS));
        fieldRenames = renameMap(config.getList(FIELD_RENAMES));
        maskReplacement = config.getString(MASK_REPLACEMENT);
    }

    @Override
    public R apply(R record) {
        if (record.value() == null) {
            return record;
        }
        if (!(record.value() instanceof Struct envelope)) {
            throw new DataException("Open Finance ACL requires a schema-based Debezium record");
        }

        Object afterValue = value(envelope, "after");
        if (afterValue == null) {
            return record;
        }
        if (!(afterValue instanceof Struct after)) {
            throw new DataException("Open Finance ACL requires a Debezium after struct");
        }

        String contractName = requiredText(after, "contract_name");
        String contractVersion = requiredText(after, "contract_version");
        String contractKey = contractName + ":" + contractVersion;
        if (!allowedContracts.contains(contractKey)) {
            throw new DataException("Contract is not allowed: " + contractKey);
        }

        String payloadText = requiredText(after, "payload");
        ObjectNode payload = parseObject(payloadText);
        sanitize(payload);
        validateRequiredFields(payload, contractKey);

        Struct sanitizedAfter = copyWithReplacement(after, "payload", write(payload));
        Struct sanitizedEnvelope = copyWithReplacement(envelope, "after", sanitizedAfter);
        return record.newRecord(
                record.topic(),
                record.kafkaPartition(),
                record.keySchema(),
                record.key(),
                record.valueSchema(),
                sanitizedEnvelope,
                record.timestamp(),
                record.headers()
        );
    }

    @Override
    public ConfigDef config() {
        return CONFIG_DEF;
    }

    @Override
    public void close() {
        allowedContracts = Set.of();
        requiredFields = Set.of();
        maskedFields = Set.of();
        excludedFields = Set.of();
        fieldRenames = Map.of();
    }

    private void validateRequiredFields(ObjectNode payload, String contractKey) {
        for (String field : requiredFields) {
            if (!payload.hasNonNull(field)) {
                throw new DataException("Contract " + contractKey + " is missing required field: " + field);
            }
        }
    }

    private void sanitize(JsonNode node) {
        if (node instanceof ObjectNode object) {
            Set<String> fieldNames = new HashSet<>();
            object.fieldNames().forEachRemaining(fieldNames::add);
            for (String fieldName : fieldNames) {
                if (excludedFields.contains(fieldName)) {
                    object.remove(fieldName);
                } else if (maskedFields.contains(fieldName)) {
                    object.put(fieldName, maskReplacement);
                } else {
                    sanitize(object.get(fieldName));
                }
                String externalName = fieldRenames.get(fieldName);
                if (externalName != null && object.has(fieldName)) {
                    object.set(externalName, object.remove(fieldName));
                }
            }
        } else if (node instanceof ArrayNode array) {
            array.forEach(this::sanitize);
        }
    }

    private ObjectNode parseObject(String payload) {
        try {
            JsonNode parsed = objectMapper.readTree(payload);
            if (parsed instanceof ObjectNode object) {
                return object;
            }
            throw new DataException("Open Finance event payload must be a JSON object");
        } catch (JsonProcessingException exception) {
            throw new DataException("Open Finance event payload is not valid JSON", exception);
        }
    }

    private String write(ObjectNode payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new DataException("Unable to serialize sanitized Open Finance payload", exception);
        }
    }

    private static Object value(Struct struct, String fieldName) {
        Field field = struct.schema().field(fieldName);
        return field == null ? null : struct.get(field);
    }

    private static String requiredText(Struct struct, String fieldName) {
        Object fieldValue = value(struct, fieldName);
        if (!(fieldValue instanceof String text) || text.isBlank()) {
            throw new DataException("Required outbox field is missing: " + fieldName);
        }
        return text;
    }

    private static Struct copyWithReplacement(Struct source, String fieldName, Object replacement) {
        Struct copy = new Struct(source.schema());
        for (Field field : source.schema().fields()) {
            copy.put(field, field.name().equals(fieldName) ? replacement : source.get(field));
        }
        return copy;
    }

    private static Set<String> immutableSet(Iterable<String> values) {
        Set<String> normalized = new HashSet<>();
        values.forEach(value -> {
            if (value != null && !value.isBlank()) {
                normalized.add(value.trim());
            }
        });
        return Set.copyOf(normalized);
    }

    private static Map<String, String> renameMap(Iterable<String> values) {
        Map<String, String> renames = new HashMap<>();
        values.forEach(value -> {
            if (value == null || value.isBlank()) {
                return;
            }
            String[] mapping = value.split(":", 2);
            if (mapping.length != 2 || mapping[0].isBlank() || mapping[1].isBlank()) {
                throw new DataException("Invalid field rename mapping: " + value);
            }
            renames.put(mapping[0].trim(), mapping[1].trim());
        });
        return Map.copyOf(renames);
    }
}
