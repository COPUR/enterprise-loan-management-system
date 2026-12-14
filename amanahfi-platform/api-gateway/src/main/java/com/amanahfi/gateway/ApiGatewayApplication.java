package com.amanahfi.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

/**
 * AmanahFi API Gateway Application.
 *
 * FAPI 2.0 compliant API Gateway for Islamic Finance Platform with RFC 9449 DPoP proof verification.
 */
@SpringBootApplication
public class ApiGatewayApplication {

    @Value("${gateway.cors.allowed-origin-patterns:}")
    private String allowedOriginPatterns;

    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }

    @Bean
    public RouteLocator customRouteLocator(RouteLocatorBuilder builder, GatewayRouteProperties routes) {
        String onboardingUri = requireRouteUri("onboarding", routes.getOnboardingUri());
        String accountsUri = requireRouteUri("accounts", routes.getAccountsUri());
        String paymentsUri = requireRouteUri("payments", routes.getPaymentsUri());
        String murabahaUri = requireRouteUri("murabaha", routes.getMurabahaUri());
        String complianceUri = requireRouteUri("compliance", routes.getComplianceUri());
        String oauthUri = requireRouteUri("oauth", routes.getOauthUri());
        String adminUri = requireRouteUri("admin", routes.getAdminUri());

        return builder.routes()
                .route("onboarding-service", r -> r
                        .path("/api/v1/customers/**")
                        .filters(f -> f
                                .circuitBreaker(config -> config
                                        .setName("onboarding-cb")
                                        .setFallbackUri("forward:/fallback/customers"))
                                .retry(retryConfig -> retryConfig
                                        .setRetries(3)
                                        .setMethods(HttpMethod.GET)
                                        .setBackoff(Duration.ofSeconds(1), Duration.ofSeconds(5), 2, false))
                                .addRequestHeader("X-Gateway", "AmanahFi-Gateway")
                                .addRequestHeader("X-Islamic-Banking", "true")
                                .removeRequestHeader("X-Internal-Secret"))
                        .uri(onboardingUri))
                .route("accounts-service", r -> r
                        .path("/api/v1/accounts/**")
                        .filters(f -> f
                                .circuitBreaker(config -> config
                                        .setName("accounts-cb")
                                        .setFallbackUri("forward:/fallback/accounts"))
                                .retry(retryConfig -> retryConfig
                                        .setRetries(3)
                                        .setMethods(HttpMethod.GET))
                                .addRequestHeader("X-Gateway", "AmanahFi-Gateway")
                                .addRequestHeader("X-Multi-Currency", "true")
                                .addRequestHeader("X-CBDC-Enabled", "true"))
                        .uri(accountsUri))
                .route("payments-service", r -> r
                        .path("/api/v1/payments/**")
                        .filters(f -> f
                                .circuitBreaker(config -> config
                                        .setName("payments-cb")
                                        .setFallbackUri("forward:/fallback/payments"))
                                .retry(retryConfig -> retryConfig
                                        .setRetries(2)
                                        .setMethods(HttpMethod.GET))
                                .addRequestHeader("X-Gateway", "AmanahFi-Gateway")
                                .addRequestHeader("X-CBDC-Settlement", "true")
                                .addRequestHeader("X-Islamic-Payment", "true"))
                        .uri(paymentsUri))
                .route("murabaha-service", r -> r
                        .path("/api/v1/murabaha/**")
                        .filters(f -> f
                                .circuitBreaker(config -> config
                                        .setName("murabaha-cb")
                                        .setFallbackUri("forward:/fallback/murabaha"))
                                .retry(retryConfig -> retryConfig
                                        .setRetries(3)
                                        .setMethods(HttpMethod.GET))
                                .addRequestHeader("X-Gateway", "AmanahFi-Gateway")
                                .addRequestHeader("X-Islamic-Finance", "true")
                                .addRequestHeader("X-Sharia-Compliant", "true"))
                        .uri(murabahaUri))
                .route("compliance-service", r -> r
                        .path("/api/v1/compliance/**")
                        .filters(f -> f
                                .circuitBreaker(config -> config
                                        .setName("compliance-cb")
                                        .setFallbackUri("forward:/fallback/compliance"))
                                .retry(retryConfig -> retryConfig
                                        .setRetries(3)
                                        .setMethods(HttpMethod.GET))
                                .addRequestHeader("X-Gateway", "AmanahFi-Gateway")
                                .addRequestHeader("X-AML-Enabled", "true")
                                .addRequestHeader("X-Regulatory-Compliance", "CBUAE,VARA"))
                        .uri(complianceUri))
                .route("oauth-server", r -> r
                        .path("/oauth2/**", "/.well-known/**")
                        .filters(f -> f
                                .addRequestHeader("X-Gateway", "AmanahFi-Gateway")
                                .addRequestHeader("X-FAPI-Compliant", "true"))
                        .uri(oauthUri))
                .route("admin-service", r -> r
                        .path("/api/v1/admin/**")
                        .filters(f -> f
                                .circuitBreaker(config -> config
                                        .setName("admin-cb")
                                        .setFallbackUri("forward:/fallback/admin"))
                                .addRequestHeader("X-Gateway", "AmanahFi-Gateway")
                                .addRequestHeader("X-Admin-Access", "true")
                                .addRequestHeader("X-Enhanced-Security", "required"))
                        .uri(adminUri))
                .route("high-value-payments", r -> r
                        .path("/api/v1/payments/high-value/**")
                        .filters(f -> f
                                .circuitBreaker(config -> config
                                        .setName("high-value-cb")
                                        .setFallbackUri("forward:/fallback/high-value"))
                                .addRequestHeader("X-Gateway", "AmanahFi-Gateway")
                                .addRequestHeader("X-High-Value", "true")
                                .addRequestHeader("X-Enhanced-Monitoring", "true")
                                .addRequestHeader("X-Signature-Required", "true"))
                        .uri(paymentsUri))
                .build();
    }

    private static String requireRouteUri(String routeName, String uri) {
        if (uri == null || uri.isBlank()) {
            throw new IllegalStateException(
                    "Required gateway route URI is not configured for route: " + routeName);
        }
        return uri.trim();
    }

    @Bean
    @Profile("!test & !local")
    public CorsWebFilter corsWebFilter() {
        CorsConfiguration corsConfig = new CorsConfiguration();
        if (allowedOriginPatterns != null && !allowedOriginPatterns.isBlank()) {
            corsConfig.setAllowedOriginPatterns(Arrays.stream(allowedOriginPatterns.split("\\s*,\\s*"))
                    .filter(pattern -> !pattern.isBlank())
                    .toList());
        } else {
            corsConfig.setAllowedOriginPatterns(List.of());
        }

        corsConfig.setMaxAge(Duration.ofHours(1));
        corsConfig.setAllowCredentials(true);
        corsConfig.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        corsConfig.setAllowedHeaders(Arrays.asList(
                "Authorization",
                "Content-Type",
                "X-Requested-With",
                "X-Client-ID",
                "X-Request-ID",
                "X-Correlation-ID",
                "DPoP",
                "X-Request-Signature"
        ));
        corsConfig.setExposedHeaders(Arrays.asList(
                "X-RateLimit-Remaining",
                "X-RateLimit-Reset",
                "DPoP-Nonce",
                "X-Request-Signature-Required",
                "X-Islamic-Banking",
                "X-Sharia-Compliant"
        ));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", corsConfig);

        return new CorsWebFilter(source);
    }
}
