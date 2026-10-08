package com.bank.parity.scenario;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemplatesTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void wholeValuePlaceholderKeepsCapturedType() throws Exception {
        JsonNode template = mapper.readTree("{\"customerId\":\"${customerId}\",\"amount\":\"${amount}\"}");
        Map<String, JsonNode> vars = Map.of(
                "customerId", mapper.readTree("42"),
                "amount", mapper.readTree("1000.50"));

        JsonNode rendered = Templates.render(template, vars);

        assertThat(rendered).isEqualTo(mapper.readTree("{\"customerId\":42,\"amount\":1000.50}"));
    }

    @Test
    void embeddedPlaceholderIsInterpolatedAsText() throws Exception {
        JsonNode template = mapper.readTree("{\"ref\":\"REF-${runId}-1\"}");

        JsonNode rendered = Templates.render(template, Map.of("runId", mapper.readTree("\"abc\"")));

        assertThat(rendered.get("ref").asText()).isEqualTo("REF-abc-1");
    }

    @Test
    void rendersPathTemplates() throws Exception {
        String path = Templates.renderText("/api/v1/loans/${loanId}/payments",
                Map.of("loanId", mapper.readTree("\"L-1\"")));

        assertThat(path).isEqualTo("/api/v1/loans/L-1/payments");
    }

    @Test
    void unknownPlaceholderFailsLoudly() {
        assertThatThrownBy(() -> Templates.renderText("/x/${nope}", Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nope");
    }
}
