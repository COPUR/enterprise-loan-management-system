package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFilter;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class OpenFinanceSecurityConfigurationTest {

    private final OpenFinanceSecurityConfiguration configuration = new OpenFinanceSecurityConfiguration();

    @Test
    @SuppressWarnings("unchecked")
    void replacesDiscoveredAlgorithmsWithConfiguredOnes() {
        NimbusJwtDecoder.JwkSetUriJwtDecoderBuilder builder = mock(NimbusJwtDecoder.JwkSetUriJwtDecoderBuilder.class);

        configuration.configuredJwsAlgorithms(properties(List.of("PS256", " ES256 "))).customize(builder);

        ArgumentCaptor<Consumer<Set<SignatureAlgorithm>>> captor = ArgumentCaptor.forClass(Consumer.class);
        verify(builder).jwsAlgorithms(captor.capture());
        Set<SignatureAlgorithm> algorithms = new HashSet<>(Set.of(SignatureAlgorithm.RS256));
        captor.getValue().accept(algorithms);
        assertThat(algorithms).containsExactlyInAnyOrder(SignatureAlgorithm.PS256, SignatureAlgorithm.ES256);
    }

    @Test
    void failsStartupWithoutAnyAlgorithm() {
        assertThatThrownBy(() -> configuration.configuredJwsAlgorithms(properties(List.of())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("jws-algorithms");
    }

    @Test
    void failsStartupOnSymmetricOrUnknownAlgorithm() {
        for (String algorithm : List.of("HS256", "none", "${OPENFINANCE_CA_OAUTH2_JWS_ALGORITHMS}")) {
            assertThatThrownBy(() -> configuration.configuredJwsAlgorithms(properties(List.of("PS256", algorithm))))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("unsupported algorithm");
        }
    }

    @Test
    void answersDpopAuthenticationFailuresWithTheChainEntryPoint() throws Exception {
        AuthenticationFilter dpopFilter = rejectingAuthenticationFilter();
        AuthenticationEntryPoint entryPoint = (request, response, failure) -> response.setStatus(499);

        OpenFinanceSecurityConfiguration.answerDpopFailuresWith(
                entryPoint, new DefaultSecurityFilterChain(AnyRequestMatcher.INSTANCE, dpopFilter));
        MockHttpServletResponse response = new MockHttpServletResponse();
        dpopFilter.doFilter(new MockHttpServletRequest("POST", "/open-finance/v1/consents"), response,
                new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(499);
    }

    /**
     * Fitness check against a Spring Security upgrade that adds, removes or duplicates the DPoP filter: startup
     * fails rather than leaving token and proof failures with an empty body.
     */
    @Test
    void failsStartupUnlessTheChainHoldsExactlyOneAuthenticationFilter() {
        AuthenticationEntryPoint entryPoint = (request, response, failure) -> response.setStatus(401);

        assertThatThrownBy(() -> OpenFinanceSecurityConfiguration.answerDpopFailuresWith(
                entryPoint, new DefaultSecurityFilterChain(AnyRequestMatcher.INSTANCE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("found 0");
        assertThatThrownBy(() -> OpenFinanceSecurityConfiguration.answerDpopFailuresWith(
                entryPoint, new DefaultSecurityFilterChain(AnyRequestMatcher.INSTANCE,
                        rejectingAuthenticationFilter(), rejectingAuthenticationFilter())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("found 2");
    }

    private static AuthenticationFilter rejectingAuthenticationFilter() {
        AuthenticationManager rejectEverything = authentication -> {
            throw new BadCredentialsException("rejected");
        };
        return new AuthenticationFilter(
                rejectEverything, request -> new TestingAuthenticationToken("caller", "credentials"));
    }

    private static OAuth2ResourceServerProperties properties(List<String> algorithms) {
        OAuth2ResourceServerProperties properties = new OAuth2ResourceServerProperties();
        properties.getJwt().setJwsAlgorithms(algorithms);
        return properties;
    }
}
