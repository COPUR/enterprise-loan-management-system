package com.enterprise.openfinance.consentauthorization.infrastructure.integration;

import com.enterprise.openfinance.consentauthorization.Application;
import com.enterprise.openfinance.consentauthorization.support.FapiTestTokens;
import com.enterprise.openfinance.consentauthorization.support.TestIssuerServer;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Embedded authorization-code flow (enabled here as under an ADR-015 exception) through the real security
 * filter chains: the consent is created by the TPP and authorized by the PSU with DPoP-bound tokens, and the
 * OAuth endpoints are served by the embedded authorization-server chain.
 */
@Tag("integration")
@SpringBootTest(
        classes = Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "openfinance.consent.persistence.mode=inmemory",
                "openfinance.outbox.enabled=false",
                "openfinance.internal.tokens.storage=memory",
                "openfinance.internal.secrets.storage=memory",
                "openfinance.security.oauth2.embedded-authorization-server-enabled=true",
                "openfinance.security.oauth2.clients[0].client-id=mobile-app",
                "openfinance.security.oauth2.clients[0].participant-id=TPP-PKCE-01",
                "openfinance.security.oauth2.clients[0].redirect-uris[0]=https://tpp.example/callback"
        }
)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PkceAuthorizationApiIntegrationTest {

    private static final TestIssuerServer ISSUER = TestIssuerServer.shared();
    private static final String CONSENTS_PATH = "/open-finance/v1/consents";
    private static final String UNKNOWN_CONSENT_ID = "CONSENT-0B8F5A3C-2D4E-4F6A-8B9C-1D2E3F4A5B6C";
    private static final String WELL_FORMED_CODE = "Q2hhbmdlZC1ieS10aGUtdGVzdC1zdWl0ZS1mb3ItY29kZQ";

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
    void shouldRunAuthorizationCodeFlowWithPkce() throws Exception {
        String createPayload = """
                {
                  "customerId": "CUST-PKCE-01",
                  "participantId": "TPP-PKCE-01",
                  "scopes": ["ReadAccounts", "ReadBalances"],
                  "purpose": "PKCE test consent",
                  "expiresAt": "%s"
                }
                """.formatted(Instant.now().plus(2, ChronoUnit.DAYS));

        String tppToken = tokens.accessToken().authorizedParty("TPP-PKCE-01").sign();
        String createResponse = mockMvc.perform(dpop(HttpMethod.POST, CONSENTS_PATH, tppToken)
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String consentId = objectMapper.readTree(createResponse).path("consentId").asText();
        mockMvc.perform(dpop(HttpMethod.POST, CONSENTS_PATH + "/" + consentId + "/authorize",
                        tokens.psuAccessToken("CUST-PKCE-01").sign()))
                .andExpect(status().isOk());

        String verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))
        );

        String redirectLocation = mockMvc.perform(get("/oauth2/authorize")
                        .queryParam("response_type", "code")
                        .queryParam("client_id", "mobile-app")
                        .queryParam("redirect_uri", "https://tpp.example/callback")
                        .queryParam("scope", "ReadAccounts ReadBalances")
                        .queryParam("state", "state-123")
                        .queryParam("consent_id", consentId)
                        .queryParam("code_challenge", challenge)
                        .queryParam("code_challenge_method", "S256"))
                .andExpect(status().isFound())
                .andReturn()
                .getResponse()
                .getHeader("Location");

        assertThat(redirectLocation).contains("code=");
        assertThat(redirectLocation).contains("state=state-123");
        String code = extractQueryParam(redirectLocation, "code");

        mockMvc.perform(post("/oauth2/token")
                        .contentType("application/x-www-form-urlencoded")
                        .param("grant_type", "authorization_code")
                        .param("code", code)
                        .param("code_verifier", verifier)
                        .param("client_id", "mobile-app")
                        .param("redirect_uri", "https://tpp.example/callback"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isString())
                .andExpect(jsonPath("$.refresh_token").isString())
                .andExpect(jsonPath("$.token_type").value("Bearer"));

        mockMvc.perform(post("/oauth2/token")
                        .contentType("application/x-www-form-urlencoded")
                        .param("grant_type", "authorization_code")
                        .param("code", code)
                        .param("code_verifier", verifier)
                        .param("client_id", "mobile-app")
                        .param("redirect_uri", "https://tpp.example/callback"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_grant"));
    }

    @Test
    void oauthErrorUsesErrorDescriptionField() throws Exception {
        mockMvc.perform(get("/oauth2/authorize")
                        .queryParam("response_type", "code")
                        .queryParam("client_id", "mobile-app")
                        .queryParam("redirect_uri", "https://tpp.example/callback")
                        .queryParam("scope", "ReadAccounts")
                        .queryParam("consent_id", UNKNOWN_CONSENT_ID)
                        .queryParam("code_challenge", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
                        .queryParam("code_challenge_method", "plain"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(jsonPath("$.error_description").isString())
                .andExpect(jsonPath("$.errorDescription").doesNotExist());
    }

    /**
     * RFC 7636 section 4.6: a code_verifier that cannot match the challenge is invalid_grant; a malformed one is
     * rejected the same way, before the code is looked up (UAE-C30).
     */
    @Test
    void malformedCodeVerifierReturnsOAuthInvalidGrant() throws Exception {
        mockMvc.perform(post("/oauth2/token")
                        .contentType("application/x-www-form-urlencoded")
                        .param("grant_type", "authorization_code")
                        .param("code", WELL_FORMED_CODE)
                        .param("code_verifier", "too-short+/=")
                        .param("client_id", "mobile-app")
                        .param("redirect_uri", "https://tpp.example/callback"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_grant"))
                .andExpect(jsonPath("$.error_description").value("code_verifier is invalid"))
                .andExpect(jsonPath("$.code").doesNotExist());
    }

    @Test
    void missingAuthorizeParamReturnsOAuthInvalidRequest() throws Exception {
        mockMvc.perform(get("/oauth2/authorize")
                        .queryParam("response_type", "code")
                        .queryParam("client_id", "mobile-app")
                        .queryParam("redirect_uri", "https://tpp.example/callback")
                        .queryParam("scope", "ReadAccounts")
                        .queryParam("code_challenge", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
                        .queryParam("code_challenge_method", "S256"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(jsonPath("$.error_description").isString())
                .andExpect(header().doesNotExist("Location"));
        mockMvc.perform(post("/oauth2/token")
                        .contentType("application/x-www-form-urlencoded")
                        .param("grant_type", "authorization_code")
                        .param("code", WELL_FORMED_CODE)
                        .param("client_id", "mobile-app")
                        .param("redirect_uri", "https://tpp.example/callback"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));
    }

    @Test
    void malformedAuthorizeParametersReturnOAuthInvalidRequestWithoutRedirect() throws Exception {
        mockMvc.perform(get("/oauth2/authorize")
                        .queryParam("response_type", "code")
                        .queryParam("client_id", "mobile-app")
                        .queryParam("redirect_uri", "https://tpp.example/callback")
                        .queryParam("scope", "ReadAccounts")
                        .queryParam("consent_id", "1' OR '1'='1")
                        .queryParam("code_challenge", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-c")
                        .queryParam("code_challenge_method", "S256"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(jsonPath("$.error_description").value("The request is missing a required parameter or is malformed"))
                .andExpect(header().doesNotExist("Location"));
    }

    private MockHttpServletRequestBuilder dpop(HttpMethod method, String path, String accessToken) {
        return request(method, path)
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", tokens.proof(method.name(), "http://localhost" + path, accessToken).sign())
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .accept("application/json");
    }

    private static String extractQueryParam(String url, String key) {
        int queryStart = url.indexOf('?');
        if (queryStart < 0) {
            return "";
        }
        String query = url.substring(queryStart + 1);
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            String name = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "";
            if (name.equals(key)) {
                return value;
            }
        }
        return "";
    }
}
