package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.config.InternalSecurityProperties;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.security.NimbusHmacJwtAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.mock.env.MockEnvironment;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityConfigurationGuardTest {

    private static final Map<String, String> VALID = validConfiguration();

    /**
     * Every guarded key except jws-algorithms, whose base default is the FAPI 2.0 set PS256,ES256.
     */
    private static final List<String> KEYS_WITHOUT_DEFAULT = SecurityConfigurationGuard.REQUIRED_KEYS.stream()
            .filter(key -> !key.endsWith("jws-algorithms"))
            .toList();

    /**
     * Removes the OS environment so the base application.yml is evaluated exactly as a pod
     * without the external Secret would see it.
     */
    private static final ApplicationContextInitializer<ConfigurableApplicationContext> WITHOUT_OS_ENVIRONMENT =
            context -> context.getEnvironment().getPropertySources()
                    .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);

    /**
     * The internal JWT slice without the external Secret: the placeholder literal the lenient binder leaves behind
     * must stop the context. The guard is the only content check (secret fields carry no bind-time pattern, see
     * {@link SecretStartupFailureOutputTest}), so it is part of the slice.
     */
    @Test
    void failsWhenSecretsUnset() {
        new ApplicationContextRunner()
                .withInitializer(WITHOUT_OS_ENVIRONMENT)
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(InternalJwtConfiguration.class, SecurityConfigurationGuard.class)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(causeChainMessages(context.getStartupFailure()))
                            .contains("openfinance.internal.security.jwt-hmac-secret")
                            .doesNotContain("${OPENFINANCE_INTERNAL_JWT_HMAC_SECRET}");
                });
    }

    @Test
    void failsClosedWhenBaseConfigurationRunsWithoutExternalValues() {
        new ApplicationContextRunner()
                .withInitializer(WITHOUT_OS_ENVIRONMENT)
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(SecurityConfigurationGuard.class)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String messages = causeChainMessages(context.getStartupFailure());
                    assertThat(messages).contains(KEYS_WITHOUT_DEFAULT).contains("H2");
                    assertThat(messages).doesNotContain("jws-algorithms");
                });
    }

    @Test
    void acceptsCompleteExternallySuppliedConfiguration() {
        assertThatCode(() -> guard(environment(VALID)).verify()).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0} = [{1}]")
    @MethodSource("committedOrMissingValues")
    void failsOnPlaceholderLiteralAndRuntimeManagedValues(String key, String rejectedValue) {
        Map<String, String> values = new LinkedHashMap<>(VALID);
        if (rejectedValue == null) {
            values.remove(key);
        } else {
            values.put(key, rejectedValue);
        }
        SecurityConfigurationGuard guard = guard(environment(values));

        assertThatThrownBy(guard::verify)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(key)
                .satisfies(failure -> {
                    if (rejectedValue != null && !rejectedValue.isBlank()) {
                        assertThat(failure.getMessage()).doesNotContain(rejectedValue.strip());
                    }
                });
    }

    /**
     * A value that is otherwise valid but carries surrounding whitespace or a control character, as a Secret
     * created with {@code --from-file} or a wrapped {@code openssl rand -base64} does: refused, key named, value
     * never echoed.
     */
    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("valuesWithWhitespaceOrControlCharacters")
    void failsOnSurroundingWhitespaceAndControlCharacters(String key, String variant, String rejectedValue) {
        Map<String, String> values = new LinkedHashMap<>(VALID);
        values.put(key, rejectedValue);

        assertThatThrownBy(() -> guard(environment(values)).verify())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(key)
                .satisfies(failure -> assertThat(failure.getMessage()).doesNotContain(VALID.get(key)));
    }

    @Test
    void acceptsCommaSeparatedListsWithSpacesAfterTheSeparator() {
        Map<String, String> values = new LinkedHashMap<>(VALID);
        values.put("spring.security.oauth2.resourceserver.jwt.audiences", "consent-api, consent-api-secondary");

        assertThatCode(() -> guard(environment(values)).verify()).doesNotThrowAnyException();
    }

    @Test
    void failsOnH2OutsideLocalOrTestProfile() {
        MockEnvironment h2Url = environment(VALID);
        h2Url.setProperty("spring.datasource.url", "jdbc:h2:mem:consentauth");
        h2Url.setActiveProfiles("production");

        MockEnvironment h2Driver = environment(VALID);
        h2Driver.setProperty("spring.datasource.driver-class-name", "org.h2.Driver");

        Map<String, String> withoutDatasourceUrl = new LinkedHashMap<>(VALID);
        withoutDatasourceUrl.remove("spring.datasource.url");
        MockEnvironment embeddedFallback = environment(withoutDatasourceUrl);

        for (MockEnvironment environment : new MockEnvironment[]{h2Url, h2Driver, embeddedFallback}) {
            assertThatThrownBy(() -> guard(environment).verify())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("H2");
        }
    }

    @Test
    void allowsH2OnlyForLocalOrTestProfile() {
        for (String profile : new String[]{"local", "test"}) {
            MockEnvironment environment = environment(VALID);
            environment.setProperty("spring.datasource.url", "jdbc:h2:mem:consentauth");
            environment.setActiveProfiles(profile);

            assertThatCode(() -> guard(environment).verify()).doesNotThrowAnyException();
        }
    }

    static Stream<Arguments> committedOrMissingValues() {
        Stream.Builder<Arguments> cases = Stream.builder();
        for (String key : VALID.keySet()) {
            if (key.startsWith("spring.datasource")) {
                continue;
            }
            cases.add(Arguments.of(key, null));
            cases.add(Arguments.of(key, ""));
            cases.add(Arguments.of(key, "   "));
            cases.add(Arguments.of(key, "${OPENFINANCE_UNRESOLVED_VALUE}"));
            cases.add(Arguments.of(key, "value-${OPENFINANCE_UNRESOLVED_VALUE}"));
            cases.add(Arguments.of(key, "RUNTIME_MANAGED_VALUE"));
        }
        cases.add(Arguments.of("spring.security.oauth2.resourceserver.jwt.audiences",
                "consent-api,${OPENFINANCE_CA_OAUTH2_AUDIENCE}"));
        return cases.build();
    }

    static Stream<Arguments> valuesWithWhitespaceOrControlCharacters() {
        Stream.Builder<Arguments> cases = Stream.builder();
        for (String key : SecurityConfigurationGuard.REQUIRED_VALUES) {
            String valid = VALID.get(key);
            cases.add(Arguments.of(key, "trailing newline", valid + "\n"));
            cases.add(Arguments.of(key, "trailing CRLF", valid + "\r\n"));
            cases.add(Arguments.of(key, "leading space", " " + valid));
            cases.add(Arguments.of(key, "trailing space", valid + " "));
            cases.add(Arguments.of(key, "embedded line break", valid.substring(0, 4) + "\n" + valid.substring(4)));
            cases.add(Arguments.of(key, "embedded control character", valid.substring(0, 4) + "\u0007" + valid.substring(4)));
        }
        return cases.build();
    }

    private static Map<String, String> validConfiguration() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("openfinance.internal.security.jwt-hmac-secret", "externally-supplied-signing-material-0123456789");
        values.put("openfinance.internal.security.internal-username", "svc-consent-internal");
        values.put("openfinance.internal.security.internal-password", "externally-supplied-password");
        values.put("spring.security.oauth2.resourceserver.jwt.issuer-uri", "https://keycloak.example.test/realms/fapi");
        values.put("spring.security.oauth2.resourceserver.jwt.audiences", "consent-api");
        values.put("spring.security.oauth2.resourceserver.jwt.jws-algorithms", "PS256,ES256");
        values.put("openfinance.security.resource-server.required-scope", "consents");
        values.put("openfinance.security.resource-server.first-party-client-ids", "consent-portal");
        values.put("openfinance.security.resource-server.authorize-required-acr", "urn:openfinance:acr:sca");
        values.put("openfinance.tenancy.tenant-id", "LFI-001");
        values.put("spring.datasource.url", "jdbc:postgresql://postgres:5432/consent_authorization");
        return values;
    }

    private static MockEnvironment environment(Map<String, String> values) {
        MockEnvironment environment = new MockEnvironment();
        values.forEach(environment::setProperty);
        return environment;
    }

    private static SecurityConfigurationGuard guard(MockEnvironment environment) {
        return new SecurityConfigurationGuard(environment);
    }

    private static String causeChainMessages(Throwable failure) {
        StringBuilder messages = new StringBuilder();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            messages.append(current.getMessage()).append('\n');
        }
        return messages.toString();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(InternalSecurityProperties.class)
    @Import(NimbusHmacJwtAdapter.class)
    static class InternalJwtConfiguration {
    }
}
