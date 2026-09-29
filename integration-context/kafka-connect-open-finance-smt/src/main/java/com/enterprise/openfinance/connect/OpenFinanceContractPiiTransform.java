package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.common.MetricName;
import org.apache.kafka.common.config.AbstractConfig;
import org.apache.kafka.common.config.ConfigDef;
import org.apache.kafka.common.config.ConfigException;
import org.apache.kafka.common.metrics.Measurable;
import org.apache.kafka.common.metrics.Monitorable;
import org.apache.kafka.common.metrics.PluginMetrics;
import org.apache.kafka.connect.connector.ConnectRecord;
import org.apache.kafka.connect.data.Field;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.transforms.Transformation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Validates an Open Finance outbox contract and sanitizes its JSON payload before
 * Debezium's EventRouter serializes the record to Kafka.
 *
 * <p>Every violation throws {@link DataException}, and with {@code errors.tolerance=none} the task
 * stops before anything unsafe is published (HLD 11.2). The message ends with the record's
 * {@code [eventId=..., lsn=...]} so the row can be triaged without logging the payload.</p>
 *
 * <p>{@code quarantine.entries} is the only way past a poison row (XD-07). Each entry
 * {@code <eventId>|<lsn>|<approvalRef>} drops exactly the outbox record with that event id at that
 * replication LSN, logs the ids and counts the drop; the row itself stays in PostgreSQL for
 * investigation and reconciliation (HLD 6.2, 7.2, 21.4). The corrective fact is a new outbox event
 * inserted through the producer's normal path, never an update or delete of the quarantined row.
 * Rules:</p>
 * <ul>
 *   <li>Committed connector definitions keep the list empty. An environment may set entries only
 *   after the Connect REST lockdown (D-02) is deployed and with four-eyes approval recorded in the
 *   audit trail (HLD 3 principle 10, 14.2). The SMT cannot verify the approval reference, because a
 *   per-record remote policy lookup is forbidden (HLD 11.4).</li>
 *   <li>A resnapshot re-emits rows at new LSNs, so an entry stops matching and the task fails closed
 *   again.</li>
 *   <li>Connect does not commit the offset of a dropped record by itself. Keep the entry until the
 *   connector's committed offset LSN is beyond it, then remove it in a reviewed change.</li>
 * </ul>
 */
public final class OpenFinanceContractPiiTransform<R extends ConnectRecord<R>>
        implements Transformation<R>, Monitorable {

    static final String ALLOWED_CONTRACTS = "allowed.contracts";
    static final String REQUIRED_FIELDS = "required.fields";
    static final String MASKED_FIELDS = "masked.fields";
    static final String EXCLUDED_FIELDS = "excluded.fields";
    static final String FIELD_RENAMES = "field.renames";
    static final String MASK_REPLACEMENT = "mask.replacement";
    static final String QUARANTINE_ENTRIES = "quarantine.entries";
    static final String QUARANTINED_RECORDS_METRIC = "quarantined-records-total";
    static final String CONTRACT_TAG = "contract";
    /** The contract tag value for a quarantined row whose contract is not allow-listed. */
    static final String UNAPPROVED_CONTRACT = "unapproved";
    static final int MAX_QUARANTINE_ENTRIES = 50;

    private static final Logger LOGGER = LoggerFactory.getLogger(OpenFinanceContractPiiTransform.class);
    private static final Pattern LSN = Pattern.compile("[1-9][0-9]{0,18}");
    // 3-64 characters and no spaces or '@', so a reference cannot carry a name or an e-mail address.
    private static final Pattern APPROVAL_REFERENCE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{2,63}");
    private static final ConfigDef.Validator QUARANTINE_VALIDATOR = ConfigDef.LambdaValidator.with(
            (name, value) -> parseQuarantine(value),
            () -> "at most " + MAX_QUARANTINE_ENTRIES + " distinct <eventId>|<lsn>|<approvalRef> entries");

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
                    ConfigDef.Importance.MEDIUM, "Replacement value for masked fields")
            .define(QUARANTINE_ENTRIES, ConfigDef.Type.LIST, "", QUARANTINE_VALIDATOR,
                    ConfigDef.Importance.HIGH, "Approved poison rows to drop, as eventId|lsn|approvalRef entries");

    private Set<String> allowedContracts = Set.of();
    private Set<String> requiredFields = Set.of();
    private Set<String> maskedFields = Set.of();
    private Set<String> excludedFields = Set.of();
    private Map<String, String> fieldRenames = Map.of();
    private String maskReplacement = "[REDACTED]";
    private Map<QuarantineKey, String> quarantine = Map.of();
    private final Map<String, AtomicLong> quarantinedRecords = new ConcurrentHashMap<>();
    private volatile PluginMetrics pluginMetrics;

    @Override
    public void configure(Map<String, ?> configs) {
        AbstractConfig config = new AbstractConfig(CONFIG_DEF, configs);
        allowedContracts = immutableSet(config.getList(ALLOWED_CONTRACTS));
        requiredFields = immutableSet(config.getList(REQUIRED_FIELDS));
        maskedFields = immutableSet(config.getList(MASKED_FIELDS));
        excludedFields = immutableSet(config.getList(EXCLUDED_FIELDS));
        fieldRenames = renameMap(config.getList(FIELD_RENAMES));
        maskReplacement = config.getString(MASK_REPLACEMENT);
        quarantine = parseQuarantine(config.getList(QUARANTINE_ENTRIES));
    }

    /**
     * Registers one quarantine counter per allow-listed contract, plus {@value #UNAPPROVED_CONTRACT}.
     * Connect adds its connector, task and transformation tags; the SMT adds only the contract.
     *
     * <p>The resulting JMX name, {@code kafka.connect:type=plugins,connector=..,task=..,transformation=..,contract=..}
     * (JMX quotes a contract label that contains {@code :}), is what the canonical Connect JMX rules
     * and the quarantine alert match (HLD 21.1, 21.3). QuarantineMetricJmxExportRuntimeTest pins it
     * on the real Connect image; changing a tag breaks the export.</p>
     */
    @Override
    public void withPluginMetrics(PluginMetrics metrics) {
        pluginMetrics = metrics;
        allowedContracts.forEach(this::quarantineCounter);
        quarantineCounter(UNAPPROVED_CONTRACT);
    }

    @Override
    public R apply(R record) {
        try {
            return enforce(record);
        } catch (DataException exception) {
            throw RecordDiagnostics.withContext(exception, eventId(record), lsn(record));
        }
    }

    private R enforce(R record) {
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
        if (quarantined(record, after)) {
            return null;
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
        quarantine = Map.of();
        pluginMetrics = null;
        quarantinedRecords.clear();
    }

    private boolean quarantined(R record, Struct after) {
        if (quarantine.isEmpty()) {
            return false;
        }
        String eventId = RecordDiagnostics.eventId(value(after, "id"));
        Long lsn = lsn(record);
        String approval = eventId == null || lsn == null ? null : quarantine.get(new QuarantineKey(eventId, lsn));
        if (approval == null) {
            return false;
        }
        String contract = value(after, "contract_name") + ":" + value(after, "contract_version");
        String contractLabel = allowedContracts.contains(contract) ? contract : UNAPPROVED_CONTRACT;
        quarantineCounter(contractLabel).incrementAndGet();
        LOGGER.warn("Open Finance outbox event quarantined by approved policy: eventId={}, lsn={}, contract={}, approval={}",
                eventId, lsn, contractLabel, approval);
        return true;
    }

    private AtomicLong quarantineCounter(String contractLabel) {
        return quarantinedRecords.computeIfAbsent(contractLabel, label -> {
            AtomicLong counter = new AtomicLong();
            PluginMetrics metrics = pluginMetrics;
            if (metrics != null) {
                LinkedHashMap<String, String> tags = new LinkedHashMap<>();
                tags.put(CONTRACT_TAG, label);
                MetricName name = metrics.metricName(QUARANTINED_RECORDS_METRIC,
                        "Open Finance outbox records dropped by an approved quarantine entry", tags);
                metrics.addMetric(name, (Measurable) (config, now) -> counter.get());
            }
            return counter;
        });
    }

    /** The outbox event id ({@code after.id}) when it is a canonical UUID. */
    private static String eventId(ConnectRecord<?> record) {
        if (record.value() instanceof Struct envelope && value(envelope, "after") instanceof Struct after) {
            return RecordDiagnostics.eventId(value(after, "id"));
        }
        return null;
    }

    /** The envelope's {@code source.lsn}, falling back to the task's source-offset LSN. */
    private static Long lsn(ConnectRecord<?> record) {
        if (record.value() instanceof Struct envelope && value(envelope, "source") instanceof Struct source) {
            Long lsn = RecordDiagnostics.lsn(value(source, "lsn"));
            if (lsn != null) {
                return lsn;
            }
        }
        return RecordDiagnostics.sourceOffsetLsn(record);
    }

    /**
     * Parses and validates the entries. Errors name the entry position, never its content, so an
     * invalid reference cannot leak into the REST response or the worker log.
     */
    private static Map<QuarantineKey, String> parseQuarantine(Object value) {
        if (!(value instanceof List<?> entries)) {
            throw new ConfigException(QUARANTINE_ENTRIES, "[not a list]", "must be a list of entries");
        }
        if (entries.size() > MAX_QUARANTINE_ENTRIES) {
            throw new ConfigException(QUARANTINE_ENTRIES, "[" + entries.size() + " entries]",
                    "at most " + MAX_QUARANTINE_ENTRIES + " entries are allowed");
        }
        Map<QuarantineKey, String> result = new HashMap<>();
        for (int index = 0; index < entries.size(); index++) {
            String position = "[entry " + (index + 1) + "]";
            String[] parts = String.valueOf(entries.get(index)).split("\\|", -1);
            if (parts.length != 3) {
                throw new ConfigException(QUARANTINE_ENTRIES, position, "expected <eventId>|<lsn>|<approvalRef>");
            }
            String eventId = RecordDiagnostics.eventId(parts[0]);
            if (eventId == null) {
                throw new ConfigException(QUARANTINE_ENTRIES, position, "event id must be a canonical UUID");
            }
            long lsn = parseLsn(parts[1], position);
            if (!APPROVAL_REFERENCE.matcher(parts[2]).matches()) {
                throw new ConfigException(QUARANTINE_ENTRIES, position,
                        "approval reference must be 3-64 characters from [A-Za-z0-9._:-], starting alphanumeric");
            }
            if (result.putIfAbsent(new QuarantineKey(eventId, lsn), parts[2]) != null) {
                throw new ConfigException(QUARANTINE_ENTRIES, position, "duplicates an earlier (eventId, lsn) pair");
            }
        }
        return Map.copyOf(result);
    }

    private static long parseLsn(String text, String position) {
        try {
            if (LSN.matcher(text).matches()) {
                return Long.parseLong(text);
            }
        } catch (NumberFormatException exception) {
            // More than Long.MAX_VALUE; reported below.
        }
        throw new ConfigException(QUARANTINE_ENTRIES, position,
                "lsn must be a decimal integer from 1 to " + Long.MAX_VALUE);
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
            JsonNode parsed = OpenFinanceJson.EXACT.readTree(payload);
            if (parsed instanceof ObjectNode object) {
                return object;
            }
            throw new DataException("Open Finance event payload must be a JSON object");
        } catch (JsonProcessingException exception) {
            // Not chained: Jackson's message quotes the offending token, which is payload (HLD 11.5).
            throw new DataException("Open Finance event payload is not valid JSON");
        }
    }

    private String write(ObjectNode payload) {
        try {
            return OpenFinanceJson.EXACT.writeValueAsString(payload);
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

    private record QuarantineKey(String eventId, long lsn) {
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
