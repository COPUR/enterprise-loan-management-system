package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

    private static OAuth2ResourceServerProperties properties(List<String> algorithms) {
        OAuth2ResourceServerProperties properties = new OAuth2ResourceServerProperties();
        properties.getJwt().setJwsAlgorithms(algorithms);
        return properties;
    }
}
