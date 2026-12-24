package com.amanahfi.gateway.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.trace.Span;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.listener.AuditApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;

/**
 * Gateway DPoP verification filter enforcing RFC 9449 proof-of-possession on protected API routes.
 * Unconditionally strips untrusted client X-DPoP-* headers across all routes, normalizes request paths,
 * propagates verified X-DPoP-JKT downstream, publishes audit events and metrics on rejection, and emits
 * RFC 9449 WWW-Authenticate: DPoP challenges + DPoP-Nonce on failure.
 */
public class DPoPValidationFilter implements WebFilter {

    private static final Logger auditLogger = LoggerFactory.getLogger("AUDIT");

    public static final String HEADER_DPOP = "DPoP";
    public static final String HEADER_DPOP_NONCE = "DPoP-Nonce";
    public static final String HEADER_DPOP_JKT = "X-DPoP-JKT";
    public static final String HEADER_DPOP_VALIDATED = "X-DPoP-Validated";
    private static final String HEADER_DPOP_INTERNAL_PREFIX = "x-dpop-";

    private final DPoPTokenValidator validator;
    private final DPoPProperties properties;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;
    private final MeterRegistry meterRegistry;

    public DPoPValidationFilter(DPoPTokenValidator validator) {
        this(validator, new DPoPProperties(), Clock.systemUTC(), null, new SimpleMeterRegistry());
    }

    public DPoPValidationFilter(DPoPTokenValidator validator, DPoPProperties properties) {
        this(validator, properties, Clock.systemUTC(), null, new SimpleMeterRegistry());
    }

    public DPoPValidationFilter(DPoPTokenValidator validator, DPoPProperties properties, Clock clock) {
        this(validator, properties, clock, null, new SimpleMeterRegistry());
    }

    public DPoPValidationFilter(
            DPoPTokenValidator validator,
            DPoPProperties properties,
            Clock clock,
            ApplicationEventPublisher eventPublisher,
            MeterRegistry meterRegistry) {
        this.validator = validator;
        this.properties = properties;
        this.clock = clock;
        this.eventPublisher = eventPublisher;
        this.meterRegistry = meterRegistry != null ? meterRegistry : new SimpleMeterRegistry();
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest sanitizedRequest = stripDpopInternalHeaders(exchange.getRequest());
        ServerWebExchange sanitizedExchange = exchange.mutate().request(sanitizedRequest).build();

        if (!properties.isEnabled() || HttpMethod.OPTIONS.equals(sanitizedRequest.getMethod())) {
            return chain.filter(sanitizedExchange);
        }

        String normalizedPath = normalizePath(sanitizedRequest.getPath().pathWithinApplication().value());
        if (!isProtectedPath(normalizedPath)) {
            return chain.filter(sanitizedExchange);
        }

        String dPoPToken = sanitizedRequest.getHeaders().getFirst(HEADER_DPOP);
        String authorizationHeader = sanitizedRequest.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);

        return validator.validateDPoPToken(dPoPToken, authorizationHeader, sanitizedExchange)
                .flatMap(result -> {
                    if (result.isValid()) {
                        ServerHttpRequest mutatedRequest = sanitizedRequest.mutate()
                                .headers(headers -> {
                                    if (result.getJktThumbprint() != null) {
                                        headers.set(HEADER_DPOP_JKT, result.getJktThumbprint());
                                    }
                                    headers.set(HEADER_DPOP_VALIDATED, "true");
                                })
                                .build();
                        sanitizedExchange.getAttributes().put("dpop.validated", true);
                        Span currentSpan = Span.current();
                        currentSpan.setAttribute("dpop.valid", true);
                        if (result.getJktThumbprint() != null) {
                            sanitizedExchange.getAttributes().put("dpop.jkt", result.getJktThumbprint());
                            currentSpan.setAttribute("dpop.jkt", result.getJktThumbprint());
                        }
                        if (properties.isRequireNonce()) {
                            sanitizedExchange.getResponse().getHeaders()
                                    .set(HEADER_DPOP_NONCE, validator.generateDPoPNonce());
                        }
                        return chain.filter(sanitizedExchange.mutate().request(mutatedRequest).build());
                    }

                    return rejectRequest(sanitizedExchange, normalizedPath, result);
                });
    }

    private ServerHttpRequest stripDpopInternalHeaders(ServerHttpRequest request) {
        List<String> headersToRemove = new ArrayList<>();
        for (String name : request.getHeaders().headerNames()) {
            if (name.toLowerCase(Locale.ROOT).startsWith(HEADER_DPOP_INTERNAL_PREFIX)) {
                headersToRemove.add(name);
            }
        }
        if (headersToRemove.isEmpty()) {
            return request;
        }
        return request.mutate()
                .headers(headers -> headersToRemove.forEach(headers::remove))
                .build();
    }

    static String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return "/";
        }
        Deque<String> segments = new ArrayDeque<>();
        for (String segment : rawPath.split("/")) {
            String cleanSegment = stripMatrixParameters(segment);
            if (cleanSegment.isEmpty() || ".".equals(cleanSegment)) {
                continue;
            }
            if ("..".equals(cleanSegment)) {
                if (!segments.isEmpty()) {
                    segments.removeLast();
                }
                continue;
            }
            segments.addLast(cleanSegment);
        }
        if (segments.isEmpty()) {
            return "/";
        }
        String joined = "/" + String.join("/", segments);
        return rawPath.endsWith("/") ? joined + "/" : joined;
    }

    private static String stripMatrixParameters(String segment) {
        int semicolonIdx = segment.indexOf(';');
        return semicolonIdx >= 0 ? segment.substring(0, semicolonIdx) : segment;
    }

    private boolean isProtectedPath(String normalizedPath) {
        for (String excluded : properties.getExcludedPathPrefixes()) {
            if (matchesPrefix(normalizedPath, excluded)) {
                return false;
            }
        }
        for (String protectedPrefix : properties.getProtectedPathPrefixes()) {
            if (matchesPrefix(normalizedPath, protectedPrefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesPrefix(String normalizedPath, String prefix) {
        if (normalizedPath.startsWith(prefix)) {
            return true;
        }
        if (prefix.endsWith("/") && prefix.length() > 1) {
            return normalizedPath.equals(prefix.substring(0, prefix.length() - 1));
        }
        return false;
    }

    private Mono<Void> rejectRequest(
            ServerWebExchange exchange,
            String normalizedPath,
            DPoPTokenValidator.DPoPValidationResult result) {

        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().set(HEADER_DPOP_NONCE, result.getNonce());
        exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, buildWwwAuthenticateHeader(result));
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);

        String errorCode = result.isMissing() ? "dpop_proof_required" : "invalid_dpop_proof";
        String reason = sanitizeForHeader(result.getErrorMessage());
        String method = exchange.getRequest().getMethod() != null
                ? exchange.getRequest().getMethod().name()
                : "UNKNOWN";
        String remoteAddress = exchange.getRequest().getRemoteAddress() != null
                ? exchange.getRequest().getRemoteAddress().toString()
                : "unknown";
        String principal = "anonymous";

        auditLogger.warn(
                "event=DPOP_VALIDATION_FAILED method={} path={} error={} reason={} remote_address={}",
                method, normalizedPath, errorCode, reason, remoteAddress);

        Counter.builder("gateway.dpop.validation.failures")
                .tag("error", errorCode)
                .tag("method", method)
                .register(meterRegistry)
                .increment();

        Span currentSpan = Span.current();
        currentSpan.setAttribute("dpop.valid", false);
        currentSpan.setAttribute("dpop.error", errorCode);

        if (eventPublisher != null) {
            Map<String, Object> details = Map.of(
                    "method", method,
                    "path", normalizedPath,
                    "error", errorCode,
                    "reason", reason,
                    "remoteAddress", remoteAddress
            );
            eventPublisher.publishEvent(new AuditApplicationEvent(
                    new AuditEvent(Instant.now(clock), principal, "DPOP_VALIDATION_FAILED", details)));
        }

        if (result.isReplayDetected()) {
            String jti = result.getJti() != null ? result.getJti() : "unknown";
            String jkt = result.getJktThumbprint() != null ? result.getJktThumbprint() : "unknown";
            auditLogger.warn(
                    "event=DPOP_REPLAY_DETECTED method={} path={} error={} jti={} jkt={} reason={} remote_address={}",
                    method, normalizedPath, errorCode, jti, jkt, reason, remoteAddress);

            Counter.builder("gateway.dpop.replay.detections")
                    .tag("method", method)
                    .register(meterRegistry)
                    .increment();

            currentSpan.setAttribute("dpop.replay", true);

            if (eventPublisher != null) {
                Map<String, Object> replayDetails = Map.of(
                        "method", method,
                        "path", normalizedPath,
                        "error", errorCode,
                        "reason", reason,
                        "remoteAddress", remoteAddress,
                        "jti", jti,
                        "jkt", jkt
                );
                eventPublisher.publishEvent(new AuditApplicationEvent(
                        new AuditEvent(Instant.now(clock), principal, "DPOP_REPLAY_DETECTED", replayDetails)));
            }
        }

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
