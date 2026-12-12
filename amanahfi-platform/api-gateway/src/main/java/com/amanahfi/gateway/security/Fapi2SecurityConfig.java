package com.amanahfi.gateway.security;

import com.amanahfi.gateway.GatewayRouteProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoders;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.header.ReferrerPolicyServerHttpHeadersWriter;
import org.springframework.security.web.server.header.XFrameOptionsServerHttpHeadersWriter;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * FAPI 2.0 Security Configuration for AmanahFi API Gateway.
 *
 * Implements Financial-grade API (FAPI) 2.0 Security Profile:
 * - OAuth 2.1 with PKCE mandatory
 * - DPoP (Demonstration of Proof of Possession) proof verification (RFC 9449)
 * - TLS 1.2+ enforcement
 * - Comprehensive security headers and rate limiting
 */
@Configuration
@EnableWebFluxSecurity
@EnableConfigurationProperties({DPoPProperties.class, GatewayRouteProperties.class})
public class Fapi2SecurityConfig {

    @Value("${gateway.cors.allowed-origin-patterns:}")
    private String allowedOriginPatterns;

    @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri:}")
    private String jwtIssuerUri;

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(
            ServerHttpSecurity http,
            DPoPTokenValidator dPoPTokenValidator,
            DPoPProperties dPoPProperties,
            ReactiveJwtDecoder jwtDecoder,
            Environment environment,
            ApplicationEventPublisher eventPublisher,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {

        if (dPoPProperties.isRequireNonce()
                && !environment.acceptsProfiles(Profiles.of("test", "local"))
                && (dPoPProperties.getNonceSecret() == null || dPoPProperties.getNonceSecret().isBlank())) {
            throw new IllegalStateException("gateway.dpop.nonce-secret (DPOP_NONCE_SECRET) must be configured when DPOP_REQUIRE_NONCE=true");
        }

        RateLimitingFilter rateLimitingFilter = new RateLimitingFilter();
        IslamicBankingSecurityFilter islamicBankingFilter = new IslamicBankingSecurityFilter();
        MeterRegistry meterRegistry = meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new);
        DPoPValidationFilter dPoPValidationFilter = new DPoPValidationFilter(
                dPoPTokenValidator, dPoPProperties, Clock.systemUTC(), eventPublisher, meterRegistry);
        PkceValidationFilter pkceValidationFilter = new PkceValidationFilter();

        ServerHttpSecurity httpBuilder = http
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .csrf(csrf -> csrf.requireCsrfProtectionMatcher(statelessApiCsrfProtectionMatcher()))
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable());

        if (!environment.acceptsProfiles(Profiles.of("test", "local"))) {
            httpBuilder = httpBuilder.redirectToHttps(redirect -> redirect
                    .httpsRedirectWhen(exchange -> {
                        String scheme = exchange.getRequest().getURI().getScheme();
                        return !"https".equalsIgnoreCase(scheme);
                    }));
        }

        return httpBuilder
                .headers(headers -> headers
                        .frameOptions(frameOptions -> frameOptions.mode(XFrameOptionsServerHttpHeadersWriter.Mode.DENY))
                        .contentTypeOptions(Customizer.withDefaults())
                        .hsts(hsts -> hsts
                                .includeSubdomains(true)
                                .maxAge(Duration.ofDays(365))
                                .preload(true))
                        .referrerPolicy(referrerPolicy -> referrerPolicy
                                .policy(ReferrerPolicyServerHttpHeadersWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .bearerTokenConverter(dpopAwareBearerTokenConverter())
                        .jwt(jwt -> jwt
                                .jwtAuthenticationConverter(
                                        new ReactiveJwtAuthenticationConverterAdapter(jwtAuthenticationConverter()))
                                .jwtDecoder(jwtDecoder)
                        )
                        .authenticationEntryPoint(authenticationEntryPoint())
                        .accessDeniedHandler((exchange, denied) -> {
                            exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
                            return exchange.getResponse().setComplete();
                        })
                )
                .authorizeExchange(authz -> authz
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers("/actuator/health", "/actuator/info").permitAll()
                        .pathMatchers("/actuator/auditevents").permitAll()
                        .pathMatchers("/oauth2/**", "/.well-known/**").permitAll()
                        .pathMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .pathMatchers("/api/v1/murabaha/**").authenticated()
                        .pathMatchers("/api/v1/accounts/**").authenticated()
                        .pathMatchers("/api/v1/payments/high-value/**").hasAuthority("SCOPE_high-value")
                        .pathMatchers("/api/v1/payments/**").authenticated()
                        .pathMatchers("/api/v1/customers/**").authenticated()
                        .pathMatchers("/api/v1/compliance/**").authenticated()
                        .pathMatchers("/api/v1/admin/**").hasAuthority("SCOPE_admin")
                        .anyExchange().authenticated()
                )
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint())
                        .accessDeniedHandler((exchange, denied) -> {
                            exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
                            return exchange.getResponse().setComplete();
                        })
                )
                .addFilterAt(pkceValidationFilter, SecurityWebFiltersOrder.FIRST)
                .addFilterAfter(rateLimitingFilter, SecurityWebFiltersOrder.FIRST)
                .addFilterAfter(islamicBankingFilter, SecurityWebFiltersOrder.FIRST)
                .addFilterBefore(dPoPValidationFilter, SecurityWebFiltersOrder.AUTHENTICATION)
                .addFilterBefore(corsSchemeNormalizationFilter(environment, dPoPProperties), SecurityWebFiltersOrder.CORS)
                .build();
    }

    @Bean
    public ServerWebExchangeMatcher statelessApiCsrfProtectionMatcher() {
        Set<HttpMethod> safeMethods = Set.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.TRACE, HttpMethod.OPTIONS);
        return exchange -> {
            HttpMethod method = exchange.getRequest().getMethod();
            if (method != null && safeMethods.contains(method)) {
                return ServerWebExchangeMatcher.MatchResult.notMatch();
            }
            String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
            if (authHeader != null && (authHeader.regionMatches(true, 0, "DPoP ", 0, 5)
                    || authHeader.regionMatches(true, 0, "Bearer ", 0, 7))) {
                String token = authHeader.substring(authHeader.indexOf(' ') + 1).trim();
                if (!token.isEmpty()) {
                    return ServerWebExchangeMatcher.MatchResult.notMatch();
                }
            }
            return ServerWebExchangeMatcher.MatchResult.match();
        };
    }

    @Bean
    public ServerAuthenticationConverter dpopAwareBearerTokenConverter() {
        ServerBearerTokenAuthenticationConverter delegate = new ServerBearerTokenAuthenticationConverter();
        return exchange -> {
            String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
            if (authHeader != null && authHeader.regionMatches(true, 0, "DPoP ", 0, 5)) {
                String token = authHeader.substring(5).trim();
                return token.isEmpty() ? Mono.empty() : Mono.just(new BearerTokenAuthenticationToken(token));
            }
            return delegate.convert(exchange);
        };
    }

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setPrincipalClaimName("sub");
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            List<String> scopes = jwt.getClaimAsStringList("scope");
            return scopes != null
                    ? scopes.stream()
                            .map(scope -> "SCOPE_" + scope)
                            .map(org.springframework.security.core.authority.SimpleGrantedAuthority::new)
                            .collect(java.util.stream.Collectors.toList())
                    : java.util.Collections.emptyList();
        });
        return converter;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        if (allowedOriginPatterns != null && !allowedOriginPatterns.isBlank()) {
            configuration.setAllowedOriginPatterns(Arrays.stream(allowedOriginPatterns.split("\\s*,\\s*"))
                    .filter(pattern -> !pattern.isBlank())
                    .toList());
        } else {
            configuration.setAllowedOriginPatterns(List.of());
        }

        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList(
                "Authorization",
                "Content-Type",
                "X-Requested-With",
                "DPoP",
                "X-Client-ID",
                "X-Request-ID",
                "X-Correlation-ID",
                "X-Request-Signature"
        ));

        configuration.setExposedHeaders(Arrays.asList(
                "X-RateLimit-Remaining",
                "X-RateLimit-Reset",
                "DPoP-Nonce",
                "X-Request-Signature-Required",
                "X-Islamic-Banking",
                "X-Sharia-Compliant",
                "X-Regulatory-Compliance"
        ));

        configuration.setAllowCredentials(true);
        configuration.setMaxAge(Duration.ofHours(1));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    @Bean
    public org.springframework.boot.actuate.audit.AuditEventRepository auditEventRepository() {
        return new org.springframework.boot.actuate.audit.InMemoryAuditEventRepository();
    }

    @Bean
    public ReactiveJwtDecoder jwtDecoder(Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("test", "local"))) {
            return token -> Mono.error(new OAuth2AuthenticationException(
                    new OAuth2Error("invalid_token", "Invalid access token", null)));
        }

        if (jwtIssuerUri == null || jwtIssuerUri.isBlank()) {
            throw new IllegalStateException("spring.security.oauth2.resourceserver.jwt.issuer-uri (OAUTH2_ISSUER_URI) must be configured");
        }

        return ReactiveJwtDecoders.fromIssuerLocation(jwtIssuerUri);
    }

    private WebFilter corsSchemeNormalizationFilter(Environment environment, DPoPProperties dPoPProperties) {
        return (exchange, chain) -> {
            if (!environment.acceptsProfiles(Profiles.of("test", "local"))) {
                return chain.filter(exchange);
            }

            String origin = exchange.getRequest().getHeaders().getOrigin();
            if (origin == null || exchange.getRequest().getURI().getScheme() != null) {
                return chain.filter(exchange);
            }

            URI requestUri = exchange.getRequest().getURI();
            String rawPath = requestUri.getRawPath() != null ? requestUri.getRawPath() : "/";
            String rawQuery = requestUri.getRawQuery();
            String baseUrl = (dPoPProperties.getPublicBaseUrl() != null && !dPoPProperties.getPublicBaseUrl().isBlank())
                    ? dPoPProperties.getPublicBaseUrl().replaceAll("/+$", "")
                    : origin;

            StringBuilder uriBuilder = new StringBuilder(baseUrl).append(rawPath);
            if (rawQuery != null && !rawQuery.isBlank()) {
                uriBuilder.append('?').append(rawQuery);
            }
            URI normalized = URI.create(uriBuilder.toString());

            return chain.filter(new org.springframework.web.server.ServerWebExchangeDecorator(exchange) {
                @Override
                public org.springframework.http.server.reactive.ServerHttpRequest getRequest() {
                    return new org.springframework.http.server.reactive.ServerHttpRequestDecorator(exchange.getRequest()) {
                        @Override
                        public URI getURI() {
                            return normalized;
                        }
                    };
                }
            });
        };
    }

    private ServerAuthenticationEntryPoint authenticationEntryPoint() {
        return (exchange, ex) -> {
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            exchange.getResponse().getHeaders().add(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);

            String errorMessage = ex != null && ex.getMessage() != null ? ex.getMessage() : "Unauthorized";
            String errorCode = "unauthorized";

            if (ex instanceof OAuth2AuthenticationException oauth2Exception && oauth2Exception.getError() != null) {
                errorCode = oauth2Exception.getError().getErrorCode();
                if (oauth2Exception.getError().getDescription() != null) {
                    errorMessage = oauth2Exception.getError().getDescription();
                }
            }
            String body = """
                    {
                        "error": "%s",
                        "error_description": "%s",
                        "timestamp": "%s"
                    }
                    """.formatted(errorCode, errorMessage.replace("\"", "'"), Instant.now().toString());

            DataBuffer buffer = exchange.getResponse().bufferFactory()
                    .wrap(body.getBytes(StandardCharsets.UTF_8));
            return exchange.getResponse().writeWith(Mono.just(buffer));
        };
    }
}
