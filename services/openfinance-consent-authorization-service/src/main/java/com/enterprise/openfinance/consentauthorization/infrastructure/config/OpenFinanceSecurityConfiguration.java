package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import com.enterprise.openfinance.consentauthorization.infrastructure.security.DpopProofAlgorithmFilter;
import com.enterprise.openfinance.consentauthorization.infrastructure.security.DpopProofAlgorithms;
import com.enterprise.openfinance.consentauthorization.infrastructure.security.OpenFinanceAccessDeniedHandler;
import com.enterprise.openfinance.consentauthorization.infrastructure.security.OpenFinanceAuthenticationEntryPoint;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.actuate.endpoint.web.WebServerNamespace;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.JwkSetUriJwtDecoderBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.AuthenticationEntryPointFailureHandler;
import org.springframework.security.web.authentication.AuthenticationFilter;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * Security filter chains for the consent service, ordered from the most specific path to a deny-by-default
 * fallback. The internal API chain ({@code /internal/**}, order 1) lives in
 * {@code InternalSecurityConfiguration}. The embedded authorization-server chain (order 3) exists only when that
 * server is enabled; otherwise {@code /oauth2/**} is denied like any other unmapped path. The management chain
 * (order 4) opens only the health and Prometheus endpoints and the {@code /livez} and {@code /readyz} probes.
 * <p>
 * {@code /open-finance/**} is a stateless OAuth 2.0 resource server that accepts only DPoP-bound JWTs
 * (RFC 9449) from the configured issuer and audience and requires the configured scope. The bearer token
 * resolver is disabled, so a token presented with the {@code Bearer} scheme is never resolved; Spring
 * Security 7 applies its DPoP authentication automatically for the {@code DPoP} scheme and validates the proof
 * ({@code typ}, {@code jwk}, {@code htm}, {@code htu}, {@code iat}, {@code jti}, {@code ath}) and the
 * {@code cnf.jkt} binding. Spring accepts every RSA and EC proof algorithm, so {@link DpopProofAlgorithmFilter}
 * runs first and refuses a proof signed with an algorithm outside {@code dpop-proof-algorithms} (FAPI 2.0: PS256
 * and ES256 by default). Every challenge advertises that configured set as {@code algs}.
 * <p>
 * Every 401 and 403 of the chain carries the consent API's JSON error body (README error contract, guardrails
 * catalog section 2.B) and a challenge with the OAuth error code only. Spring's DPoP authentication filter answers
 * token and proof failures with its own handler (no body, an {@code error_description} with decoder detail and a
 * fixed nine-algorithm {@code algs}); after the chain is built its failure handler is replaced with this chain's
 * entry point, and startup fails unless exactly one such filter exists, so a Spring upgrade that changes the
 * filter layout is caught at startup.
 * <p>
 * Residual risk (ADR-015 exception, XD-24): Spring's DPoP {@code jti} replay cache is per JVM and bounded to
 * 1000 entries, and no DPoP nonce is issued. Cross-pod replay protection relies on the gateway's DPoP
 * validation until a shared jti store exists.
 */
@Configuration(proxyBeanMethods = false)
public class OpenFinanceSecurityConfiguration {

    static final String OPEN_FINANCE_API = "/open-finance/**";

    @Bean
    @Order(2)
    public SecurityFilterChain openFinanceApiSecurityFilterChain(
            HttpSecurity http,
            ResourceServerAccessProperties access,
            ObjectMapper objectMapper
    ) throws Exception {
        DpopProofAlgorithms proofAlgorithms = DpopProofAlgorithms.of(access.dpopProofAlgorithms());
        OpenFinanceAuthenticationEntryPoint entryPoint =
                new OpenFinanceAuthenticationEntryPoint(objectMapper, proofAlgorithms);
        http
                .securityMatcher(OPEN_FINANCE_API)
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority(access.requiredAuthority()))
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .bearerTokenResolver(request -> null)
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(entryPoint))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(new OpenFinanceAccessDeniedHandler(objectMapper, proofAlgorithms)))
                .addFilterBefore(new DpopProofAlgorithmFilter(proofAlgorithms, entryPoint), AuthenticationFilter.class)
                .headers(Customizer.withDefaults());
        return answerDpopFailuresWith(entryPoint, http.build());
    }

    /**
     * Points the chain's only {@link AuthenticationFilter}, the one Spring Security's DPoP configurer adds, at the
     * given entry point.
     *
     * @throws IllegalStateException unless the chain holds exactly one {@link AuthenticationFilter}
     */
    static SecurityFilterChain answerDpopFailuresWith(AuthenticationEntryPoint entryPoint, SecurityFilterChain chain) {
        List<AuthenticationFilter> authenticationFilters = chain.getFilters().stream()
                .filter(AuthenticationFilter.class::isInstance)
                .map(AuthenticationFilter.class::cast)
                .toList();
        if (authenticationFilters.size() != 1) {
            throw new IllegalStateException("Expected exactly one DPoP AuthenticationFilter in the Open Finance API "
                    + "chain but found " + authenticationFilters.size() + "; check the Spring Security upgrade");
        }
        authenticationFilters.getFirst().setFailureHandler(new AuthenticationEntryPointFailureHandler(entryPoint));
        return chain;
    }

    /**
     * OAuth protocol endpoints of the embedded authorization server (non-production, ADR-015 exception only).
     * They carry no access token, so the chain permits them; the controls are the client registry, exact
     * redirect matching, PKCE and the consent binding in the authorization-code service.
     */
    @Bean
    @Order(3)
    @ConditionalOnProperty(
            prefix = "openfinance.security.oauth2",
            name = "embedded-authorization-server-enabled",
            havingValue = "true")
    public SecurityFilterChain embeddedAuthorizationServerFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/oauth2/authorize", "/oauth2/token")
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .headers(Customizer.withDefaults());
        return http.build();
    }

    /**
     * Actuator: only health and Prometheus are exposed, and only they are permitted. In production the actuator
     * runs on the management port, where {@link EndpointRequest} matches; on the server port it does not, so an
     * {@code /actuator/**} request there falls to the default-deny chain. The kubelet probes {@code /livez} and
     * {@code /readyz} are the health groups' additional paths on the server port. Anything else an endpoint
     * matcher claims is denied.
     */
    @Bean
    @Order(4)
    public SecurityFilterChain managementSecurityFilterChain(
            HttpSecurity http,
            ResourceServerAccessProperties access,
            ObjectMapper objectMapper
    ) throws Exception {
        http
                .securityMatcher(new OrRequestMatcher(
                        EndpointRequest.toAnyEndpoint(),
                        EndpointRequest.toAdditionalPaths(WebServerNamespace.SERVER, "health")))
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(EndpointRequest.to("health", "prometheus")).permitAll()
                        .requestMatchers(EndpointRequest.toAdditionalPaths(WebServerNamespace.SERVER, "health"))
                        .permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint(objectMapper, access)))
                .headers(Customizer.withDefaults());
        return http.build();
    }

    /**
     * Denies every request no other chain claims. ERROR dispatches stay permitted so a status the container
     * already chose (for example 400 for a rejected request) is rendered instead of being rewritten to 401.
     */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    public SecurityFilterChain defaultDenySecurityFilterChain(
            HttpSecurity http,
            ResourceServerAccessProperties access,
            ObjectMapper objectMapper
    ) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint(objectMapper, access)))
                .headers(Customizer.withDefaults());
        return http.build();
    }

    /**
     * Spring Boot applies {@code spring.security.oauth2.resourceserver.jwt.jws-algorithms} only to a
     * {@code jwk-set-uri} decoder; its {@code issuer-uri} decoder would otherwise accept every algorithm of the
     * published key type (RS256 included for an RSA key). This customizer applies the configured algorithms to
     * both and fails startup on an unknown algorithm name.
     */
    @Bean
    public JwkSetUriJwtDecoderBuilderCustomizer configuredJwsAlgorithms(OAuth2ResourceServerProperties properties) {
        List<SignatureAlgorithm> algorithms = properties.getJwt().getJwsAlgorithms().stream()
                .map(OpenFinanceSecurityConfiguration::signatureAlgorithm)
                .toList();
        if (algorithms.isEmpty()) {
            throw new IllegalStateException(
                    "spring.security.oauth2.resourceserver.jwt.jws-algorithms must name at least one algorithm");
        }
        return builder -> builder.jwsAlgorithms(configured -> {
            configured.clear();
            configured.addAll(algorithms);
        });
    }

    private static OpenFinanceAuthenticationEntryPoint entryPoint(
            ObjectMapper objectMapper,
            ResourceServerAccessProperties access
    ) {
        return new OpenFinanceAuthenticationEntryPoint(objectMapper, DpopProofAlgorithms.of(access.dpopProofAlgorithms()));
    }

    private static SignatureAlgorithm signatureAlgorithm(String name) {
        SignatureAlgorithm algorithm = SignatureAlgorithm.from(name.strip());
        if (algorithm == null) {
            throw new IllegalStateException(
                    "spring.security.oauth2.resourceserver.jwt.jws-algorithms contains an unsupported algorithm");
        }
        return algorithm;
    }
}
