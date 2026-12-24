package com.amanahfi.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class PkceValidationFilterTest {

    private final PkceValidationFilter filter = new PkceValidationFilter();

    @Test
    void rejectsAuthorizeRequestMissingCodeChallengeOrMethod() {
        MockServerWebExchange missingChallenge = MockServerWebExchange.from(
                MockServerHttpRequest.get("/oauth2/authorize?response_type=code").build());
        filter.filter(missingChallenge, e -> Mono.error(new AssertionError("Should reject"))).block();
        assertThat(missingChallenge.getResponse().getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        MockServerWebExchange missingMethod = MockServerWebExchange.from(
                MockServerHttpRequest.get("/oauth2/authorize?code_challenge=abc123").build());
        filter.filter(missingMethod, e -> Mono.error(new AssertionError("Should reject"))).block();
        assertThat(missingMethod.getResponse().getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void allowsValidAuthorizeAndNonAuthorizeRequests() {
        MockServerWebExchange validAuthorize = MockServerWebExchange.from(
                MockServerHttpRequest.get("/oauth2/authorize?code_challenge=abc&code_challenge_method=S256").build());
        AtomicBoolean called = new AtomicBoolean(false);
        filter.filter(validAuthorize, e -> {
            called.set(true);
            return e.getResponse().setComplete();
        }).block();
        assertThat(called.get()).isTrue();

        MockServerWebExchange postRequest = MockServerWebExchange.from(
                MockServerHttpRequest.post("/oauth2/token").build());
        AtomicBoolean postCalled = new AtomicBoolean(false);
        filter.filter(postRequest, e -> {
            postCalled.set(true);
            return e.getResponse().setComplete();
        }).block();
        assertThat(postCalled.get()).isTrue();
    }
}
