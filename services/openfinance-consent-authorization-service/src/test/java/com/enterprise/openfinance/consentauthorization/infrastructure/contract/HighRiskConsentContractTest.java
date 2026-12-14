package com.enterprise.openfinance.consentauthorization.infrastructure.contract;

import com.enterprise.openfinance.consentauthorization.application.ConsentManagementService;
import com.enterprise.openfinance.consentauthorization.infrastructure.persistence.InMemoryConsentStore;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.ConsentExceptionHandler;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.ConsentManagementController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("contract")
class HighRiskConsentContractTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-14T10:00:00Z");

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        ConsentManagementService service = new ConsentManagementService(
                new InMemoryConsentStore(),
                event -> {
                },
                clock
        );
        JsonMapper jsonMapper = JsonMapper.builder().build();
        this.objectMapper = jsonMapper;
        this.mockMvc = MockMvcBuilders.standaloneSetup(new ConsentManagementController(service, clock))
                .setControllerAdvice(new ConsentExceptionHandler())
                .build();
    }

    @Test
    void shouldHonorHighRiskConsentLifecycleResponseContracts() throws Exception {
        String createPayload = """
                {
                  "customerId": "CUST-CONTRACT-01",
                  "participantId": "TPP-CONTRACT-01",
                  "scopes": ["ReadAccounts", "ReadBalances"],
                  "purpose": "High-risk consent contract verification",
                  "expiresAt": "%s"
                }
                """.formatted(FIXED_NOW.plus(2, ChronoUnit.DAYS));

        String createBody = mockMvc.perform(withFapiHeaders(post("/open-finance/v1/consents"))
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.consentId").isString())
                .andExpect(jsonPath("$.customerId").value("CUST-CONTRACT-01"))
                .andExpect(jsonPath("$.participantId").value("TPP-CONTRACT-01"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.scopes").isArray())
                .andExpect(jsonPath("$.purpose").value("High-risk consent contract verification"))
                .andExpect(jsonPath("$.createdAt").isString())
                .andExpect(jsonPath("$.expiresAt").isString())
                .andExpect(jsonPath("$.active").value(false))
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode created = objectMapper.readTree(createBody);
        String consentId = created.path("consentId").asText();
        assertThat(consentId).isNotBlank();

        mockMvc.perform(withFapiHeaders(post("/open-finance/v1/consents/{ConsentId}/authorize", consentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consentId").value(consentId))
                .andExpect(jsonPath("$.status").value("AUTHORIZED"))
                .andExpect(jsonPath("$.authorizedAt").isString())
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(withFapiHeaders(patch("/open-finance/v1/consents/{ConsentId}/revoke", consentId))
                        .contentType("application/json")
                        .content("""
                                {"reason":"Contract revocation test"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consentId").value(consentId))
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.revokedAt").isString())
                .andExpect(jsonPath("$.revocationReason").value("Contract revocation test"))
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void shouldRejectConsentRequestsMissingDpopSecurityContract() throws Exception {
        String createPayload = """
                {
                  "customerId": "CUST-CONTRACT-02",
                  "participantId": "TPP-CONTRACT-02",
                  "scopes": ["ReadAccounts"],
                  "purpose": "FAPI2 DPoP enforcement",
                  "expiresAt": "%s"
                }
                """.formatted(FIXED_NOW.plus(1, ChronoUnit.DAYS));

        String interactionId = UUID.randomUUID().toString();
        mockMvc.perform(post("/open-finance/v1/consents")
                        .header("Authorization", "Bearer plain-bearer-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", interactionId)
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.interactionId").value(interactionId))
                .andExpect(jsonPath("$.timestamp").isString());

        mockMvc.perform(post("/open-finance/v1/consents")
                        .header("Authorization", "DPoP consent-token")
                        .header("DPoP", "   ")
                        .header("X-FAPI-Interaction-ID", interactionId)
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void shouldAlignCoreManifestAndOpenApiSpecForHighRiskConsentOperations() throws IOException {
        String spec = loadFromRepo("api/openapi/consent-authorization-service.yaml");
        String manifest = loadFromRepo("api/contracts/consumer-provider-core.yaml");

        assertThat(spec).contains("/consents:");
        assertThat(spec).contains("/consents/{ConsentId}/authorize:");
        assertThat(spec).contains("/consents/{ConsentId}/revoke:");
        assertThat(spec).contains("X-FAPI-Interaction-ID");

        assertThat(manifest).contains("contractId: consent-create-consent");
        assertThat(manifest).contains("contractId: consent-authorize-consent");
        assertThat(manifest).contains("contractId: consent-revoke-consent");
    }

    private static MockHttpServletRequestBuilder withFapiHeaders(MockHttpServletRequestBuilder builder) {
        return builder
                .header("Authorization", "DPoP consent-contract-token")
                .header("DPoP", "dpop-proof-jwt")
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .accept("application/json");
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
