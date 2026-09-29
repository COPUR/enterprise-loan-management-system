package com.enterprise.openfinance.consentauthorization.infrastructure.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.util.Base64URL;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The proof-algorithm gate in isolation. The proofs are hand-built JOSE headers with a dummy signature: the filter
 * reads only the header, and it must decide before any signature is checked. This covers the algorithms the JDK
 * cannot sign for the integration test (ES256K, EdDSA) and the symmetric and unsigned ones.
 */
class DpopProofAlgorithmFilterTest {

    private static final String CHALLENGE = "DPoP error=\"invalid_dpop_proof\", algs=\"PS256 ES256\"";

    private final DpopProofAlgorithmFilter filter = new DpopProofAlgorithmFilter(
            DpopProofAlgorithms.of(List.of("PS256", "ES256")),
            new OpenFinanceAuthenticationEntryPoint(JsonMapper.builder().build(),
                    DpopProofAlgorithms.of(List.of("PS256", "ES256"))));

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"RS256", "RS384", "RS512", "PS384", "PS512", "ES384", "ES512", "ES256K", "EdDSA",
            "Ed25519", "HS256", "HS512"})
    void refusesProofAlgorithmOutsideTheConfiguredSet(String algorithm) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(dpopRequest("DPoP token", proofWithAlgorithm(algorithm)), response, chain);

        assertRefused(response, chain);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"PS256", "ES256"})
    void passesConfiguredAlgorithmToTheDpopAuthenticationFilter(String algorithm) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(dpopRequest("DPoP token", proofWithAlgorithm(algorithm)), response, chain);

        assertThat(chain.getRequest()).as("the chain continues").isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void matchesTheDpopSchemeCaseInsensitivelyLikeSpringSecurity() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(dpopRequest("dpop token", proofWithAlgorithm("RS256")), response, chain);

        assertRefused(response, chain);
    }

    @Test
    void leavesEveryOtherRequestToSpringSecurity() throws Exception {
        String rs256 = proofWithAlgorithm("RS256");
        MockHttpServletRequest withoutAuthorization = new MockHttpServletRequest("POST", "/open-finance/v1/consents");
        withoutAuthorization.addHeader("DPoP", rs256);
        MockHttpServletRequest bearerScheme = dpopRequest("Bearer token", rs256);
        MockHttpServletRequest missingProof = new MockHttpServletRequest("POST", "/open-finance/v1/consents");
        missingProof.addHeader("Authorization", "DPoP token");
        MockHttpServletRequest twoProofs = dpopRequest("DPoP token", rs256);
        twoProofs.addHeader("DPoP", rs256);
        MockHttpServletRequest unreadableProof = dpopRequest("DPoP token", "not-a-jws");
        MockHttpServletRequest twoPartProof = dpopRequest("DPoP token", "e30.e30");
        MockHttpServletRequest unsignedProof = dpopRequest("DPoP token", proofWithAlgorithm("none"));

        for (MockHttpServletRequest request : List.of(withoutAuthorization, bearerScheme, missingProof, twoProofs,
                unreadableProof, twoPartProof, unsignedProof)) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            filter.doFilter(request, response, chain);

            assertThat(chain.getRequest())
                    .as("Spring Security answers other schemes, a missing or repeated proof (invalid_request) and "
                            + "a proof that is not a readable JWS (invalid_token or invalid_dpop_proof)")
                    .isSameAs(request);
            assertThat(response.getHeader("WWW-Authenticate")).isNull();
        }
    }

    private static void assertRefused(MockHttpServletResponse response, FilterChain chain) throws Exception {
        assertThat(((MockFilterChain) chain).getRequest()).as("the chain stops").isNull();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate")).isEqualTo(CHALLENGE);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentAsString()).contains("\"code\":\"UNAUTHORIZED\"");
    }

    private static MockHttpServletRequest dpopRequest(String authorization, String proof) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/open-finance/v1/consents");
        request.addHeader("Authorization", authorization);
        request.addHeader("DPoP", proof);
        return request;
    }

    private static String proofWithAlgorithm(String algorithm) {
        String header = "{\"typ\":\"dpop+jwt\",\"alg\":\"" + JWSAlgorithm.parse(algorithm).getName() + "\"}";
        return Base64URL.encode(header.getBytes(StandardCharsets.UTF_8))
                + "." + Base64URL.encode("{\"jti\":\"x\"}".getBytes(StandardCharsets.UTF_8))
                + "." + Base64URL.encode("signature".getBytes(StandardCharsets.UTF_8));
    }
}
