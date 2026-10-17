package com.bank.parity.json;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.io.IOException;

/**
 * The one JSON reader every side goes through: decimals as BigDecimal with their scale kept, so money compares
 * exactly (ADR-029 section 2.3: 100.00, 100.0 and 100 all differ). Jackson strips trailing BigDecimal zeros by
 * default; that would make 10000.00 and 10000 the same value.
 */
public final class ExactJson {

    public static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
            .build();

    private ExactJson() {
    }

    /** A tree, or a text node when the body is not JSON; null for an empty body. */
    public static JsonNode parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readTree(raw);
        } catch (IOException e) {
            return JsonNodeFactory.instance.textNode(raw);
        }
    }
}
