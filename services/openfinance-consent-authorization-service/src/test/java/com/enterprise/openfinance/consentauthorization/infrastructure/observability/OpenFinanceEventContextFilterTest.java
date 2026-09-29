package com.enterprise.openfinance.consentauthorization.infrastructure.observability;

import com.enterprise.openfinance.consentauthorization.infrastructure.config.TenancyProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class OpenFinanceEventContextFilterTest {

    private static final String TENANT = "TEST-LFI";
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private final ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();
    private final OpenFinanceEventContextFilter filter =
            new OpenFinanceEventContextFilter(new TenancyProperties(TENANT), objectMapper);
    private final AtomicReference<Map<String, String>> mdcInChain = new AtomicReference<>();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void copiesValidInteractionIdToMdcAndEchoesHeader() throws Exception {
        String interactionId = UUID.randomUUID().toString();
        MockHttpServletRequest request = request("/open-finance/v1/consents");
        request.addHeader("X-FAPI-Interaction-ID", interactionId);

        filter.doFilter(request, response, (req, res) -> mdcInChain.set(MDC.getCopyOfContextMap()));

        assertThat(mdcInChain.get())
                .containsEntry(EventContextKeys.CORRELATION_ID, interactionId)
                .containsEntry(EventContextKeys.TENANT_ID, TENANT);
        assertThat(response.getHeader("X-FAPI-Interaction-ID")).isEqualTo(interactionId);
    }

    @Test
    void generatesUuidWhenInteractionIdMissing() throws Exception {
        filter.doFilter(request("/open-finance/v1/consents"), response,
                (req, res) -> mdcInChain.set(MDC.getCopyOfContextMap()));

        String generated = mdcInChain.get().get(EventContextKeys.CORRELATION_ID);
        assertThat(UUID.fromString(generated).toString()).isEqualTo(generated);
        assertThat(response.getHeader("X-FAPI-Interaction-ID")).isEqualTo(generated);
        assertThat(mdcInChain.get()).containsEntry(EventContextKeys.TENANT_ID, TENANT);
    }

    @Test
    void rejectsMalformedInteractionIdWith400() throws Exception {
        for (String malformed : new String[]{"not-a-uuid", "", "customer@example.com", "1-1-1-1-1"}) {
            MockHttpServletResponse rejected = new MockHttpServletResponse();
            MockHttpServletRequest request = request("/open-finance/v1/consents");
            request.addHeader("X-FAPI-Interaction-ID", malformed);

            filter.doFilter(request, rejected, (req, res) -> mdcInChain.set(Map.of("invoked", "true")));

            assertThat(mdcInChain.get()).as("chain must not run for %s", malformed).isNull();
            assertThat(rejected.getStatus()).isEqualTo(400);
            JsonNode body = objectMapper.readTree(rejected.getContentAsString());
            assertThat(body.path("code").asString()).isEqualTo("INVALID_REQUEST");
            assertThat(rejected.getContentAsString()).doesNotContain("customer@example.com");
            String generated = rejected.getHeader("X-FAPI-Interaction-ID");
            assertThat(UUID.fromString(generated).toString()).isEqualTo(generated);
            assertThat(body.path("interactionId").asString()).isEqualTo(generated);
        }
    }

    @Test
    void rejectsMalformedInteractionIdOnOAuthPathWithOAuthError() throws Exception {
        MockHttpServletRequest request = request("/oauth2/token");
        request.addHeader("X-FAPI-Interaction-ID", "not-a-uuid");

        filter.doFilter(request, response, (req, res) -> mdcInChain.set(Map.of("invoked", "true")));

        assertThat(mdcInChain.get()).isNull();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(objectMapper.readTree(response.getContentAsString()).path("error").asString())
                .isEqualTo("invalid_request");
    }

    @Test
    void keepsUuidCausationIdAndW3cTraceparent() throws Exception {
        String causationId = UUID.randomUUID().toString();
        MockHttpServletRequest request = request("/open-finance/v1/consents");
        request.addHeader("X-Causation-ID", causationId);
        request.addHeader("traceparent", TRACEPARENT);

        filter.doFilter(request, response, (req, res) -> mdcInChain.set(MDC.getCopyOfContextMap()));

        assertThat(mdcInChain.get())
                .containsEntry(EventContextKeys.CAUSATION_ID, causationId)
                .containsEntry(EventContextKeys.TRACEPARENT, TRACEPARENT);
    }

    @Test
    void dropsEmailShapedCausationId() throws Exception {
        MockHttpServletRequest request = request("/open-finance/v1/consents");
        request.addHeader("X-Causation-ID", "customer@example.com");

        filter.doFilter(request, response, (req, res) -> mdcInChain.set(MDC.getCopyOfContextMap()));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(mdcInChain.get()).doesNotContainKey(EventContextKeys.CAUSATION_ID);
    }

    @Test
    void dropsInvalidTraceparent() throws Exception {
        MockHttpServletRequest request = request("/open-finance/v1/consents");
        request.addHeader("traceparent", "00-4BF92F3577B34DA6A3CE929D0E0E4736-00f067aa0ba902b7-01");

        filter.doFilter(request, response, (req, res) -> mdcInChain.set(MDC.getCopyOfContextMap()));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(mdcInChain.get()).doesNotContainKey(EventContextKeys.TRACEPARENT);
    }

    @Test
    void acceptsMatchingTenantHeader() throws Exception {
        MockHttpServletRequest request = request("/open-finance/v1/consents");
        request.addHeader("X-Tenant-ID", TENANT);

        filter.doFilter(request, response, (req, res) -> mdcInChain.set(MDC.getCopyOfContextMap()));

        assertThat(mdcInChain.get()).containsEntry(EventContextKeys.TENANT_ID, TENANT);
    }

    @Test
    void rejectsMismatchedTenantWith403WithoutInvokingChain() throws Exception {
        MockHttpServletRequest request = request("/open-finance/v1/consents");
        request.addHeader("X-Tenant-ID", "OTHER-LFI");

        filter.doFilter(request, response, (req, res) -> mdcInChain.set(Map.of("invoked", "true")));

        assertThat(mdcInChain.get()).isNull();
        assertThat(response.getStatus()).isEqualTo(403);
        JsonNode body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.path("code").asString()).isEqualTo("FORBIDDEN");
        assertThat(body.path("message").asString()).isEqualTo("Tenant context mismatch");
        assertThat(response.getContentAsString()).doesNotContain("OTHER-LFI").doesNotContain(TENANT);
    }

    @Test
    void rejectsTenantWhenAnyRepeatedHeaderValueMismatches() throws Exception {
        MockHttpServletRequest request = request("/open-finance/v1/consents");
        request.addHeader("X-Tenant-ID", TENANT);
        request.addHeader("X-Tenant-ID", "OTHER-LFI");

        filter.doFilter(request, response, (req, res) -> mdcInChain.set(Map.of("invoked", "true")));

        assertThat(mdcInChain.get()).isNull();
        assertThat(response.getStatus()).isEqualTo(403);
    }

    @Test
    void rejectsMismatchedTenantOnOAuthPathWithAccessDenied() throws Exception {
        MockHttpServletRequest request = request("/oauth2/authorize");
        request.addHeader("X-Tenant-ID", "OTHER-LFI");

        filter.doFilter(request, response, (req, res) -> mdcInChain.set(Map.of("invoked", "true")));

        assertThat(mdcInChain.get()).isNull();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(objectMapper.readTree(response.getContentAsString()).path("error").asString())
                .isEqualTo("access_denied");
    }

    @Test
    void restoresPreviousMdcAfterRequest() throws Exception {
        MDC.put("unrelated", "kept");
        MDC.put(EventContextKeys.CAUSATION_ID, "stale-causation");
        Map<String, String> before = new HashMap<>(MDC.getCopyOfContextMap());

        filter.doFilter(request("/open-finance/v1/consents"), response,
                (req, res) -> mdcInChain.set(MDC.getCopyOfContextMap()));

        assertThat(mdcInChain.get())
                .as("stale context from the worker thread must not reach the request")
                .doesNotContainKey(EventContextKeys.CAUSATION_ID)
                .containsEntry("unrelated", "kept");
        assertThat(MDC.getCopyOfContextMap()).isEqualTo(before);
    }

    @Test
    void clearsRequestContextWhenNoPreviousMdcExisted() throws Exception {
        MDC.clear();

        filter.doFilter(request("/open-finance/v1/consents"), response, (req, res) -> { });

        Map<String, String> after = MDC.getCopyOfContextMap();
        assertThat(after == null || after.isEmpty()).isTrue();
    }

    private static MockHttpServletRequest request(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setServletPath(path);
        return request;
    }
}
