package com.bank.payment.infrastructure.contract;

import com.bank.payment.application.PaymentProcessingService;
import com.bank.payment.application.dto.CreatePaymentRequest;
import com.bank.payment.application.dto.PaymentResponse;
import com.bank.payment.domain.PaymentType;
import com.bank.payment.infrastructure.web.PaymentApiExceptionHandler;
import com.bank.payment.infrastructure.web.PaymentController;
import com.bank.payment.infrastructure.web.PaymentFapiSecurityFilter;
import com.bank.payment.infrastructure.web.PaymentSecurityConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("contract")
@SpringBootTest(
        classes = HighRiskPaymentContractTest.PaymentContractApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "spring.main.allow-bean-definition-overriding=true"
        }
)
class HighRiskPaymentContractTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private PaymentProcessingService paymentService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        reset(paymentService);
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void shouldHonorHighRiskPaymentLifecycleResponseContractsAndIoBudget() throws Exception {
        when(paymentService.processPayment(any(CreatePaymentRequest.class)))
                .thenReturn(sampleResponse("PAY-CONTRACT-01", "PENDING", null));
        when(paymentService.confirmPayment("PAY-CONTRACT-01"))
                .thenReturn(sampleResponse("PAY-CONTRACT-01", "COMPLETED", LocalDateTime.parse("2026-12-14T10:05:00")));
        when(paymentService.refundPayment("PAY-CONTRACT-01"))
                .thenReturn(sampleResponse("PAY-CONTRACT-01", "REFUNDED", LocalDateTime.parse("2026-12-14T10:05:00")));

        String createPayload = """
                {
                  "customerId": "CUST-PAY-01",
                  "fromAccountId": "ACC-SRC-01",
                  "toAccountId": "ACC-DST-01",
                  "amount": 500.00,
                  "currency": "AED",
                  "paymentType": "TRANSFER",
                  "description": "High-risk payment contract verification"
                }
                """;

        mockMvc.perform(post("/api/v1/payments")
                        .with(user("customer-01").roles("CUSTOMER"))
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", "fapi-pay-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentId").value("PAY-CONTRACT-01"))
                .andExpect(jsonPath("$.customerId").value("CUST-PAY-01"))
                .andExpect(jsonPath("$.fromAccountId").value("ACC-SRC-01"))
                .andExpect(jsonPath("$.toAccountId").value("ACC-DST-01"))
                .andExpect(jsonPath("$.amount").value(500.00))
                .andExpect(jsonPath("$.fee").value(0.00))
                .andExpect(jsonPath("$.totalAmount").value(500.00))
                .andExpect(jsonPath("$.currency").value("AED"))
                .andExpect(jsonPath("$.paymentType").value("TRANSFER"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.createdAt").isString())
                .andExpect(jsonPath("$.lastModifiedAt").isString());

        mockMvc.perform(post("/api/v1/payments/{paymentId}/confirm", "PAY-CONTRACT-01")
                        .with(user("banker-01").roles("BANKER"))
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", "fapi-pay-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value("PAY-CONTRACT-01"))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.completedAt").isString())
                .andExpect(jsonPath("$.lastModifiedAt").isString());

        mockMvc.perform(post("/api/v1/payments/{paymentId}/refund", "PAY-CONTRACT-01")
                        .with(user("banker-01").roles("BANKER"))
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", "fapi-pay-03"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value("PAY-CONTRACT-01"))
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.lastModifiedAt").isString());

        // Layer 1 I/O budget: 1 service call per endpoint invocation
        verify(paymentService, times(1)).processPayment(any(CreatePaymentRequest.class));
        verify(paymentService, times(1)).confirmPayment("PAY-CONTRACT-01");
        verify(paymentService, times(1)).refundPayment("PAY-CONTRACT-01");
        verifyNoMoreInteractions(paymentService);
    }

    @Test
    void shouldEnforceRuntimeAuthenticationRbacAndFapi2HeadersOnPaymentEndpoints() throws Exception {
        String createPayload = """
                {
                  "customerId": "CUST-PAY-02",
                  "fromAccountId": "ACC-SRC-02",
                  "toAccountId": "ACC-DST-02",
                  "amount": 100.00,
                  "currency": "AED",
                  "paymentType": "TRANSFER",
                  "description": "Security enforcement"
                }
                """;

        // Unauthenticated without FAPI2 headers -> 401 ErrorResponse
        mockMvc.perform(post("/api/v1/payments")
                        .header("X-FAPI-Interaction-ID", "fapi-unauth-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.interactionId").value("fapi-unauth-01"))
                .andExpect(jsonPath("$.timestamp").isString());

        // Unauthenticated with valid FAPI2 headers -> 401 via SecurityFilterChain entry point
        mockMvc.perform(post("/api/v1/payments")
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", "fapi-unauth-02")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.interactionId").value("fapi-unauth-02"))
                .andExpect(jsonPath("$.timestamp").isString());

        // Wrong role at SecurityFilterChain -> 403 via AccessDeniedHandler
        String guestCorrelationId = "req-guest-01";
        mockMvc.perform(post("/api/v1/payments")
                        .with(user("guest-01").roles("GUEST"))
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", guestCorrelationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.interactionId").value(guestCorrelationId))
                .andExpect(jsonPath("$.timestamp").isString());

        // Non-DPoP Authorization scheme -> 401 ErrorResponse
        mockMvc.perform(post("/api/v1/payments")
                        .with(user("customer-01").roles("CUSTOMER"))
                        .header("Authorization", "Bearer plain-jwt")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", "fapi-nondpop-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.interactionId").value("fapi-nondpop-01"))
                .andExpect(jsonPath("$.timestamp").isString());

        // Blank DPoP header -> 401 ErrorResponse
        mockMvc.perform(post("/api/v1/payments")
                        .with(user("customer-01").roles("CUSTOMER"))
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "   ")
                        .header("X-FAPI-Interaction-ID", "fapi-blank-dpop-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.interactionId").value("fapi-blank-dpop-01"))
                .andExpect(jsonPath("$.timestamp").isString());

        // Missing X-FAPI-Interaction-ID header -> 400 ErrorResponse
        mockMvc.perform(post("/api/v1/payments")
                        .with(user("customer-01").roles("CUSTOMER"))
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.timestamp").isString());

        // Runtime @PreAuthorize: CUSTOMER cannot confirm or refund -> 403 ErrorResponse
        String confirmCorrelationId = "req-confirm-deny-01";
        mockMvc.perform(post("/api/v1/payments/{paymentId}/confirm", "PAY-CONTRACT-01")
                        .with(user("customer-01").roles("CUSTOMER"))
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", confirmCorrelationId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.interactionId").value(confirmCorrelationId))
                .andExpect(jsonPath("$.timestamp").isString());

        String refundCorrelationId = "req-refund-deny-02";
        mockMvc.perform(post("/api/v1/payments/{paymentId}/refund", "PAY-CONTRACT-01")
                        .with(user("customer-01").roles("CUSTOMER"))
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", refundCorrelationId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.interactionId").value(refundCorrelationId))
                .andExpect(jsonPath("$.timestamp").isString());

        // Invalid payload with valid FAPI2 headers -> 400 ErrorResponse
        mockMvc.perform(post("/api/v1/payments")
                        .with(user("customer-01").roles("CUSTOMER"))
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", "fapi-invalid-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "",
                                  "amount": -10
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.interactionId").value("fapi-invalid-01"))
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldAlignCoreManifestAndOpenApiSpecForHighRiskPaymentOperations() throws IOException {
        Yaml yaml = new Yaml();
        Map<String, Object> spec = yaml.load(loadFromRepo("api/openapi/payment-context.yaml"));
        Map<String, Object> manifest = yaml.load(loadFromRepo("api/contracts/consumer-provider-core.yaml"));

        Map<String, Object> paths = (Map<String, Object>) spec.get("paths");
        assertOperationSpec(paths, "/api/v1/payments", "post", "201");
        assertOperationSpec(paths, "/api/v1/payments/{paymentId}/confirm", "post", "200");
        assertOperationSpec(paths, "/api/v1/payments/{paymentId}/refund", "post", "200");

        Map<String, Object> components = (Map<String, Object>) spec.get("components");
        Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
        Map<String, Object> errorSchema = (Map<String, Object>) schemas.get("ErrorResponse");
        assertThat((List<String>) errorSchema.get("required"))
                .containsExactlyInAnyOrder("code", "message", "interactionId", "timestamp");

        List<Map<String, Object>> contracts = (List<Map<String, Object>>) manifest.get("contracts");
        List<String> contractIds = contracts.stream().map(entry -> String.valueOf(entry.get("contractId"))).toList();
        assertThat(contractIds).contains(
                "payment-process-payment",
                "payment-confirm-payment",
                "payment-refund-payment"
        );
    }

    @Test
    void shouldRespectLayer1ScaleSafetyOnPaymentHotPath() throws IOException {
        String controllerSource = loadFromRepo(
                "payment-context/payment-infrastructure/src/main/java/com/bank/payment/infrastructure/web/PaymentController.java"
        );
        assertThat(controllerSource).doesNotContain("Files.walk");
        assertThat(controllerSource).doesNotContain("Files.list");
        assertThat(controllerSource).doesNotContain(".findAll(");
    }

    @SuppressWarnings("unchecked")
    private static void assertOperationSpec(Map<String, Object> paths, String path, String method, String successStatus) {
        Map<String, Object> pathItem = (Map<String, Object>) paths.get(path);
        assertThat(pathItem).isNotNull();
        Map<String, Object> operation = (Map<String, Object>) pathItem.get(method);
        assertThat(operation).isNotNull();
        Map<String, Object> responses = (Map<String, Object>) operation.get("responses");
        assertThat(responses).containsKeys(successStatus, "401", "403");
        List<Map<String, Object>> parameters = (List<Map<String, Object>>) operation.get("parameters");
        List<String> refs = parameters.stream().map(param -> String.valueOf(param.get("$ref"))).toList();
        assertThat(refs).contains(
                "#/components/parameters/Authorization",
                "#/components/parameters/DPoP",
                "#/components/parameters/InteractionId"
        );
    }

    private static PaymentResponse sampleResponse(String paymentId, String status, LocalDateTime completedAt) {
        return new PaymentResponse(
                paymentId,
                "CUST-PAY-01",
                "ACC-SRC-01",
                "ACC-DST-01",
                new BigDecimal("500.00"),
                new BigDecimal("0.00"),
                new BigDecimal("500.00"),
                "AED",
                PaymentType.TRANSFER.name(),
                status,
                "High-risk payment contract verification",
                null,
                LocalDateTime.parse("2026-12-14T10:00:00"),
                completedAt,
                Instant.parse("2026-12-14T10:05:00Z")
        );
    }

    private static String loadFromRepo(String relativePath) throws IOException {
        List<Path> candidates = List.of(
                Path.of(relativePath),
                Path.of("..", relativePath),
                Path.of("../..", relativePath),
                Path.of("../../..", relativePath)
        );
        for (Path candidate : candidates) {
            if (Files.exists(candidate)) {
                return Files.readString(candidate);
            }
        }
        throw new IOException("Unable to locate " + relativePath);
    }

    @SpringBootConfiguration
    @EnableWebMvc
    @ImportAutoConfiguration({
            JacksonAutoConfiguration.class,
            ValidationAutoConfiguration.class,
            SecurityAutoConfiguration.class,
            ServletWebSecurityAutoConfiguration.class
    })
    @Import({
            PaymentController.class,
            PaymentSecurityConfiguration.class,
            PaymentFapiSecurityFilter.class,
            PaymentApiExceptionHandler.class
    })
    static class PaymentContractApplication {
        @Bean
        PaymentProcessingService paymentProcessingService() {
            return Mockito.mock(PaymentProcessingService.class);
        }
    }
}
