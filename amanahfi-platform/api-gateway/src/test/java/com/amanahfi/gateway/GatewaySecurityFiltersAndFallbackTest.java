package com.amanahfi.gateway;

import com.amanahfi.gateway.actuator.TestAuditEventsController;
import com.amanahfi.gateway.fallback.FallbackController;
import com.amanahfi.gateway.security.AuditSecurityEventListener;
import com.amanahfi.gateway.security.DPoPTokenValidator;
import com.amanahfi.gateway.security.DPoPValidationFilter;
import com.amanahfi.gateway.security.Fapi2SecurityConfig;
import com.amanahfi.gateway.security.IslamicBankingSecurityFilter;
import com.amanahfi.gateway.security.PkceValidationFilter;
import com.amanahfi.gateway.security.RateLimitingFilter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.listener.AuditApplicationEvent;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AddRequestHeaderGatewayFilterFactory;
import org.springframework.cloud.gateway.filter.factory.RemoveRequestHeaderGatewayFilterFactory;
import org.springframework.cloud.gateway.filter.factory.RetryGatewayFilterFactory;
import org.springframework.cloud.gateway.filter.factory.SpringCloudCircuitBreakerFilterFactory;
import org.springframework.cloud.gateway.handler.AsyncPredicate;
import org.springframework.cloud.gateway.handler.predicate.PathRoutePredicateFactory;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.web.server.WebFilter;
import org.mockito.ArgumentMatchers;
import java.util.function.Consumer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GatewaySecurityFiltersAndFallbackTest {

    @Test
    void shouldExerciseAllFallbackAndTestAuditEndpoints() {
        FallbackController fallback = new FallbackController();
        assertThat(fallback.customersFallback().block().getStatusCode().value()).isEqualTo(503);
        assertThat(fallback.accountsFallback().block().getStatusCode().value()).isEqualTo(503);
        assertThat(fallback.paymentsFallback().block().getStatusCode().value()).isEqualTo(503);
        assertThat(fallback.murabahaFallback().block().getStatusCode().value()).isEqualTo(503);
        assertThat(fallback.complianceFallback().block().getStatusCode().value()).isEqualTo(503);
        assertThat(fallback.adminFallback().block().getStatusCode().value()).isEqualTo(503);
        assertThat(fallback.highValueFallback().block().getStatusCode().value()).isEqualTo(503);

        assertThat(new TestAuditEventsController().auditEvents()).containsKey("events");
    }

    @Test
    void shouldValidateDpopPkceRateLimitingAndIslamicHeadersFilters() throws Exception {
        DPoPTokenValidator validator = new DPoPTokenValidator();
        assertThat(validator.generateDPoPNonce()).isNotBlank();

        MockServerWebExchange paymentExchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("https://gw.example.com/api/v1/payments/transfer?foo=bar").build());
        assertThat(validator.validateDPoPToken(null, null, paymentExchange).block().isValid()).isFalse();
        assertThat(validator.validateDPoPToken("not-jwt", null, paymentExchange).block().isValid()).isFalse();

        String accessToken = "Bearer sample-access-token";
        byte[] hash = MessageDigest.getInstance("SHA-256").digest("sample-access-token".getBytes(StandardCharsets.UTF_8));
        String ath = Base64.getUrlEncoder().withoutPadding().encodeToString(hash);

        String validProof = dpopJwt(Map.of(
                "jti", "jti-1",
                "htm", "POST",
                "htu", "https://gw.example.com/api/v1/payments/transfer",
                "iat", Instant.now().getEpochSecond(),
                "ath", ath,
                "nonce", "n-1"
        ));
        assertThat(validator.validateDPoPToken(validProof, accessToken, paymentExchange).block().isValid()).isTrue();

        String expiredProof = dpopJwt(Map.of(
                "jti", "jti-2", "htm", "POST",
                "htu", "https://gw.example.com/api/v1/payments/transfer",
                "iat", Instant.now().minusSeconds(300).getEpochSecond()
        ));
        assertThat(validator.validateDPoPToken(expiredProof, accessToken, paymentExchange).block().getErrorMessage())
                .contains("expired");

        String wrongMethodProof = dpopJwt(Map.of(
                "jti", "jti-3", "htm", "GET",
                "htu", "https://gw.example.com/api/v1/payments/transfer",
                "iat", Instant.now().getEpochSecond()
        ));
        assertThat(validator.validateDPoPToken(wrongMethodProof, accessToken, paymentExchange).block().getErrorMessage())
                .contains("method");

        String badAthProof = dpopJwt(Map.of(
                "jti", "jti-4", "htm", "POST",
                "htu", "https://gw.example.com/api/v1/payments/transfer",
                "iat", Instant.now().getEpochSecond(),
                "ath", "wrong-ath"
        ));
        assertThat(validator.validateDPoPToken(badAthProof, accessToken, paymentExchange).block().getErrorMessage())
                .contains("binding");

        DPoPValidationFilter dpopFilter = new DPoPValidationFilter(validator);
        WebFilterChain okChain = ex -> Mono.empty();
        MockServerWebExchange publicEx = MockServerWebExchange.from(MockServerHttpRequest.get("/actuator/health").build());
        dpopFilter.filter(publicEx, okChain).block();

        MockServerWebExchange unauthPay = MockServerWebExchange.from(MockServerHttpRequest.post("https://gw.example.com/api/v1/payments/1").build());
        dpopFilter.filter(unauthPay, okChain).block();
        assertThat(unauthPay.getResponse().getStatusCode().value()).isEqualTo(401);
        assertThat(unauthPay.getResponse().getHeaders().getFirst("DPoP-Nonce")).isNotBlank();

        MockServerWebExchange validPay = MockServerWebExchange.from(
                MockServerHttpRequest.post("https://gw.example.com/api/v1/payments/transfer")
                        .header("DPoP", validProof)
                        .header("Authorization", accessToken)
                        .build());
        dpopFilter.filter(validPay, okChain).block();
        assertThat(validPay.getResponse().getStatusCode()).isNull();

        PkceValidationFilter pkce = new PkceValidationFilter();
        MockServerWebExchange noChallenge = MockServerWebExchange.from(MockServerHttpRequest.get("/oauth2/authorize").build());
        pkce.filter(noChallenge, okChain).block();
        assertThat(noChallenge.getResponse().getStatusCode().value()).isEqualTo(400);

        MockServerWebExchange noMethod = MockServerWebExchange.from(
                MockServerHttpRequest.get("/oauth2/authorize?code_challenge=abc").build());
        pkce.filter(noMethod, okChain).block();
        assertThat(noMethod.getResponse().getStatusCode().value()).isEqualTo(400);

        MockServerWebExchange validPkce = MockServerWebExchange.from(
                MockServerHttpRequest.get("/oauth2/authorize?code_challenge=abc&code_challenge_method=S256").build());
        pkce.filter(validPkce, okChain).block();
        assertThat(validPkce.getResponse().getStatusCode()).isNull();

        RateLimitingFilter rateLimit = new RateLimitingFilter();
        for (int i = 0; i < 3; i++) {
            MockServerWebExchange adminReq = MockServerWebExchange.from(
                    MockServerHttpRequest.get("/api/v1/admin/audit").header("X-Client-ID", "c1").build());
            rateLimit.filter(adminReq, okChain).block();
            if (i == 2) {
                assertThat(adminReq.getResponse().getStatusCode().value()).isEqualTo(429);
            }
        }
        rateLimit.filter(MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/payments/x").header("Authorization", "Bearer tok").build()), okChain).block();
        rateLimit.filter(MockServerWebExchange.from(
                MockServerHttpRequest.get("/oauth2/token").header("X-Forwarded-For", "10.0.0.1").build()), okChain).block();
        rateLimit.filter(MockServerWebExchange.from(
                MockServerHttpRequest.get("/other").header("X-Real-IP", "10.0.0.2").build()), okChain).block();

        IslamicBankingSecurityFilter islamic = new IslamicBankingSecurityFilter();
        for (String p : List.of("/api/v1/murabaha/1", "/api/v1/accounts/1", "/api/v1/payments/high-value/1", "/api/v1/cbdc/wallets")) {
            MockServerWebExchange ex = MockServerWebExchange.from(MockServerHttpRequest.get(p).build());
            islamic.filter(ex, e -> e.getResponse().setComplete()).block();
            assertThat(ex.getResponse().getHeaders().getFirst("X-Islamic-Banking")).isEqualTo("true");
        }
    }

    @Test
    void shouldHandleAllAuditEventsAndConfigureFapi2SecurityBeans() throws Exception {
        AuditSecurityEventListener listener = new AuditSecurityEventListener();
        for (String type : List.of(
                "AUTHENTICATION_SUCCESS", "AUTHENTICATION_FAILURE", "ACCESS_DENIED",
                "RATE_LIMIT_EXCEEDED", "DPOP_VALIDATION_FAILED", "HIGH_VALUE_TRANSACTION", "CUSTOM_EVENT")) {
            listener.handleAuditEvent(new AuditApplicationEvent(
                    new AuditEvent("user-1", type, Map.of("resource", "/api/v1/payments/high-value"))));
        }
        TestingAuthenticationToken auth = new TestingAuthenticationToken("user-1", "cred");
        listener.handleAuthenticationSuccess(new AuthenticationSuccessEvent(auth));
        listener.handleAuthenticationFailure(new AuthenticationFailureBadCredentialsEvent(auth, new BadCredentialsException("bad")));

        Fapi2SecurityConfig cfg = new Fapi2SecurityConfig();
        ReflectionTestUtils.setField(cfg, "allowedOriginPatterns", "https://*.example.com");
        MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", "test");
        env.setActiveProfiles("test");
        assertThat(cfg.auditEventRepository()).isNotNull();
        assertThat(cfg.corsConfigurationSource()).isNotNull();
        assertThat(cfg.jwtDecoder(env)).isNotNull();

        Jwt jwt = Jwt.withTokenValue("tok")
                .header("alg", "none")
                .subject("sub-1")
                .claim("scope", List.of("admin", "high-value"))
                .build();
        assertThat(cfg.jwtAuthenticationConverter().convert(jwt).getAuthorities())
                .extracting(Object::toString)
                .contains("SCOPE_admin", "SCOPE_high-value");
        assertThat(cfg.securityWebFilterChain(ServerHttpSecurity.http(), new DPoPTokenValidator(), env)).isNotNull();

        var entryPoint = (ServerAuthenticationEntryPoint) ReflectionTestUtils.invokeMethod(cfg, "authenticationEntryPoint");
        MockServerWebExchange unauthEx = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/accounts").build());
        entryPoint.commence(unauthEx, new OAuth2AuthenticationException(new OAuth2Error("invalid_token", "Expired token", null))).block();
        assertThat(unauthEx.getResponse().getStatusCode().value()).isEqualTo(401);

        var corsNorm = (WebFilter) ReflectionTestUtils.invokeMethod(cfg, "corsSchemeNormalizationFilter", env);
        MockServerWebExchange corsEx = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/accounts?tab=1").header(HttpHeaders.ORIGIN, "https://app.example.com").build());
        corsNorm.filter(corsEx, ex -> {
            assertThat(ex.getRequest().getURI().getScheme()).isEqualTo("https");
            return Mono.empty();
        }).block();

        ApiGatewayApplication app = new ApiGatewayApplication();
        ReflectionTestUtils.setField(app, "allowedOriginPatterns", "https://*.example.com");
        assertThat(app.corsWebFilter()).isNotNull();

        PathRoutePredicateFactory pathFactory = mock(PathRoutePredicateFactory.class);
        when(pathFactory.applyAsync(ArgumentMatchers.<Consumer<PathRoutePredicateFactory.Config>>any()))
                .thenReturn((AsyncPredicate<org.springframework.web.server.ServerWebExchange>) ex -> Mono.just(true));
        SpringCloudCircuitBreakerFilterFactory cbFactory = mock(SpringCloudCircuitBreakerFilterFactory.class);
        when(cbFactory.apply(ArgumentMatchers.<Consumer<SpringCloudCircuitBreakerFilterFactory.Config>>any())).thenAnswer(inv -> {
            Consumer<SpringCloudCircuitBreakerFilterFactory.Config> consumer = inv.getArgument(0);
            consumer.accept(new SpringCloudCircuitBreakerFilterFactory.Config());
            return (GatewayFilter) (exchange, chain) -> Mono.empty();
        });
        GenericApplicationContext ctx = new GenericApplicationContext();
        ctx.registerBean(PathRoutePredicateFactory.class, () -> pathFactory);
        ctx.registerBean(SpringCloudCircuitBreakerFilterFactory.class, () -> cbFactory);
        ctx.registerBean(RetryGatewayFilterFactory.class, RetryGatewayFilterFactory::new);
        ctx.registerBean(AddRequestHeaderGatewayFilterFactory.class, AddRequestHeaderGatewayFilterFactory::new);
        ctx.registerBean(RemoveRequestHeaderGatewayFilterFactory.class, RemoveRequestHeaderGatewayFilterFactory::new);
        ctx.refresh();
        RouteLocatorBuilder routeBuilder = new RouteLocatorBuilder(ctx);
        assertThat(app.customRouteLocator(routeBuilder).getRoutes().collectList().block())
                .hasSize(8);

        DPoPTokenValidator claimsValidator = new DPoPTokenValidator();
        MockServerWebExchange payEx = MockServerWebExchange.from(
                MockServerHttpRequest.post("https://gw.example.com/api/v1/payments/transfer").build());
        assertThat(claimsValidator.validateDPoPToken(dpopJwt(Map.of("htm", "POST")), null, payEx).block().getErrorMessage())
                .contains("jti");
        assertThat(claimsValidator.validateDPoPToken(dpopJwt(Map.of("jti", "1")), null, payEx).block().getErrorMessage())
                .contains("htm");
        assertThat(claimsValidator.validateDPoPToken(dpopJwt(Map.of("jti", "1", "htm", "POST")), null, payEx).block().getErrorMessage())
                .contains("htu");
        assertThat(claimsValidator.validateDPoPToken(dpopJwt(Map.of("jti", "1", "htm", "POST", "htu", "https://gw.example.com/api/v1/payments/transfer")), null, payEx).block().getErrorMessage())
                .contains("iat");
        assertThat(claimsValidator.validateDPoPToken(dpopJwt(Map.of(
                "jti", "1", "htm", "POST", "htu", "https://wrong.example.com/p", "iat", Instant.now().getEpochSecond())), null, payEx).block().getErrorMessage())
                .contains("URI mismatch");
        assertThat(claimsValidator.validateDPoPToken(dpopJwt(Map.of(
                "jti", "1", "htm", "POST", "htu", "https://gw.example.com/api/v1/payments/transfer", "iat", Instant.now().plusSeconds(300).getEpochSecond())), null, payEx).block().getErrorMessage())
                .contains("future");
    }

    private static String dpopJwt(Map<String, Object> payloadMap) throws Exception {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"typ\":\"dpop+jwt\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(payloadMap);
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".sig";
    }
}
