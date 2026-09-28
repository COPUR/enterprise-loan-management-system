package com.enterprise.openfinance.consentauthorization.infrastructure.integration;

import com.enterprise.openfinance.consentauthorization.Application;
import com.enterprise.openfinance.consentauthorization.support.FapiTestTokens;
import com.enterprise.openfinance.consentauthorization.support.TestIssuerServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Consent API journey through the real security filter chain: the TPP creates the consent, the PSU authorizes,
 * reads, lists and revokes it through the bank's first-party channel with SCA.
 */
@Tag("integration")
@SpringBootTest(
        classes = Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "openfinance.consent.persistence.mode=inmemory",
                "openfinance.outbox.enabled=false",
                "openfinance.internal.tokens.storage=memory",
                "openfinance.internal.secrets.storage=memory"
        }
)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ConsentManagementApiIntegrationTest {

    private static final TestIssuerServer ISSUER = TestIssuerServer.shared();
    private static final String CONSENTS_PATH = "/open-finance/v1/consents";

    @DynamicPropertySource
    static void issuer(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", ISSUER::issuer);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private final FapiTestTokens tokens = new FapiTestTokens(ISSUER);

    @Test
    void shouldCreateAuthorizeListAndRevokeConsentViaApi() throws Exception {
        String customerId = "CUST-IT-" + UUID.randomUUID();
        String tppToken = tokens.accessToken().authorizedParty("TPP-IT-01").sign();
        String psuToken = tokens.psuAccessToken(customerId).sign();

        String createPayload = """
                {
                  "customerId": "%s",
                  "participantId": "TPP-IT-01",
                  "scopes": ["ReadAccounts", "ReadBalances"],
                  "purpose": "Integration test consent",
                  "expiresAt": "%s"
                }
                """.formatted(customerId, Instant.now().plus(2, ChronoUnit.DAYS));

        String createResponseBody = mockMvc.perform(dpop(HttpMethod.POST, CONSENTS_PATH, tppToken)
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.consentId").isString())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode createResponse = objectMapper.readTree(createResponseBody);
        String consentId = createResponse.path("consentId").asText();
        assertThat(consentId).startsWith("CONSENT-");
        String consentPath = CONSENTS_PATH + "/" + consentId;

        mockMvc.perform(dpop(HttpMethod.POST, consentPath + "/authorize", psuToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHORIZED"))
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(dpop(HttpMethod.GET, consentPath, psuToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHORIZED"))
                .andExpect(jsonPath("$.customerId").value(customerId));

        mockMvc.perform(dpop(HttpMethod.GET, CONSENTS_PATH, psuToken)
                        .param("customerId", customerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].consentId").value(consentId));

        mockMvc.perform(dpop(HttpMethod.PATCH, consentPath + "/revoke", psuToken)
                        .contentType("application/json")
                        .content("""
                                {"reason":"Customer requested revocation"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.revocationReason").value("Customer requested revocation"));
    }

    @Test
    void shouldRejectConsentWithInvalidPermissions() throws Exception {
        String createPayload = """
                {
                  "customerId": "CUST-IT-1002",
                  "participantId": "TPP-IT-02",
                  "scopes": ["ReadAdminData"],
                  "purpose": "Invalid scope test",
                  "expiresAt": "%s"
                }
                """.formatted(Instant.now().plus(1, ChronoUnit.DAYS));

        mockMvc.perform(dpop(HttpMethod.POST, CONSENTS_PATH, tokens.accessToken().authorizedParty("TPP-IT-02").sign())
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("invalid scope")));
    }

    @Test
    void shouldRejectAuthorizationHeaderThatIsNotDpop() throws Exception {
        String createPayload = """
                {
                  "customerId": "CUST-IT-1003",
                  "participantId": "TPP-IT-03",
                  "scopes": ["ReadAccounts"],
                  "purpose": "Header validation test",
                  "expiresAt": "%s"
                }
                """.formatted(Instant.now().plus(1, ChronoUnit.DAYS));

        mockMvc.perform(request(HttpMethod.POST, CONSENTS_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .header("DPoP", "proof")
                        .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("DPoP")));
    }

    private MockHttpServletRequestBuilder dpop(HttpMethod method, String path, String accessToken) {
        return request(method, path)
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", tokens.proof(method.name(), "http://localhost" + path, accessToken).sign())
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .accept("application/json");
    }
}
