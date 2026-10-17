package com.bank.parity.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A recorded event in the neutral shape events.yaml defines: the mapping's name, the aggregate key and the mapped
 * fields (a field the payload lacked is absent). {@code seq} and {@code basis} are kept from the recording.
 */
public record NeutralEvent(String name, String key, Map<String, JsonNode> fields, long seq, String basis) {

    public NeutralEvent {
        fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    /** {@code {"key": ..., "<field>": ...}}, what the comparator and the normaliser see. */
    public ObjectNode asJson() {
        ObjectNode out = JsonNodeFactory.instance.objectNode();
        out.put("key", key);
        fields.forEach(out::set);
        return out;
    }
}
