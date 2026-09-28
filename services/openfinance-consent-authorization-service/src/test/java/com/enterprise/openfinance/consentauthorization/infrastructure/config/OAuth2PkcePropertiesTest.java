package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class OAuth2PkcePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void rejectsCodeTtlAbove60Seconds() {
        runner.withPropertyValues("openfinance.security.oauth2.authorization-code-ttl=PT5M")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .hasMessageContaining("authorization-code-ttl");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"PT0S", "-PT1S", "PT61S"})
    void rejectsNonPositiveOrLongerCodeTtl(String ttl) {
        runner.withPropertyValues("openfinance.security.oauth2.authorization-code-ttl=" + ttl)
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void acceptsCodeTtlOfExactly60Seconds() {
        runner.withPropertyValues("openfinance.security.oauth2.authorization-code-ttl=PT60S")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(OAuth2PkceProperties.class).getAuthorizationCodeTtl())
                            .isEqualTo(Duration.ofSeconds(60));
                });
    }

    @Test
    void baseConfigurationDisablesTheEmbeddedServerAndCapsTheCodeTtl() {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    OAuth2PkceProperties properties = context.getBean(OAuth2PkceProperties.class);
                    assertThat(properties.isEmbeddedAuthorizationServerEnabled()).isFalse();
                    assertThat(properties.getAuthorizationCodeTtl()).isEqualTo(Duration.ofSeconds(60));
                    assertThat(properties.getClients()).isEmpty();
                });
    }

    @Test
    void bindsRegisteredClients() {
        runner.withPropertyValues(
                        "openfinance.security.oauth2.embedded-authorization-server-enabled=true",
                        "openfinance.security.oauth2.clients[0].client-id=mobile-app",
                        "openfinance.security.oauth2.clients[0].participant-id=TPP-01",
                        "openfinance.security.oauth2.clients[0].redirect-uris[0]=https://tpp.example/callback")
                .run(context -> {
                    OAuth2PkceProperties properties = context.getBean(OAuth2PkceProperties.class);
                    assertThat(properties.isEmbeddedAuthorizationServerEnabled()).isTrue();
                    assertThat(properties.getClients()).singleElement().satisfies(client -> {
                        assertThat(client.getClientId()).isEqualTo("mobile-app");
                        assertThat(client.getParticipantId()).isEqualTo("TPP-01");
                        assertThat(client.getRedirectUris()).containsExactly("https://tpp.example/callback");
                    });
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(OAuth2PkceProperties.class)
    static class PropertiesConfiguration {
    }
}
