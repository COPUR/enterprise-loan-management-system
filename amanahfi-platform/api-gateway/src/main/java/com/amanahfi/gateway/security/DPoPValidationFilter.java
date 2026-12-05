package com.amanahfi.gateway.security;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.StringJoiner;

/**
 * Gateway DPoP verification filter enforcing RFC 9449 proof-of-possession on protected API routes.
 * Strips untrusted client X-DPoP-* headers, propagates verified X-DPoP-JKT downstream, and emits
 * RFC 9449 WWW-Authenticate: DPoP challenges + DPoP-Nonce on failure.
 */
public class DPoPValidationFilter implements WebFilter {

    public static final String HEADER_DPOP = "DPoP";
    public static final String HEADER_DPOP_NONCE = "DPoP-Nonce";
    public static final String HEADER_DPOP_JKT = "X-DPoP-JKT";
    public static final String HEADER_DPOP_VALIDATED = "X-DPoP-Validated";

    private final DPoPTokenValidator validator;
    private final DPoPProperties properties;
    private final Clock clock;

    public DPoPValidationFilter(DPoPTokenValidator validator) {
        this(validator, new DPoPProperties(), Clock.systemUTC());
    }

    public DPoPValidationFilter(DPoPTokenValidator validator, DPoPProperties properties) {
        this(validator, properties, Clock.systemUTC());
    }

    public DPoPValidationFilter(DPoPTokenValidator validator, DPoPProperties properties, Clock clock) {
        this.validator = validator;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!properties.isEnabled() || HttpMethod.OPTIONS.equals(exchange.getRequest().getMethod())) {
            return chain.filter(exchange);
        }

        String path = exchange.getRequest().getPath().value();
        if (!isProtectedPath(path)) {
            return chain.filter(exchange);
        }

        String dPoPToken = exchange.getRequest().getHeaders().getFirst(HEADER_DPOP);
        String authorizationHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);

        return validator.validateDPoPToken(dPoPToken, authorizationHeader, exchange)
                .flatMap(result -> {
                    if (result.isValid()) {
                        ServerHttpRequest mutatedRequest = exchange.getRequest().mutate()
                                .headers(headers -> {
                                    headers.remove(HEADER_DPOP_JKT);
                                    headers.remove(HEADER_DPOP_VALIDATED);
                                    if (result.getJktThumbprint() != null) {
                                        headers.set(HEADER_DPOP_JKT, result.getJktThumbprint());
                                    }
                                    headers.set(HEADER_DPOP_VALIDATED, "true");
                                })
                                .build();
                        exchange.getAttributes().put("dpop.validated", true);
                        if (result.getJktThumbprint() != null) {
                            exchange.getAttributes().put("dpop.jkt", result.getJktThumbprint());
                        }
                        return chain.filter(exchange.mutate().request(mutatedRequest).build());
                    }

                    return rejectRequest(exchange, result);
                });
    }

    private boolean isProtectedPath(String path) {
        for (String excluded : properties.getExcludedPathPrefixes()) {
            if (path.startsWith(excluded)) {
                return false;
            }
        }
        for (String protectedPrefix : properties.getProtectedPathPrefixes()) {
            if (path.startsWith(protectedPrefix)) {
                return true;
            }
        }
        return false;
    }

    private Mono<Void> rejectRequest(ServerWebExchange exchange, DPoPTokenValidator.DPoPValidationResult result) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().set(HEADER_DPOP_NONCE, result.getNonce());
        exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, buildWwwAuthenticateHeader(result));
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);

        String errorCode = result.isMissing() ? "dpop_proof_required" : "invalid_dpop_proof";
        String description = sanitizeForJson(result.getErrorMessage());
        String body = """
                {
                    "error": "%s",
                    "error_description": "%s",
                    "timestamp": "%s"
                }
                """.formatted(errorCode, description, Instant.now(clock).toString());

        DataBuffer buffer = exchange.getResponse().bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    private String buildWwwAuthenticateHeader(DPoPTokenValidator.DPoPValidationResult result) {
        StringJoiner algs = new StringJoiner(" ");
        properties.getAllowedAlgorithms().stream().sorted().forEach(algs::add);

        if (result.isMissing()) {
            return "DPoP algs=\"%s\"".formatted(algs.toString());
        }
        String sanitizedDesc = sanitizeForHeader(result.getErrorMessage());
        return "DPoP error=\"invalid_dpop_proof\", error_description=\"%s\", algs=\"%s\""
                .formatted(sanitizedDesc, algs.toString());
    }

    private String sanitizeForHeader(String value) {
        if (value == null) {
            return "Invalid DPoP proof";
        }
        return value.replace("\"", "'").replaceAll("[\\r\\n]+", " ").trim();
    }

    private String sanitizeForJson(String value) {
        if (value == null) {
            return "Invalid DPoP proof";
        }
        return value.replace("\\", "\\\\").replace("\"", "'").replaceAll("[\\r\\n]+", " ").trim();
    }
}
