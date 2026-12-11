package com.amanahfi.gateway.security;

import com.amanahfi.gateway.ApiGatewayApplication;
import com.amanahfi.gateway.GatewayRouteProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Fapi2SecurityConfigTest {

    @Test
    void extractsAccessTokenFromBothDpopAndBearerAuthorizationSchemes() {
        Fapi2SecurityConfig config = new Fapi2SecurityConfig();
        var converter = config.dpopAwareBearerTokenConverter();

        MockServerWebExchange dpopExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/payments")
                        .header("Authorization", "DPoP my-dpop-access-token")
                        .build()
        );
        var dpopAuth = converter.convert(dpopExchange).block();
        assertThat(dpopAuth).isInstanceOf(BearerTokenAuthenticationToken.class);
        assertThat(((BearerTokenAuthenticationToken) dpopAuth).getToken()).isEqualTo("my-dpop-access-token");

        MockServerWebExchange bearerExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/payments")
                        .header("Authorization", "Bearer my-bearer-token")
                        .build()
        );
        var bearerAuth = converter.convert(bearerExchange).block();
        assertThat(bearerAuth).isInstanceOf(BearerTokenAuthenticationToken.class);
        assertThat(((BearerTokenAuthenticationToken) bearerAuth).getToken()).isEqualTo("my-bearer-token");
    }

    @Test
    void failsClosedWhenIssuerUriMissingOutsideTestAndLocalProfiles() {
        Fapi2SecurityConfig config = new Fapi2SecurityConfig();
        MockEnvironment prodEnv = new MockEnvironment().withProperty("spring.profiles.active", "production");
        prodEnv.setActiveProfiles("production");

        assertThatThrownBy(() -> config.jwtDecoder(prodEnv))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OAUTH2_ISSUER_URI");
    }

    @Test
    void buildsCorsAndJwtConvertersFromConfiguredProperties() {
        Fapi2SecurityConfig config = new Fapi2SecurityConfig();
        ReflectionTestUtils.setField(config, "allowedOriginPatterns", "https://*.example.test");

        var corsSource = config.corsConfigurationSource();
        var corsConfig = corsSource.getCorsConfiguration(MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/accounts").build()
        ));
        assertThat(corsConfig).isNotNull();
        assertThat(corsConfig.getAllowedOriginPatterns()).containsExactly("https://*.example.test");
        assertThat(corsConfig.getAllowedHeaders()).contains("DPoP");
        assertThat(corsConfig.getExposedHeaders()).contains("DPoP-Nonce");

        Jwt jwt = Jwt.withTokenValue("tok")
                .header("alg", "RS256")
                .subject("sub-1")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .claim("scope", List.of("payments", "accounts"))
                .build();
        var auth = config.jwtAuthenticationConverter().convert(jwt);
        assertThat(auth).isNotNull();
        assertThat(auth.getAuthorities()).extracting("authority")
                .contains("SCOPE_payments", "SCOPE_accounts");
    }

    @Test
    void storesGatewayRouteAndDpopPropertiesFromConfiguration() {
        GatewayRouteProperties routes = new GatewayRouteProperties();
        routes.setOnboardingUri("http://onboarding:8081");
        routes.setAccountsUri("http://accounts:8082");
        routes.setPaymentsUri("http://payments:8083");
        routes.setMurabahaUri("http://murabaha:8084");
        routes.setComplianceUri("http://compliance:8085");
        routes.setOauthUri("http://oauth:8086");
        routes.setAdminUri("http://admin:8087");

        assertThat(routes.getOnboardingUri()).isEqualTo("http://onboarding:8081");
        assertThat(routes.getAccountsUri()).isEqualTo("http://accounts:8082");
        assertThat(routes.getPaymentsUri()).isEqualTo("http://payments:8083");
        assertThat(routes.getMurabahaUri()).isEqualTo("http://murabaha:8084");
        assertThat(routes.getComplianceUri()).isEqualTo("http://compliance:8085");
        assertThat(routes.getOauthUri()).isEqualTo("http://oauth:8086");
        assertThat(routes.getAdminUri()).isEqualTo("http://admin:8087");

        DPoPProperties dpop = new DPoPProperties();
        dpop.setRequireNonce(true);
        dpop.setRequireCnfJkt(false);
        dpop.setPublicBaseUrl("https://api.example.test");
        assertThat(dpop.isRequireNonce()).isTrue();
        assertThat(dpop.isRequireCnfJkt()).isFalse();
        assertThat(dpop.getPublicBaseUrl()).isEqualTo("https://api.example.test");
    }

    @Test
    void failsClosedWhenGatewayRouteUriIsMissingInsteadOfSilentNoOpFallback() {
        ApiGatewayApplication app = new ApiGatewayApplication();
        RouteLocatorBuilder builder = new RouteLocatorBuilder(new StaticApplicationContext());
        GatewayRouteProperties emptyRoutes = new GatewayRouteProperties();

        assertThatThrownBy(() -> app.customRouteLocator(builder, emptyRoutes))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("onboarding");
    }

    @Test
    void failsClosedWhenRequireNonceEnabledWithoutNonceSecretOutsideTestAndLocalProfiles() {
        Fapi2SecurityConfig config = new Fapi2SecurityConfig();
        DPoPProperties dpop = new DPoPProperties();
        dpop.setRequireNonce(true);
        dpop.setNonceSecret("");
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("production");

        @SuppressWarnings("unchecked")
        ObjectProvider<io.micrometer.core.instrument.MeterRegistry> provider = org.mockito.Mockito.mock(ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new SimpleMeterRegistry());

        ApplicationEventPublisher noOpPublisher = new ApplicationEventPublisher() {
            @Override
            public void publishEvent(Object event) {
            }
        };

        assertThatThrownBy(() -> config.securityWebFilterChain(
                ServerHttpSecurity.http(),
                new DPoPTokenValidator(dpop),
                dpop,
                token -> Mono.empty(),
                prodEnv,
                noOpPublisher,
                provider))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DPOP_NONCE_SECRET");
    }

    @Test
    void enforcesCsrfProtectionForNonBearerPostAndBypassesForDpopOrBearerRequests() {
        Fapi2SecurityConfig config = new Fapi2SecurityConfig();
        var matcher = config.statelessApiCsrfProtectionMatcher();

        MockServerWebExchange anonymousPost = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/payments").build());
        assertThat(matcher.matches(anonymousPost).block().isMatch()).isTrue();

        MockServerWebExchange dpopPost = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/payments")
                        .header("Authorization", "DPoP access-token")
                        .build());
        assertThat(matcher.matches(dpopPost).block().isMatch()).isFalse();

        MockServerWebExchange bearerPost = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/payments")
                        .header("Authorization", "Bearer access-token")
                        .build());
        assertThat(matcher.matches(bearerPost).block().isMatch()).isFalse();

        MockServerWebExchange safeGet = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/payments").build());
        assertThat(matcher.matches(safeGet).block().isMatch()).isFalse();
    }
}
