package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.core.StreamWriteFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

/**
 * JSON mapping shared by both Open Finance SMTs.
 *
 * <p>Decimal literals stay exact end to end: floating-point literals are read as
 * {@link java.math.BigDecimal}, tree nodes keep trailing zeros, and decimals are written in
 * plain notation. A PostgreSQL {@code NUMERIC} value such as {@code 100.10} is therefore never
 * rewritten through binary floating point.</p>
 */
final class OpenFinanceJson {

    static final ObjectMapper EXACT = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .configure(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES, false)
            .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
            .build();

    private OpenFinanceJson() {
    }
}
