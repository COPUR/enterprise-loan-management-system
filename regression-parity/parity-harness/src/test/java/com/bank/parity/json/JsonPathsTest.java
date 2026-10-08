package com.bank.parity.json;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class JsonPathsTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsNestedFieldsAndArrayElements() throws Exception {
        var node = mapper.readTree("{\"loan\":{\"id\":\"L1\",\"installments\":[{\"amount\":10},{\"amount\":20}]}}");

        assertThat(JsonPaths.read(node, "$.loan.id")).map(n -> n.asText()).contains("L1");
        assertThat(JsonPaths.read(node, "$.loan.installments[1].amount")).map(n -> n.asInt()).contains(20);
        assertThat(JsonPaths.read(node, "$.loan.missing")).isEqualTo(Optional.empty());
        assertThat(JsonPaths.read(node, "$.loan.installments[5].amount")).isEmpty();
    }

    @Test
    void rootPathReturnsWholeDocument() throws Exception {
        var node = mapper.readTree("[1,2]");

        assertThat(JsonPaths.read(node, "$")).contains(node);
    }
}
