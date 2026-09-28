package com.enterprise.openfinance.connect.chain;

import com.enterprise.openfinance.connect.ConnectorConfigs;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.connect.header.Header;
import org.apache.kafka.connect.source.SourceRecord;
import org.apache.kafka.connect.storage.Converter;
import org.apache.kafka.connect.storage.HeaderConverter;
import org.apache.kafka.connect.storage.SimpleHeaderConverter;
import org.apache.kafka.connect.transforms.Transformation;
import org.apache.kafka.connect.transforms.predicates.Predicate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Replays a source record through a connector definition the way the Connect 4.3 worker does.
 *
 * <p>Transforms and predicates are instantiated from the names in {@code transforms} and
 * {@code predicates} and configured with their prefixed sub-configuration
 * ({@code ConnectorConfig.transformationStages}). A transform runs when
 * {@code negate XOR predicate.test(record)} ({@code TransformationStage.apply}); the chain stops at
 * the first {@code null}. The surviving record is serialized with the configured header, key and
 * value converters in that order ({@code AbstractWorkerSourceTask.convertTransformedRecord}).</p>
 */
final class ConnectorChain implements AutoCloseable {

    private static final String PREDICATE = "predicate";
    private static final String NEGATE = "negate";

    private final List<Stage> stages;
    private final Map<String, Predicate<SourceRecord>> predicates;
    private final Converter keyConverter;
    private final Converter valueConverter;
    private final HeaderConverter headerConverter;

    private ConnectorChain(
            List<Stage> stages,
            Map<String, Predicate<SourceRecord>> predicates,
            Converter keyConverter,
            Converter valueConverter,
            HeaderConverter headerConverter
    ) {
        this.stages = stages;
        this.predicates = predicates;
        this.keyConverter = keyConverter;
        this.valueConverter = valueConverter;
        this.headerConverter = headerConverter;
    }

    /** Builds the chain from a connector configuration whose provider references are resolved. */
    static ConnectorChain of(Map<String, String> config) {
        Map<String, Predicate<SourceRecord>> predicates = new LinkedHashMap<>();
        for (String alias : ConnectorConfigs.list(config.get("predicates"))) {
            String prefix = "predicates." + alias + ".";
            Predicate<SourceRecord> predicate = instantiate(required(config, prefix + "type"), Predicate.class);
            predicate.configure(ConnectorConfigs.withPrefix(config, prefix));
            predicates.put(alias, predicate);
        }

        List<Stage> stages = new ArrayList<>();
        for (String alias : ConnectorConfigs.list(config.get("transforms"))) {
            String prefix = "transforms." + alias + ".";
            Transformation<SourceRecord> transformation =
                    instantiate(required(config, prefix + "type"), Transformation.class);
            Map<String, Object> transformConfig = ConnectorConfigs.withPrefix(config, prefix);
            Object predicateAlias = transformConfig.remove(PREDICATE);
            Object negate = transformConfig.remove(NEGATE);
            transformation.configure(transformConfig);
            Predicate<SourceRecord> predicate = null;
            if (predicateAlias != null) {
                predicate = predicates.get(predicateAlias.toString());
                if (predicate == null) {
                    throw new IllegalStateException("Transform " + alias + " references unknown predicate " + predicateAlias);
                }
            }
            stages.add(new Stage(alias, transformation, predicate,
                    negate != null && Boolean.parseBoolean(negate.toString())));
        }

        Converter keyConverter = converter(config, "key.converter", true);
        Converter valueConverter = converter(config, "value.converter", false);
        HeaderConverter headerConverter = headerConverter(config);
        return new ConnectorChain(List.copyOf(stages), predicates, keyConverter, valueConverter, headerConverter);
    }

    /** Applies the transformation chain; {@code null} means the record is dropped. */
    SourceRecord transform(SourceRecord record) {
        SourceRecord current = record;
        for (Stage stage : stages) {
            boolean shouldTransform = stage.predicate() == null
                    || (stage.negate() ^ stage.predicate().test(current));
            if (shouldTransform) {
                current = stage.transformation().apply(current);
            }
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    /** Applies the chain and the converters; {@code null} means nothing is produced to Kafka. */
    WireRecord publish(SourceRecord record) {
        SourceRecord transformed = transform(record);
        if (transformed == null) {
            return null;
        }
        String topic = transformed.topic();
        RecordHeaders headers = new RecordHeaders();
        for (Header header : transformed.headers()) {
            headers.add(header.key(),
                    headerConverter.fromConnectHeader(topic, header.key(), header.schema(), header.value()));
        }
        byte[] key = keyConverter.fromConnectData(topic, headers, transformed.keySchema(), transformed.key());
        byte[] value = valueConverter.fromConnectData(topic, headers, transformed.valueSchema(), transformed.value());
        return new WireRecord(topic, key, value, headers);
    }

    @Override
    public void close() throws Exception {
        for (Stage stage : stages) {
            stage.transformation().close();
        }
        for (Predicate<SourceRecord> predicate : predicates.values()) {
            predicate.close();
        }
        keyConverter.close();
        valueConverter.close();
        headerConverter.close();
    }

    private static Converter converter(Map<String, String> config, String property, boolean isKey) {
        Converter converter = instantiate(required(config, property), Converter.class);
        converter.configure(ConnectorConfigs.withPrefix(config, property + "."), isKey);
        return converter;
    }

    private static HeaderConverter headerConverter(Map<String, String> config) {
        // WorkerConfig's default header.converter applies when the connector does not pin one.
        String className = config.getOrDefault("header.converter", SimpleHeaderConverter.class.getName());
        HeaderConverter converter = instantiate(className, HeaderConverter.class);
        Map<String, Object> converterConfig = new HashMap<>(ConnectorConfigs.withPrefix(config, "header.converter."));
        converterConfig.put("converter.type", "header");
        converter.configure(converterConfig);
        return converter;
    }

    private static String required(Map<String, String> config, String key) {
        String value = config.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Connector configuration has no " + key);
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    private static <T> T instantiate(String className, Class<?> type) {
        try {
            Object instance = Class.forName(className.trim()).getDeclaredConstructor().newInstance();
            if (!type.isInstance(instance)) {
                throw new IllegalStateException(className + " is not a " + type.getSimpleName());
            }
            return (T) instance;
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Cannot instantiate " + className, exception);
        }
    }

    private record Stage(
            String alias,
            Transformation<SourceRecord> transformation,
            Predicate<SourceRecord> predicate,
            boolean negate
    ) {
    }

    /** The bytes the worker hands to the Kafka producer. */
    record WireRecord(String topic, byte[] key, byte[] value, Headers headers) {

        String keyText() {
            return key == null ? null : new String(key, StandardCharsets.UTF_8);
        }

        String valueText() {
            return value == null ? null : new String(value, StandardCharsets.UTF_8);
        }

        /** The last header with this name, decoded as UTF-8, or {@code null} when absent. */
        String header(String name) {
            org.apache.kafka.common.header.Header header = headers.lastHeader(name);
            return header == null || header.value() == null
                    ? null
                    : new String(header.value(), StandardCharsets.UTF_8);
        }
    }
}
