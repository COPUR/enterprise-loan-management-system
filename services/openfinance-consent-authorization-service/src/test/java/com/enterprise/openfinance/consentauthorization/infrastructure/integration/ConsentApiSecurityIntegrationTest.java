package com.enterprise.openfinance.consentauthorization.infrastructure.integration;

import com.enterprise.openfinance.consentauthorization.Application;
import com.enterprise.openfinance.consentauthorization.support.FapiTestTokens;
import com.enterprise.openfinance.consentauthorization.support.TestIssuerServer;
import com.nimbusds.jose.JWSAlgorithm;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the real security filter chain and Spring Boot's issuer-uri JwtDecoder against an in-JVM issuer.
 * Each negative case changes exactly one field of the known-good token or proof.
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
class ConsentApiSecurityIntegrationTest {

    private static final TestIssuerServer ISSUER = TestIssuerServer.shared();
    private static final String CONSENTS_PATH = "/open-finance/v1/consents";
    private static final String CONSENTS_URL = "http://localhost" + CONSENTS_PATH;

    @DynamicPropertySource
    static void issuer(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", ISSUER::issuer);
    }

    @Autowired
    private MockMvc mockMvc;

    private final FapiTestTokens tokens = new FapiTestTokens(ISSUER);

    @Test
    void createsConsentWithValidDpopBoundToken() throws Exception {
        String accessToken = tokens.accessToken().sign();

        createConsent("DPoP " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void rejectsRequestWithoutAccessToken() throws Exception {
        createConsent(null, null)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("DPoP")))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void rejectsForgedTokenWithValidLookingDPoPPrefix() throws Exception {
        createConsent("DPoP forged", "x")
                .andExpect(status().isUnauthorized())
                .andExpect(wwwAuthenticateError("invalid_token"));
    }

    @Test
    void rejectsPlainBearerTokenEvenIfSignatureValid() throws Exception {
        String accessToken = tokens.accessToken().sign();

        createConsent("Bearer " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("DPoP")));
    }

    @Test
    void rejectsProofSignedByDifferentKeyThanCnfJkt() throws Exception {
        String accessToken = tokens.accessToken().sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken)
                .signingKey(FapiTestTokens.newDpopKey())
                .sign();

        createConsent("DPoP " + accessToken, proof)
                .andExpect(status().isUnauthorized())
                .andExpect(wwwAuthenticateError("invalid_dpop_proof"));
    }

    @Test
    void rejectsProofWithWrongHtm() throws Exception {
        String accessToken = tokens.accessToken().sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken).method("GET").sign();

        createConsent("DPoP " + accessToken, proof)
                .andExpect(status().isUnauthorized())
                .andExpect(wwwAuthenticateError("invalid_dpop_proof"));
    }

    @Test
    void rejectsProofWithWrongHtu() throws Exception {
        String accessToken = tokens.accessToken().sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken)
                .targetUri("https://consent.open-finance.example.com" + CONSENTS_PATH)
                .sign();

        createConsent("DPoP " + accessToken, proof)
                .andExpect(status().isUnauthorized())
                .andExpect(wwwAuthenticateError("invalid_dpop_proof"));
    }

    @Test
    void rejectsTokenWithWrongAudience() throws Exception {
        assertTokenRejected(tokens.accessToken().audience("another-resource-server").sign());
    }

    @Test
    void rejectsTokenWithWrongIssuer() throws Exception {
        assertTokenRejected(tokens.accessToken().issuer("https://untrusted-issuer.test.invalid").sign());
    }

    @Test
    void rejectsRs256SignedToken() throws Exception {
        assertTokenRejected(tokens.accessToken().algorithm(JWSAlgorithm.RS256).sign());
    }

    @Test
    void rejectsHs256Token() throws Exception {
        assertTokenRejected(tokens.accessToken().signWithHs256());
    }

    @Test
    void rejectsAlgNone() throws Exception {
        assertTokenRejected(tokens.accessToken().unsigned());
    }

    @Test
    void rejectsTokenWithoutRequiredScope() throws Exception {
        String accessToken = tokens.accessToken().scope("accounts").sign();

        createConsent("DPoP " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isForbidden())
                .andExpect(wwwAuthenticateError("insufficient_scope"))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void rejectsReplayedDpopProof() throws Exception {
        String accessToken = tokens.accessToken().sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken).sign();

        createConsent("DPoP " + accessToken, proof)
                .andExpect(status().isCreated());
        createConsent("DPoP " + accessToken, proof)
                .andExpect(status().isUnauthorized())
                .andExpect(wwwAuthenticateError("invalid_dpop_proof"));
    }

    @Test
    void unmappedPathIsDenied() throws Exception {
        mockMvc.perform(get("/internal/v1/unknown"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/anything"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(not(containsString("Whitelabel"))));
    }

    private void assertTokenRejected(String accessToken) throws Exception {
        createConsent("DPoP " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isUnauthorized())
                .andExpect(wwwAuthenticateError("invalid_token"));
    }

    private ResultActions createConsent(String authorization, String proof) throws Exception {
        MockHttpServletRequestBuilder request = post(CONSENTS_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .content("""
                        {
                          "customerId": "CUST-SEC-001",
                          "participantId": "TPP-SEC-01",
                          "scopes": ["ReadAccounts"],
                          "purpose": "Security integration test",
                          "expiresAt": "%s"
                        }
                        """.formatted(Instant.now().plus(2, ChronoUnit.DAYS)));
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        if (proof != null) {
            request.header("DPoP", proof);
        }
        return mockMvc.perform(request);
    }

    private static ResultMatcher wwwAuthenticateError(String error) {
        return header().string(HttpHeaders.WWW_AUTHENTICATE,
                allOf(startsWith("DPoP"), containsString("error=\"" + error + "\"")));
    }
}
