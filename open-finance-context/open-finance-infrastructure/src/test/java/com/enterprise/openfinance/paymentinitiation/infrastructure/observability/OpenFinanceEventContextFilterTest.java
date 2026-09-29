package com.enterprise.openfinance.paymentinitiation.infrastructure.observability;

import com.enterprise.openfinance.paymentinitiation.infrastructure.security.TenantBinding;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class OpenFinanceEventContextFilterTest {

    private static final String INTERACTION_ID = "0f6c1d2e-3b4a-4c5d-8e9f-a0b1c2d3e4f5";
    private static final String CAUSATION_ID = "87396a5c-3acf-41bf-a82c-c5b01a3f7d15";
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private final ObjectMapper json = new ObjectMapper();
    private final OpenFinanceEventContextFilter filter =
            new OpenFinanceEventContextFilter(new TenantBinding("tenant-a"));

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void shouldExposeValidatedContextDuringRequestAndEchoTheInteractionId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", INTERACTION_ID);
        request.addHeader("X-Causation-ID", CAUSATION_ID);
        request.addHeader("X-Tenant-ID", "tenant-a");
        request.addHeader("traceparent", TRACEPARENT);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Map<String, String>> observed = new AtomicReference<>();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                observed.set(MDC.getCopyOfContextMap()));

        assertThat(observed.get()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "correlationId", INTERACTION_ID,
                "causationId", CAUSATION_ID,
                "tenantId", "tenant-a",
                "traceparent", TRACEPARENT
        ));
        assertThat(response.getHeader("X-FAPI-Interaction-ID")).isEqualTo(INTERACTION_ID);
    }

    @Test
    void shouldNeverPromoteClientSuppliedTenantHeader() throws Exception {
        MockHttpServletRequest asserted = new MockHttpServletRequest();
        asserted.addHeader("X-FAPI-Interaction-ID", INTERACTION_ID);
        asserted.addHeader("X-Tenant-ID", "tenant-a");
        AtomicReference<Map<String, String>> observed = new AtomicReference<>();

        filter.doFilter(asserted, new MockHttpServletResponse(), (servletRequest, servletResponse) ->
                observed.set(MDC.getCopyOfContextMap()));

        assertThat(observed.get()).containsEntry("tenantId", "tenant-a");

        MockHttpServletRequest absent = new MockHttpServletRequest();
        absent.addHeader("X-FAPI-Interaction-ID", INTERACTION_ID);
        filter.doFilter(absent, new MockHttpServletResponse(), (servletRequest, servletResponse) ->
                observed.set(MDC.getCopyOfContextMap()));

        assertThat(observed.get()).containsEntry("tenantId", "tenant-a");
    }

    @Test
    void shouldRejectMismatchedTenantWith403WithoutInvokingChain() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", INTERACTION_ID);
        request.addHeader("X-Tenant-ID", "tenant-evil");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainInvoked = new AtomicBoolean();

        filter.doFilter(request, response, (servletRequest, servletResponse) -> chainInvoked.set(true));

        assertThat(chainInvoked).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith("application/json");
        JsonNode body = json.readTree(response.getContentAsString());
        assertThat(body.path("code").asText()).isEqualTo("FORBIDDEN");
        assertThat(body.path("message").asText()).isEqualTo("Tenant context mismatch");
        assertThat(body.path("interactionId").asText()).isEqualTo(INTERACTION_ID);
        assertThat(body.path("timestamp").isTextual()).isTrue();
        assertThat(response.getContentAsString())
                .doesNotContain("tenant-evil")
                .doesNotContain("tenant-a");
    }

    /** XD-08(6): exact equality with the binding, so empty, blank and padded values are rejected too. */
    @ParameterizedTest
    @ValueSource(strings = {"", "  ", " tenant-a ", "TENANT-A"})
    void shouldRejectATenantValueThatIsNotExactlyTheBinding(String asserted) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", INTERACTION_ID);
        request.addHeader("X-Tenant-ID", asserted);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainInvoked = new AtomicBoolean();

        filter.doFilter(request, response, (servletRequest, servletResponse) -> chainInvoked.set(true));

        assertThat(chainInvoked).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(json.readTree(response.getContentAsString()).path("code").asText()).isEqualTo("FORBIDDEN");
    }

    /** Every present X-Tenant-ID value must match, not only the first one (mirrors the consent service). */
    @Test
    void shouldRejectTenantWhenAnyRepeatedHeaderValueMismatches() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", INTERACTION_ID);
        request.addHeader("X-Tenant-ID", "tenant-a");
        request.addHeader("X-Tenant-ID", "other-lfi");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainInvoked = new AtomicBoolean();

        filter.doFilter(request, response, (servletRequest, servletResponse) -> chainInvoked.set(true));

        assertThat(chainInvoked).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).doesNotContain("other-lfi").doesNotContain("tenant-a");
    }

    @Test
    void shouldAcceptRepeatedTenantValuesThatAllEqualTheBinding() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", INTERACTION_ID);
        request.addHeader("X-Tenant-ID", "tenant-a");
        request.addHeader("X-Tenant-ID", "tenant-a");
        AtomicBoolean chainInvoked = new AtomicBoolean();

        filter.doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) -> chainInvoked.set(true));

        assertThat(chainInvoked).isTrue();
    }

    /** A repeated X-FAPI-Interaction-ID is not one UUID: 400, as in the consent service. */
    @Test
    void shouldRejectRepeatedInteractionIdWith400() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", INTERACTION_ID);
        request.addHeader("X-FAPI-Interaction-ID", CAUSATION_ID);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainInvoked = new AtomicBoolean();

        filter.doFilter(request, response, (servletRequest, servletResponse) -> chainInvoked.set(true));

        assertThat(chainInvoked).isFalse();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(json.readTree(response.getContentAsString()).path("code").asText()).isEqualTo("INVALID_REQUEST");
        String generated = response.getHeader("X-FAPI-Interaction-ID");
        assertThat(generated).isNotIn(INTERACTION_ID, CAUSATION_ID);
        assertThat(UUID.fromString(generated).toString()).isEqualTo(generated);
    }

    @ParameterizedTest
    @ValueSource(strings = {"psu.name@example.com", "ix-payment-initiation", "acct/123", " ", "0F6C1D2E3B4A4C5D8E9FA0B1C2D3E4F5"})
    void shouldRejectMalformedInteractionIdWith400(String malformed) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", malformed);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainInvoked = new AtomicBoolean();

        filter.doFilter(request, response, (servletRequest, servletResponse) -> chainInvoked.set(true));

        assertThat(chainInvoked).isFalse();
        assertThat(response.getStatus()).isEqualTo(400);
        JsonNode body = json.readTree(response.getContentAsString());
        assertThat(body.path("code").asText()).isEqualTo("INVALID_REQUEST");
        String generated = response.getHeader("X-FAPI-Interaction-ID");
        assertThat(UUID.fromString(generated).toString()).isEqualTo(generated);
        assertThat(body.path("interactionId").asText()).isEqualTo(generated);
        if (!malformed.isBlank()) {
            assertThat(response.getContentAsString()).doesNotContain(malformed);
        }
    }

    @Test
    void shouldAcceptUpperCaseUuidInteractionIdsAsRfc4122Allows() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        String upperCase = INTERACTION_ID.toUpperCase();
        request.addHeader("X-FAPI-Interaction-ID", upperCase);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Map<String, String>> observed = new AtomicReference<>();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                observed.set(MDC.getCopyOfContextMap()));

        assertThat(observed.get()).containsEntry("correlationId", upperCase);
        assertThat(response.getHeader("X-FAPI-Interaction-ID")).isEqualTo(upperCase);
    }

    @Test
    void shouldGenerateAndEchoInteractionIdWhenAbsent() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Map<String, String>> observed = new AtomicReference<>();

        filter.doFilter(new MockHttpServletRequest(), response, (servletRequest, servletResponse) ->
                observed.set(MDC.getCopyOfContextMap()));

        String generated = observed.get().get("correlationId");
        assertThat(UUID.fromString(generated).toString()).isEqualTo(generated);
        assertThat(response.getHeader("X-FAPI-Interaction-ID")).isEqualTo(generated);
        assertThat(observed.get()).containsOnlyKeys("correlationId", "tenantId");
    }

    @Test
    void shouldDropNonUuidCausationAndInvalidTraceparent() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", INTERACTION_ID);
        request.addHeader("X-Causation-ID", "psu.name@example.com");
        request.addHeader("traceparent", "not-a-traceparent");
        AtomicReference<Map<String, String>> observed = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) ->
                observed.set(MDC.getCopyOfContextMap()));

        assertThat(observed.get())
                .doesNotContainKeys("causationId", "traceparent")
                .containsEntry("correlationId", INTERACTION_ID);
    }

    @Test
    void shouldRestorePreviousMdc() throws Exception {
        MDC.put("existing", "preserved");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", INTERACTION_ID);
        FilterChain chain = (servletRequest, servletResponse) -> MDC.put("leaked", "value");

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(MDC.getCopyOfContextMap()).containsExactlyEntriesOf(Map.of("existing", "preserved"));

        MockHttpServletRequest rejected = new MockHttpServletRequest();
        rejected.addHeader("X-Tenant-ID", "tenant-evil");
        filter.doFilter(rejected, new MockHttpServletResponse(), chain);

        assertThat(MDC.getCopyOfContextMap()).containsExactlyEntriesOf(Map.of("existing", "preserved"));
    }
}
