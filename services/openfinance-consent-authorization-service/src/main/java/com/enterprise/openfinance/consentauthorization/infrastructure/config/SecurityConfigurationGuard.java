package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Refuses to start the service when security-relevant configuration is missing or still carries a
 * repository-committed value.
 * <p>
 * Spring Boot binds configuration properties leniently: an unresolvable {@code ${VAR}} placeholder is kept as
 * literal text instead of failing startup. This guard closes that gap for the internal credentials, the
 * resource-server identity settings and the tenant, and it refuses an H2 datasource outside the {@code local}
 * and {@code test} profiles.
 * <p>
 * It is the only content check for secret-bearing values (outbox HLD section 18.3, DDD principles section 7
 * item 6): a value is refused when it is missing or blank, contains an unresolved {@code ${} placeholder, starts
 * with the {@code RUNTIME_MANAGED} marker, has leading or trailing whitespace (a Secret created with
 * {@code --from-file} or a wrapped {@code openssl rand -base64} ends in a newline) or contains a control
 * character. Failure messages name the offending keys only and never echo values; bind-time field constraints
 * cannot give that guarantee, because Spring Boot's failure report prints the rejected value.
 * <p>
 * The check runs as a {@link BeanFactoryPostProcessor}, before any bean is created, so no secret consumer (the
 * configuration-properties binding, the internal credential adapter behind the servlet filters that start with the
 * web server, the JWT adapter) ever sees a refused value.
 */
@Component
public class SecurityConfigurationGuard implements BeanFactoryPostProcessor, EnvironmentAware {

    static final List<String> REQUIRED_VALUES = List.of(
            "openfinance.internal.security.jwt-hmac-secret",
            "openfinance.internal.security.internal-username",
            "openfinance.internal.security.internal-password",
            "spring.security.oauth2.resourceserver.jwt.issuer-uri",
            "openfinance.security.resource-server.required-scope",
            "openfinance.tenancy.tenant-id"
    );

    static final List<String> REQUIRED_LISTS = List.of(
            "spring.security.oauth2.resourceserver.jwt.audiences",
            "spring.security.oauth2.resourceserver.jwt.jws-algorithms",
            "openfinance.security.resource-server.first-party-client-ids",
            "openfinance.security.resource-server.authorize-required-acr"
    );

    static final List<String> REQUIRED_KEYS = Stream.concat(REQUIRED_VALUES.stream(), REQUIRED_LISTS.stream())
            .toList();

    private static final String RUNTIME_MANAGED_MARKER = "RUNTIME_MANAGED";
    private static final String PLACEHOLDER_PREFIX = "${";
    private static final String H2_DRIVER = "org.h2.Driver";

    private Environment environment;
    private Binder binder;

    /**
     * Used by the container, which supplies the environment through {@link #setEnvironment(Environment)}: a
     * post-processor is created before constructor autowiring is available.
     */
    public SecurityConfigurationGuard() {
    }

    SecurityConfigurationGuard(Environment environment) {
        setEnvironment(environment);
    }

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
        this.binder = Binder.get(environment);
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        verify();
    }

    /**
     * Fails with an {@link IllegalStateException} that names the offending keys, never their values.
     */
    void verify() {
        List<String> failures = new ArrayList<>();

        List<String> unsuppliedKeys = new ArrayList<>();
        for (String key : REQUIRED_VALUES) {
            if (!isExternallySupplied(binder.bind(key, Bindable.of(String.class)).orElse(null))) {
                unsuppliedKeys.add(key);
            }
        }
        for (String key : REQUIRED_LISTS) {
            List<String> values = binder.bind(key, Bindable.listOf(String.class)).orElse(List.of());
            if (values.isEmpty() || !values.stream().allMatch(SecurityConfigurationGuard::isExternallySupplied)) {
                unsuppliedKeys.add(key);
            }
        }
        if (!unsuppliedKeys.isEmpty()) {
            failures.add("these keys are missing or blank, contain an unresolved ${...} placeholder, a "
                    + "RUNTIME_MANAGED marker, leading or trailing whitespace or a control character, and must be "
                    + "supplied from the runtime environment or the external secret store: " + unsuppliedKeys);
        }

        if (usesH2Datasource() && !environment.acceptsProfiles(Profiles.of("local", "test"))) {
            failures.add("an H2 datasource is only permitted with the 'local' or 'test' profile; "
                    + "deployed profiles require PostgreSQL");
        }

        if (!failures.isEmpty()) {
            throw new IllegalStateException("Refusing to start with an unsafe security configuration: "
                    + String.join("; ", failures));
        }
    }

    private boolean usesH2Datasource() {
        String url = binder.bind("spring.datasource.url", Bindable.of(String.class)).orElse(null);
        String driver = binder.bind("spring.datasource.driver-class-name", Bindable.of(String.class)).orElse(null);
        if (StringUtils.startsWithIgnoreCase(url, "jdbc:h2:") || (driver != null && driver.startsWith("org.h2."))) {
            return true;
        }
        // Without a URL, Boot falls back to an embedded database when H2 is on the classpath.
        return !StringUtils.hasText(url) && ClassUtils.isPresent(H2_DRIVER, getClass().getClassLoader());
    }

    private static boolean isExternallySupplied(String value) {
        return StringUtils.hasText(value)
                && value.equals(value.strip())
                && value.chars().noneMatch(Character::isISOControl)
                && !value.contains(PLACEHOLDER_PREFIX)
                && !value.startsWith(RUNTIME_MANAGED_MARKER);
    }
}
