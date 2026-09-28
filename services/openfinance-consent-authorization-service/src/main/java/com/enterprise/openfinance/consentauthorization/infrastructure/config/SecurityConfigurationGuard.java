package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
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
 * and {@code test} profiles. Failure messages name the offending keys only and never echo values.
 */
@Component
public class SecurityConfigurationGuard implements InitializingBean {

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

    private final Environment environment;
    private final Binder binder;

    public SecurityConfigurationGuard(Environment environment) {
        this.environment = environment;
        this.binder = Binder.get(environment);
    }

    @Override
    public void afterPropertiesSet() {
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
            failures.add("these keys are missing, blank, an unresolved ${...} placeholder or a RUNTIME_MANAGED "
                    + "marker and must be supplied from the runtime environment or the external secret store: "
                    + unsuppliedKeys);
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
                && !value.contains(PLACEHOLDER_PREFIX)
                && !value.strip().startsWith(RUNTIME_MANAGED_MARKER);
    }
}
