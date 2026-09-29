package com.enterprise.openfinance.paymentinitiation.infrastructure.integration;

import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventContextFilter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("integration")
@SpringBootTest(
        classes = PaymentApiIntegrationTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "spring.autoconfigure.exclude=org.springframework.boot.actuate.autoconfigure.security.servlet.ManagementWebSecurityAutoConfiguration",
                "spring.data.jpa.repositories.enabled=false",
                "open-finance.persistence.mode=memory"
        }
)
class PaymentApiIntegrationTest {

    private static final String INTERACTION_ID = "0f6c1d2e-3b4a-4c5d-8e9f-a0b1c2d3e4f5";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private OpenFinanceEventContextFilter eventContextFilter;

    private MockMvc mockMvc;

    /**
     * Registers only the event-context filter: the provider has no FAPI SecurityFilterChain yet,
     * so the API test through the real security chain belongs to the Wave 0 security story.
     */
    @BeforeEach
    void registerEventContextFilter() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(eventContextFilter)
                .build();
    }

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldCreatePaymentHappyPath() throws Exception {
        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-001")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-OF-Idempotency", "MISS"))
                .andExpect(header().string("Cache-Control", Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.Data.ConsentId").value("CONS-001"))
                .andExpect(jsonPath("$.Data.Status").value("AcceptedSettlementInProcess"))
                .andExpect(jsonPath("$.Meta.IdempotencyReplay").value(false));
    }

    @Test
    void shouldReturnIdempotencyReplayForSameKeyAndPayload() throws Exception {
        MockHttpServletRequestBuilder request = withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-REPLAY")
                .contentType("application/json")
                .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null));

        MvcResult first = mockMvc.perform(request)
                .andExpect(status().isCreated())
                .andExpect(header().string("X-OF-Idempotency", "MISS"))
                .andReturn();

        MvcResult second = mockMvc.perform(request)
                .andExpect(status().isCreated())
                .andExpect(header().string("X-OF-Idempotency", "HIT"))
                .andExpect(jsonPath("$.Meta.IdempotencyReplay").value(true))
                .andReturn();

        String firstPaymentId = paymentId(first.getResponse().getContentAsString());
        String secondPaymentId = paymentId(second.getResponse().getContentAsString());
        org.assertj.core.api.Assertions.assertThat(secondPaymentId).isEqualTo(firstPaymentId);
    }

    @Test
    void shouldReturnConflictWhenIdempotencyKeyReusedWithDifferentPayload() throws Exception {
        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-CONFLICT")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isCreated());

        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-CONFLICT")
                        .contentType("application/json")
                        .content(payload("101.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void shouldReturnUnprocessableWhenFundsAreInsufficient() throws Exception {
        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-INSUFFICIENT")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-LOW-001", "Vendor LLC", null)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"))
                .andExpect(jsonPath("$.message").value("Insufficient funds"));
    }

    @Test
    void shouldCreatePendingForFutureDatedPayment() throws Exception {
        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-FUTURE")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", LocalDate.now().plusDays(2).toString())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.Data.Status").value("Pending"));
    }

    @Test
    void shouldCreateRejectedForRiskSanctionsName() throws Exception {
        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-RISK")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "TEST_SANCTION_LIST", null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.Data.Status").value("Rejected"));
    }

    @Test
    void shouldGetPaymentStatusById() throws Exception {
        MvcResult createResult = mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-GET")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isCreated())
                .andReturn();

        String paymentId = paymentId(createResult.getResponse().getContentAsString());

        mockMvc.perform(withBaseHeaders(get("/open-finance/v1/payments/{paymentId}", paymentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.Data.PaymentId").value(paymentId))
                .andExpect(jsonPath("$.Data.Status").value("AcceptedSettlementInProcess"));
    }

    @Test
    void shouldRejectMismatchedTenantBeforeAnyStateMutation() throws Exception {
        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-TENANT")
                        .header("X-Tenant-ID", "other")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("Tenant context mismatch"))
                .andExpect(content().string(Matchers.not(Matchers.containsString("other"))));

        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-TENANT")
                        .header("X-Tenant-ID", "default", "other")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-TENANT")
                        .header("X-Tenant-ID", "")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-TENANT")
                        .header("X-Tenant-ID", "default")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-OF-Idempotency", "MISS"));
    }

    @Test
    void shouldRejectEmailShapedInteractionIdBeforeAnyUseCaseCall() throws Exception {
        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-INTERACTION", "psu.name@example.com")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(content().string(Matchers.not(Matchers.containsString("psu.name"))));

        mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-INTERACTION")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-OF-Idempotency", "MISS"));
    }

    @Test
    void shouldEchoTheInteractionIdExactlyOnce() throws Exception {
        MvcResult result = mockMvc.perform(withPaymentHeaders(post("/open-finance/v1/payments"), "IDEMP-ECHO")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isCreated())
                .andReturn();

        org.assertj.core.api.Assertions.assertThat(result.getResponse().getHeaders("X-FAPI-Interaction-ID"))
                .containsExactly(INTERACTION_ID);
    }

    @Test
    void shouldRejectInvalidSignature() throws Exception {
        mockMvc.perform(withBaseHeaders(post("/open-finance/v1/payments"))
                        .header("X-Idempotency-Key", "IDEMP-SIGN")
                        .header("x-jws-signature", "invalid-signature")
                        .contentType("application/json")
                        .content(payload("100.00", "ACC-DEBTOR-001", "Vendor LLC", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Signature Invalid"));
    }

    private MockHttpServletRequestBuilder withPaymentHeaders(MockHttpServletRequestBuilder builder, String idempotencyKey) {
        return withPaymentHeaders(builder, idempotencyKey, INTERACTION_ID);
    }

    private MockHttpServletRequestBuilder withPaymentHeaders(
            MockHttpServletRequestBuilder builder,
            String idempotencyKey,
            String interactionId
    ) {
        return withBaseHeaders(builder, interactionId)
                .header("X-Idempotency-Key", idempotencyKey)
                .header("x-jws-signature", "detached-signature");
    }

    private MockHttpServletRequestBuilder withBaseHeaders(MockHttpServletRequestBuilder builder) {
        return withBaseHeaders(builder, INTERACTION_ID);
    }

    private MockHttpServletRequestBuilder withBaseHeaders(MockHttpServletRequestBuilder builder, String interactionId) {
        return builder
                .header("Authorization", "DPoP integration-token")
                .header("DPoP", "proof-jwt")
                .header("X-FAPI-Interaction-ID", interactionId)
                .header("x-fapi-financial-id", "TPP-INTEGRATION")
                .accept("application/json");
    }

    private String paymentId(String body) throws Exception {
        JsonNode root = objectMapper.readTree(body);
        return root.path("Data").path("PaymentId").asText();
    }

    private static String payload(String amount, String debtorAccountId, String creditorName, String requestedExecutionDate) {
        String requestedDateEntry = requestedExecutionDate == null
                ? ""
                : "\"RequestedExecutionDate\":\"" + requestedExecutionDate + "\",";
        return """
                {
                  "Data": {
                    "ConsentId": "CONS-001",
                    "Initiation": {
                      "InstructionIdentification": "INSTR-001",
                      "EndToEndIdentification": "E2E-001",
                      %s
                      "InstructedAmount": { "Amount": "%s", "Currency": "AED" },
                      "DebtorAccountId": "%s",
                      "CreditorName": "%s",
                      "CreditorAccount": {
                        "SchemeName": "IBAN",
                        "Identification": "AE120001000000123456789"
                      }
                    }
                  }
                }
                """.formatted(requestedDateEntry, amount, debtorAccountId, creditorName);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            SecurityAutoConfiguration.class,
            OAuth2ResourceServerAutoConfiguration.class,
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            DataJpaRepositoriesAutoConfiguration.class,
            FlywayAutoConfiguration.class,
            MongoAutoConfiguration.class,
            DataMongoAutoConfiguration.class,
            DataRedisAutoConfiguration.class,
            DataRedisRepositoriesAutoConfiguration.class
    })
    @ComponentScan(basePackages = {
            "com.enterprise.openfinance.paymentinitiation.application",
            "com.enterprise.openfinance.paymentinitiation.infrastructure"
    }, excludeFilters = @ComponentScan.Filter(
            type = FilterType.ANNOTATION,
            classes = SpringBootConfiguration.class
    ))
    static class TestApplication {
    }
}
