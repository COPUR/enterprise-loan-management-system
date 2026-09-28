package com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.integration;

import com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.config.InternalSecurityProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The internal secrets API through the real {@code /internal/**} filter chain: the client authenticates with the
 * configured internal credentials and calls the secrets endpoints with the issued bearer token.
 */
@Tag("integration")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "openfinance.internal.secrets.storage=database",
                "openfinance.internal.security.jwt-hmac-secret=${random.value}${random.value}",
                "openfinance.internal.security.internal-username=test-service",
                "openfinance.internal.security.internal-password=${random.uuid}"
        }
)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class InternalSystemSecretApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    /**
     * The bound credentials: {@code ${random.uuid}} yields a new value on every resolution, so it is read from the
     * properties bean the credential adapter uses, never from the environment.
     */
    @Autowired
    private InternalSecurityProperties internalSecurity;

    @Test
    void shouldStoreSecretAsMaskedMetadataAndNeverExposeRawValue() throws Exception {
        String bearer = "Bearer " + authenticate();
        String secretKey = "PAYMENT.RUNTIME.KEY." + UUID.randomUUID();
        String rawSecret = "ultra-sensitive-payment-secret";

        mockMvc.perform(post("/internal/v1/system/secrets")
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType("application/json")
                        .content("""
                                {
                                  "secretKey": "%s",
                                  "secretValue": "%s",
                                  "classification": "payment"
                                }
                                """.formatted(secretKey, rawSecret)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secretKey").value(secretKey.toUpperCase()))
                .andExpect(jsonPath("$.classification").value("PAYMENT"))
                .andExpect(jsonPath("$.maskedValue", not(containsString(rawSecret))))
                .andExpect(jsonPath("$.version").value(1));

        mockMvc.perform(get("/internal/v1/system/secrets/{secretKey}", secretKey.toUpperCase())
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secretKey").value(secretKey.toUpperCase()))
                .andExpect(jsonPath("$.maskedValue", not(containsString(rawSecret))))
                .andExpect(jsonPath("$.version").value(1));
    }

    /**
     * Regression guard (green before and after): the secrets endpoints were already {@code authenticated()} in
     * the internal chain; this pins it now that the test runs the real filters.
     */
    @Test
    void rejectsSecretsAccessWithoutToken() throws Exception {
        mockMvc.perform(get("/internal/v1/system/secrets/{secretKey}", "PAYMENT.RUNTIME.KEY"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/internal/v1/system/secrets")
                        .contentType("application/json")
                        .content("""
                                {"secretKey": "PAYMENT.RUNTIME.KEY", "secretValue": "value", "classification": "payment"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    private String authenticate() throws Exception {
        String body = mockMvc.perform(post("/internal/v1/authenticate")
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", internalSecurity.getInternalUsername(),
                                "password", internalSecurity.getInternalPassword()))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).path("token").asString();
    }
}
