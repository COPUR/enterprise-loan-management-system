package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class OpenFinanceJsonTest {

    @Test
    void shouldRoundTripDecimalLiteralsExactly() throws Exception {
        String json = "{\"a\":100.10,\"b\":123456789012345.6789,\"c\":0.0001,\"d\":{\"e\":[5.00]}}";

        JsonNode tree = OpenFinanceJson.EXACT.readTree(json);

        assertThat(OpenFinanceJson.EXACT.writeValueAsString(tree)).isEqualTo(json);
        assertThat(tree.get("a").decimalValue().equals(new BigDecimal("100.10"))).isTrue();
        assertThat(tree.get("b").decimalValue().equals(new BigDecimal("123456789012345.6789"))).isTrue();
    }

    @Test
    void shouldWriteExactDecimalNodesInPlainNotation() throws Exception {
        JsonNode tree = OpenFinanceJson.EXACT.readTree("{\"a\":1E+3,\"b\":1.0E-7}");

        assertThat(OpenFinanceJson.EXACT.writeValueAsString(tree)).isEqualTo("{\"a\":1000,\"b\":0.00000010}");
        assertThat(OpenFinanceJson.EXACT.writeValueAsString(
                OpenFinanceJson.EXACT.getNodeFactory().numberNode(new BigDecimal("100.10"))))
                .isEqualTo("100.10");
    }
}
