package com.amanahfi.gateway.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.SslInfo;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Objects;

/**
 * Reactive gateway WebFilter enforcing mTLS X.509 trust-chain and CRL/OCSP revocation validation
 * whenever a client TLS certificate is presented (or unconditionally when requireClientCertificate is enabled).
 */
@Slf4j
public class MtlsCertificateRevocationFilter implements WebFilter {

    private static final String CLIENT_CERT_HEADER_PREFIX = "x-client-cert-";
    static final String CLIENT_FINGERPRINT_HEADER = "X-Client-Cert-Fingerprint";
    static final String CLIENT_SUBJECT_HEADER = "X-Client-Cert-Subject";

    private final MtlsCertificateRevocationValidator validator;
    private final boolean requireClientCertificate;

    public MtlsCertificateRevocationFilter(MtlsCertificateRevocationValidator validator) {
        this(validator, false);
    }

    public MtlsCertificateRevocationFilter(
            MtlsCertificateRevocationValidator validator,
            boolean requireClientCertificate) {
        this.validator = Objects.requireNonNull(validator, "validator must not be null");
        this.requireClientCertificate = requireClientCertificate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        SslInfo sslInfo = exchange.getRequest().getSslInfo();
        X509Certificate[] peerCerts = sslInfo != null ? sslInfo.getPeerCertificates() : null;

        if (peerCerts == null || peerCerts.length == 0) {
            if (requireClientCertificate) {
                return reject(exchange, "CLIENT_CERT_REQUIRED", "mTLS client certificate is required",
                        MtlsCertificateRevocationValidator.RevocationStatus.UNKNOWN);
            }
            // Strip any incoming client cert identity headers when no verified mTLS client cert is present
            ServerWebExchange sanitized = exchange.mutate()
                    .request(builder -> builder.headers(MtlsCertificateRevocationFilter::stripClientCertHeaders))
                    .build();
            return chain.filter(sanitized);
        }

        return Mono.fromCallable(() -> validator.validateChain(Arrays.asList(peerCerts)))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(result -> {
                    if (!result.valid()) {
                        log.warn("Rejected mTLS request path={} errorCode={} revocationStatus={} detail={}",
                                exchange.getRequest().getPath(),
                                result.errorCode(),
                                result.revocationStatus(),
                                result.errorMessage());
                        return reject(exchange, result.errorCode(), result.errorMessage(), result.revocationStatus());
                    }

                    ServerWebExchange mutated = exchange.mutate()
                            .request(builder -> builder.headers(headers -> {
                                stripClientCertHeaders(headers);
                                headers.set(CLIENT_FINGERPRINT_HEADER, result.certificateFingerprintSha256());
                                headers.set(CLIENT_SUBJECT_HEADER, result.subjectDn());
                            }))
                            .build();
                    return chain.filter(mutated);
                });
    }

    private static void stripClientCertHeaders(HttpHeaders headers) {
        for (String name : java.util.List.copyOf(headers.headerNames())) {
            if (name != null && name.toLowerCase(java.util.Locale.ROOT).startsWith(CLIENT_CERT_HEADER_PREFIX)) {
                headers.remove(name);
            }
        }
    }

    private Mono<Void> reject(
            ServerWebExchange exchange,
            String errorCode,
            String description,
            MtlsCertificateRevocationValidator.RevocationStatus revocationStatus) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        exchange.getResponse().getHeaders().add(HttpHeaders.WWW_AUTHENTICATE, "Mutual-TLS");

        String safeDesc = escapeJson(description);
        String body = "{\"error\":\"%s\",\"error_description\":\"%s\",\"revocation_status\":\"%s\"}"
                .formatted(escapeJson(errorCode), safeDesc, revocationStatus.name());

        var buffer = exchange.getResponse().bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
