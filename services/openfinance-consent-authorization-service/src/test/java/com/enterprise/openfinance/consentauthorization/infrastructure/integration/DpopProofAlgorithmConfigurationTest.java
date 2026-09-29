package com.enterprise.openfinance.consentauthorization.infrastructure.integration;

import com.enterprise.openfinance.consentauthorization.Application;
import com.enterprise.openfinance.consentauthorization.support.FapiTestTokens;
import com.enterprise.openfinance.consentauthorization.support.TestIssuerServer;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.RSAKey;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The accepted proof algorithms and every challenge's {@code algs} come from
 * {@code openfinance.security.resource-server.dpop-proof-algorithms}, not from a constant: with the set narrowed
 * to ES256, a PS256 proof is refused and all three challenges advertise ES256 only.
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
                "openfinance.security.resource-server.dpop-proof-algorithms=ES256"
        }
)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class DpopProofAlgorithmConfigurationTest {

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
    void refusesAProofAlgorithmRemovedFromTheConfiguredSet() throws Exception {
        RSAKey proofKey = FapiTestTokens.newRsaDpopKey();
        String accessToken = tokens.accessToken().confirmationKey(proofKey).sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken)
                .signingKey(proofKey)
                .algorithm(JWSAlgorithm.PS256)
                .sign();

        createConsent("DPoP " + accessToken, proof)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        "DPoP error=\"invalid_dpop_proof\", algs=\"ES256\""));
    }

    @Test
    void everyChallengeAdvertisesTheConfiguredSet() throws Exception {
        createConsent(null, null)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "DPoP algs=\"ES256\""));

        String withoutScope = tokens.accessToken().scope("accounts").sign();
        createConsent("DPoP " + withoutScope, tokens.proof("POST", CONSENTS_URL, withoutScope).sign())
                .andExpect(status().isForbidden())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        "DPoP error=\"insufficient_scope\", algs=\"ES256\""));

        String accessToken = tokens.accessToken().sign();
        createConsent("DPoP " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isCreated());
    }

    private ResultActions createConsent(String authorization, String proof) throws Exception {
        MockHttpServletRequestBuilder request = post(CONSENTS_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .content("""
                        {
                          "customerId": "CUST-ALGS-%s",
                          "participantId": "%s",
                          "scopes": ["ReadAccounts"],
                          "purpose": "Proof algorithm configuration test",
                          "expiresAt": "%s"
                        }
                        """.formatted(UUID.randomUUID(), FapiTestTokens.TPP_CLIENT,
                        Instant.now().plus(2, ChronoUnit.DAYS)));
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        if (proof != null) {
            request.header("DPoP", proof);
        }
        return mockMvc.perform(request);
    }
}
