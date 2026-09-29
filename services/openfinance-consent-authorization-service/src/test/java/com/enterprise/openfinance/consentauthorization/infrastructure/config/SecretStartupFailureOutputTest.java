package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import com.enterprise.openfinance.consentauthorization.Application;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * No secrets in logs (outbox HLD section 18.3, DDD principles section 7 item 6): when the real application refuses
 * a secret it has been given, the startup failure names the offending key and never prints the value. Spring
 * Boot's bind-validation failure report prints a rejected field value verbatim, so a content constraint on a
 * secret-bearing property would put the key on stdout on every crash-loop restart.
 * <p>
 * Each case starts the real {@link Application} with the test profile and one refused secret: a value ending in a
 * newline (as {@code kubectl create secret --from-file} or {@code openssl rand -base64} produce) or one containing
 * the {@code ${} placeholder prefix.
 */
@ExtendWith(OutputCaptureExtension.class)
class SecretStartupFailureOutputTest {

    private static final String[] SECRET_KEYS = {
            "openfinance.internal.security.jwt-hmac-secret",
            "openfinance.internal.security.internal-username",
            "openfinance.internal.security.internal-password"
    };

    static Stream<Arguments> refusedSecrets() {
        return Stream.of(SECRET_KEYS).flatMap(key -> Stream.of(
                Arguments.of(key, "newline-terminated", distinctiveSecret() + "\n"),
                Arguments.of(key, "placeholder prefix", distinctiveSecret() + "${" + distinctiveSecret())));
    }

    @ParameterizedTest(name = "{0} ({1})")
    @MethodSource("refusedSecrets")
    void startupFailureNamesTheKeyButNeverPrintsTheSecret(
            String key,
            String variant,
            String secret,
            CapturedOutput output
    ) {
        SpringApplication application = new SpringApplication(Application.class);
        application.setAdditionalProfiles("test");

        Throwable failure = catchThrowable(() -> application.run(
                "--server.port=0",
                "--spring.main.banner-mode=off",
                "--" + key + "=" + secret).close());

        assertThat(failure).as("the service must refuse the secret").isNotNull();
        String secretMaterial = secret.strip();
        assertThat(output.getAll())
                .as("the failure report never prints the secret")
                .doesNotContain(secretMaterial.substring(0, 20));
        assertThat(causeChainMessages(failure))
                .as("the exception messages never carry the secret")
                .doesNotContain(secretMaterial.substring(0, 20));
        assertThat(output.getAll()).as("the failure report names the key").contains(key);
    }

    /**
     * At least 32 bytes, so the internal JWT adapter's length check accepts it and only the content rules apply.
     */
    private static String distinctiveSecret() {
        return "SeCrEt" + UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "");
    }

    private static String causeChainMessages(Throwable failure) {
        StringBuilder messages = new StringBuilder();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            messages.append(current.getMessage()).append('\n');
        }
        return messages.toString();
    }
}
