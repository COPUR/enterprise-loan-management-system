package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2SecurityProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ELMS #160 (CodeQL java/user-controlled-bypass alert 11): the request credential guards are
 * fail-closed and live in one dedicated step before any claim handling. Each missing or malformed
 * credential is rejected with its own message and nothing after it runs.
 */
class CbdcVerifierCredentialGuardsUnitTest {

    private static final String INTERACTION_ID = UUID.randomUUID().toString();

    private CbdcFapi2JwtDpopVerifier configuredVerifier() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair rsa = gen.generateKeyPair();
        CbdcFapi2SecurityProperties props = new CbdcFapi2SecurityProperties();
        props.setTrustedPublicKeysSpki(Map.of("k1", Base64.getEncoder().encodeToString(rsa.getPublic().getEncoded())));
        props.setExpectedIssuer("https://issuer.test");
        props.setExpectedAudience("cbdc-journeys");
        return new CbdcFapi2JwtDpopVerifier(props, new ObjectMapper(), Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC));
    }

    private MockHttpServletRequest request(String interaction, String authorization, String dpop) {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/cbdc/digital-dirham/transfer");
        if (interaction != null) {
            req.addHeader("X-FAPI-Interaction-ID", interaction);
        }
        if (authorization != null) {
            req.addHeader("Authorization", authorization);
        }
        if (dpop != null) {
            req.addHeader("DPoP", dpop);
        }
        return req;
    }

    @Test
    void everyMissingOrMalformedCredentialIsRejectedWithItsOwnMessage() throws Exception {
        CbdcFapi2JwtDpopVerifier v = configuredVerifier();
        assertThatThrownBy(() -> v.verify(request(null, "DPoP t", "p")))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("X-FAPI-Interaction-ID header is required");
        assertThatThrownBy(() -> v.verify(request("  ", "DPoP t", "p")))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("X-FAPI-Interaction-ID header is required");
        assertThatThrownBy(() -> v.verify(request("not-a-uuid", "DPoP t", "p")))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("must be a valid UUID");
        assertThatThrownBy(() -> v.verify(request(INTERACTION_ID, null, "p")))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("DPoP scheme is required");
        assertThatThrownBy(() -> v.verify(request(INTERACTION_ID, "Bearer abc", "p")))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("DPoP scheme is required");
        assertThatThrownBy(() -> v.verify(request(INTERACTION_ID, "DPoP    ", "p")))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("Access token is empty");
        assertThatThrownBy(() -> v.verify(request(INTERACTION_ID, "DPoP tok", null)))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("DPoP proof header is required");
        assertThatThrownBy(() -> v.verify(request(INTERACTION_ID, "DPoP tok", "   ")))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("DPoP proof header is required");
    }

    @Test
    void wellFormedCredentialsReachTokenVerificationAndFailThereNotInTheGuards() throws Exception {
        CbdcFapi2JwtDpopVerifier v = configuredVerifier();
        assertThatThrownBy(() -> v.verify(request(INTERACTION_ID, "DPoP not.a.jwt", "proof")))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessageNotContaining("header is required")
                .hasMessageNotContaining("scheme is required");
    }
}
