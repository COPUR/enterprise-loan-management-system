package com.bank.payment.infrastructure.contract;

import com.bank.payment.application.PaymentProcessingService;
import com.bank.payment.application.dto.CreatePaymentRequest;
import com.bank.payment.application.dto.PaymentResponse;
import com.bank.payment.domain.PaymentType;
import com.bank.payment.infrastructure.web.PaymentController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("contract")
class HighRiskPaymentContractTest {

    private PaymentProcessingService paymentService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        paymentService = Mockito.mock(PaymentProcessingService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new PaymentController(paymentService)).build();
    }

    @Test
    void shouldHonorHighRiskPaymentLifecycleResponseContracts() throws Exception {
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
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.lastModifiedAt").exists());

        mockMvc.perform(post("/api/v1/payments/{paymentId}/confirm", "PAY-CONTRACT-01")
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", "fapi-pay-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value("PAY-CONTRACT-01"))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.completedAt").exists())
                .andExpect(jsonPath("$.lastModifiedAt").exists());

        mockMvc.perform(post("/api/v1/payments/{paymentId}/refund", "PAY-CONTRACT-01")
                        .header("Authorization", "DPoP payment-contract-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", "fapi-pay-03"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value("PAY-CONTRACT-01"))
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.lastModifiedAt").exists());
    }

    @Test
    void shouldRejectInvalidPaymentCreationPayload() throws Exception {
        mockMvc.perform(post("/api/v1/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "",
                                  "amount": -10
                                }
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldEnforcePreAuthorizeOnAllHighRiskPaymentEndpoints() throws NoSuchMethodException {
        assertPreAuthorize(PaymentController.class.getMethod("processPayment", CreatePaymentRequest.class),
                "hasAnyRole('CUSTOMER', 'BANKER', 'ADMIN')");
        assertPreAuthorize(PaymentController.class.getMethod("getPayment", String.class),
                "hasAnyRole('CUSTOMER', 'BANKER', 'ADMIN')");
        assertPreAuthorize(PaymentController.class.getMethod("confirmPayment", String.class),
                "hasAnyRole('BANKER', 'ADMIN')");
        assertPreAuthorize(PaymentController.class.getMethod("failPayment", String.class, PaymentController.FailPaymentRequest.class),
                "hasAnyRole('BANKER', 'ADMIN')");
        assertPreAuthorize(PaymentController.class.getMethod("cancelPayment", String.class, PaymentController.CancelPaymentRequest.class),
                "hasAnyRole('CUSTOMER', 'BANKER', 'ADMIN')");
        assertPreAuthorize(PaymentController.class.getMethod("refundPayment", String.class),
                "hasAnyRole('BANKER', 'ADMIN')");
    }

    @Test
    void shouldAlignCoreManifestAndOpenApiSpecForHighRiskPaymentOperations() throws IOException {
        String spec = loadFromRepo("api/openapi/payment-context.yaml");
        String manifest = loadFromRepo("api/contracts/consumer-provider-core.yaml");

        assertThat(spec).contains("/api/v1/payments:");
        assertThat(spec).contains("/api/v1/payments/{paymentId}/confirm:");
        assertThat(spec).contains("/api/v1/payments/{paymentId}/refund:");
        assertThat(spec).contains("X-FAPI-Interaction-ID");

        assertThat(manifest).contains("contractId: payment-process-payment");
        assertThat(manifest).contains("contractId: payment-confirm-payment");
        assertThat(manifest).contains("contractId: payment-refund-payment");
    }

    private static void assertPreAuthorize(Method method, String expectedExpression) {
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo(expectedExpression);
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
}
