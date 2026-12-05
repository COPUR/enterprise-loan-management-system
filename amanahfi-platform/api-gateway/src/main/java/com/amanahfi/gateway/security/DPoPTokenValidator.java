package com.amanahfi.gateway.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * RFC 9449 DPoP (Demonstrating Proof-of-Possession) Proof Verifier for the API Gateway.
 *
 * Verifies:
 * - JWS header: typ=dpop+jwt, allowlisted asymmetric alg, embedded public-only JWK
 * - Cryptographic JWS signature over the proof using the embedded JWK
 * - Claims: jti, htm, normalized htu (honoring PUBLIC_BASE_URL or X-Forwarded-*), iat window, optional nonce
 * - Access token binding: SHA-256 ath claim (DPoP or Bearer scheme) and JWT cnf.jkt RFC 7638 thumbprint match
 */
@Component
public class DPoPTokenValidator {

    private static final String DPOP_TYP = "dpop+jwt";
    private static final String DPOP_SCHEME_PREFIX = "DPoP ";
    private static final String BEARER_SCHEME_PREFIX = "Bearer ";
    private static final Set<String> PRIVATE_JWK_FIELDS = Set.of("d", "p", "q", "dp", "dq", "qi", "oth", "k");

    private final DPoPProperties properties;
    private final Clock clock;

    public DPoPTokenValidator() {
        this(new DPoPProperties(), Clock.systemUTC());
    }

    @Autowired
    public DPoPTokenValidator(DPoPProperties properties) {
        this(properties, Clock.systemUTC());
    }

    public DPoPTokenValidator(DPoPProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public Mono<DPoPValidationResult> validateDPoPToken(
            String dPoPToken,
            String authorizationHeader,
            ServerWebExchange exchange) {

        if (dPoPToken == null || dPoPToken.isBlank()) {
            return Mono.just(DPoPValidationResult.missing(generateDPoPNonce()));
        }

        try {
            SignedJWT signedJWT = SignedJWT.parse(dPoPToken);

            DPoPValidationResult headerResult = validateHeader(signedJWT.getHeader());
            if (!headerResult.isValid()) {
                return Mono.just(headerResult);
            }

            JWK publicKey = signedJWT.getHeader().getJWK();
            if (!verifySignature(signedJWT, publicKey)) {
                return Mono.just(invalid("Invalid DPoP proof signature"));
            }

            String jktThumbprint = publicKey.computeThumbprint("SHA-256").toString();

            JWTClaimsSet claims = signedJWT.getJWTClaimsSet();
            DPoPValidationResult claimsResult = validateClaims(claims, exchange);
            if (!claimsResult.isValid()) {
                return Mono.just(claimsResult);
            }

            String rawAccessToken = extractAccessToken(authorizationHeader);
            if (authorizationHeader != null && !authorizationHeader.isBlank() && rawAccessToken == null) {
                return Mono.just(invalid("Unsupported Authorization scheme for DPoP"));
            }

            if (rawAccessToken != null) {
                DPoPValidationResult bindingResult = validateTokenBinding(claims, rawAccessToken, jktThumbprint);
                if (!bindingResult.isValid()) {
                    return Mono.just(bindingResult);
                }
            }

            return Mono.just(DPoPValidationResult.valid(jktThumbprint, claims.getJWTID()));
        } catch (ParseException e) {
            return Mono.just(invalid("Invalid DPoP proof format"));
        } catch (Exception e) {
            return Mono.just(invalid("Invalid DPoP proof: " + e.getMessage()));
        }
    }

    public String generateDPoPNonce() {
        return UUID.randomUUID().toString();
    }

    private DPoPValidationResult validateHeader(JWSHeader header) {
        if (header.getType() == null || !DPOP_TYP.equalsIgnoreCase(header.getType().toString())) {
            return invalid("Invalid DPoP typ header; expected dpop+jwt");
        }

        if (header.getAlgorithm() == null || !properties.getAllowedAlgorithms().contains(header.getAlgorithm().getName())) {
            return invalid("Unsupported or disallowed DPoP algorithm");
        }

        JWK jwk = header.getJWK();
        if (jwk == null) {
            return invalid("DPoP proof header must include public jwk");
        }

        if (jwk.isPrivate() || containsPrivateKeyMaterial(jwk.toJSONObject())) {
            return invalid("DPoP jwk header must not contain private key material");
        }

        return DPoPValidationResult.valid();
    }

    private boolean containsPrivateKeyMaterial(Map<String, Object> jwkMap) {
        for (String field : PRIVATE_JWK_FIELDS) {
            if (jwkMap.containsKey(field)) {
                return true;
            }
        }
        return false;
    }

    private boolean verifySignature(SignedJWT signedJWT, JWK publicKey) {
        try {
            JWSVerifier verifier;
            if (publicKey instanceof ECKey ecKey) {
                verifier = new ECDSAVerifier(ecKey.toPublicJWK());
            } else if (publicKey instanceof RSAKey rsaKey) {
                verifier = new RSASSAVerifier(rsaKey.toPublicJWK());
            } else {
                return false;
            }
            return signedJWT.verify(verifier);
        } catch (JOSEException e) {
            return false;
        }
    }

    private DPoPValidationResult validateClaims(JWTClaimsSet claims, ServerWebExchange exchange) {
        String jti = claims.getJWTID();
        if (jti == null || jti.isBlank()) {
            return invalid("Missing jti claim");
        }

        String htm = getStringClaim(claims, "htm");
        if (htm == null || htm.isBlank()) {
            return invalid("Missing htm claim");
        }
        String requestMethod = exchange.getRequest().getMethod() != null
                ? exchange.getRequest().getMethod().name()
                : "";
        if (!requestMethod.equals(htm)) {
            return invalid("HTTP method mismatch");
        }

        String htu = getStringClaim(claims, "htu");
        if (htu == null || htu.isBlank()) {
            return invalid("Missing htu claim");
        }
        String normalizedHtu = normalizeUri(htu);
        String expectedRequestUri = resolveRequestUri(exchange);
        if (normalizedHtu == null || expectedRequestUri == null || !normalizedHtu.equals(expectedRequestUri)) {
            return invalid("HTTP URI mismatch");
        }

        Date iatDate = claims.getIssueTime();
        if (iatDate == null) {
            return invalid("Missing iat claim");
        }
        Instant now = Instant.now(clock);
        Instant issuedAt = iatDate.toInstant();
        if (issuedAt.isAfter(now.plus(properties.getClockSkew()))) {
            return invalid("DPoP token issued in the future");
        }
        if (issuedAt.isBefore(now.minus(properties.getMaxProofAge()))) {
            return invalid("DPoP token expired");
        }

        if (properties.isRequireNonce()) {
            String nonce = getStringClaim(claims, "nonce");
            if (nonce == null || nonce.isBlank()) {
                return invalid("Missing required DPoP nonce claim");
            }
        }

        return DPoPValidationResult.valid();
    }

    private DPoPValidationResult validateTokenBinding(
            JWTClaimsSet claims,
            String rawAccessToken,
            String proofJkt) {

        String ath = getStringClaim(claims, "ath");
        if (ath == null || ath.isBlank()) {
            return invalid("Token binding validation failed: missing ath claim");
        }

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawAccessToken.getBytes(StandardCharsets.US_ASCII));
            String expectedAth = Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
            if (!constantTimeEquals(expectedAth, ath)) {
                return invalid("Token binding validation failed: ath mismatch");
            }
        } catch (Exception e) {
            return invalid("Token binding validation error: " + e.getMessage());
        }

        if (isJwtFormat(rawAccessToken)) {
            try {
                SignedJWT accessJwt = SignedJWT.parse(rawAccessToken);
                Map<String, Object> cnf = accessJwt.getJWTClaimsSet().getJSONObjectClaim("cnf");
                if (cnf == null) {
                    if (properties.isRequireCnfJkt()) {
                        return invalid("Token binding validation failed: access token missing cnf.jkt");
                    }
                    return DPoPValidationResult.valid();
                }
                Object tokenJktObj = cnf.get("jkt");
                if (!(tokenJktObj instanceof String tokenJkt) || tokenJkt.isBlank()) {
                    return invalid("Token binding validation failed: cnf.jkt missing");
                }
                if (!constantTimeEquals(tokenJkt, proofJkt)) {
                    return invalid("Token binding validation failed: cnf.jkt mismatch");
                }
            } catch (ParseException e) {
                return invalid("Token binding validation failed: malformed JWT access token");
            }
        }

        return DPoPValidationResult.valid();
    }

    static String extractAccessToken(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            return null;
        }
        String trimmed = authorizationHeader.trim();
        if (trimmed.length() > DPOP_SCHEME_PREFIX.length()
                && trimmed.regionMatches(true, 0, DPOP_SCHEME_PREFIX, 0, DPOP_SCHEME_PREFIX.length())) {
            String token = trimmed.substring(DPOP_SCHEME_PREFIX.length()).trim();
            return token.isEmpty() ? null : token;
        }
        if (trimmed.length() > BEARER_SCHEME_PREFIX.length()
                && trimmed.regionMatches(true, 0, BEARER_SCHEME_PREFIX, 0, BEARER_SCHEME_PREFIX.length())) {
            String token = trimmed.substring(BEARER_SCHEME_PREFIX.length()).trim();
            return token.isEmpty() ? null : token;
        }
        return null;
    }

    private String resolveRequestUri(ServerWebExchange exchange) {
        URI requestUri = exchange.getRequest().getURI();
        String rawPath = requestUri.getRawPath();
        String path = (rawPath == null || rawPath.isEmpty()) ? "/" : rawPath;

        String publicBaseUrl = properties.getPublicBaseUrl();
        if (publicBaseUrl != null && !publicBaseUrl.isBlank()) {
            URI base = URI.create(publicBaseUrl.trim());
            String basePath = base.getRawPath();
            String combinedPath = (basePath != null && !basePath.isEmpty() && !"/".equals(basePath))
                    ? basePath.replaceAll("/+$", "") + path
                    : path;
            return formatNormalizedUri(base.getScheme(), base.getHost(), base.getPort(), combinedPath);
        }

        HttpHeaders headers = exchange.getRequest().getHeaders();
        String forwardedProto = headers.getFirst("X-Forwarded-Proto");
        String forwardedHost = headers.getFirst("X-Forwarded-Host");
        if (forwardedProto != null && !forwardedProto.isBlank()
                && forwardedHost != null && !forwardedHost.isBlank()) {
            URI forwarded = URI.create(forwardedProto.trim() + "://" + forwardedHost.trim() + path);
            return formatNormalizedUri(forwarded.getScheme(), forwarded.getHost(), forwarded.getPort(), forwarded.getRawPath());
        }

        return formatNormalizedUri(requestUri.getScheme(), requestUri.getHost(), requestUri.getPort(), path);
    }

    private String normalizeUri(String rawUri) {
        try {
            URI parsed = URI.create(rawUri);
            if (parsed.getScheme() == null || parsed.getHost() == null) {
                return null;
            }
            String path = (parsed.getRawPath() == null || parsed.getRawPath().isEmpty()) ? "/" : parsed.getRawPath();
            return formatNormalizedUri(parsed.getScheme(), parsed.getHost(), parsed.getPort(), path);
        } catch (Exception e) {
            return null;
        }
    }

    private String formatNormalizedUri(String scheme, String host, int port, String rawPath) {
        if (scheme == null || host == null) {
            return null;
        }
        String lowerScheme = scheme.toLowerCase(Locale.ROOT);
        String lowerHost = host.toLowerCase(Locale.ROOT);
        int normalizedPort = port;
        if (("http".equals(lowerScheme) && port == 80) || ("https".equals(lowerScheme) && port == 443)) {
            normalizedPort = -1;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(lowerScheme).append("://").append(lowerHost);
        if (normalizedPort != -1) {
            sb.append(':').append(normalizedPort);
        }
        sb.append(rawPath == null || rawPath.isEmpty() ? "/" : rawPath);
        return sb.toString();
    }

    private boolean isJwtFormat(String token) {
        int firstDot = token.indexOf('.');
        if (firstDot <= 0) {
            return false;
        }
        int secondDot = token.indexOf('.', firstDot + 1);
        return secondDot > firstDot + 1 && token.indexOf('.', secondDot + 1) == -1;
    }

    private String getStringClaim(JWTClaimsSet claims, String name) {
        Object value = claims.getClaim(name);
        return value instanceof String s ? s : null;
    }

    private boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    private DPoPValidationResult invalid(String message) {
        return DPoPValidationResult.invalid(message, generateDPoPNonce());
    }

    /**
     * DPoP validation result carrying RFC 7638 thumbprint and challenge nonce on rejection.
     */
    public static class DPoPValidationResult {
        private final boolean valid;
        private final boolean missing;
        private final String errorMessage;
        private final String nonce;
        private final String jktThumbprint;
        private final String jti;

        private DPoPValidationResult(
                boolean valid,
                boolean missing,
                String errorMessage,
                String nonce,
                String jktThumbprint,
                String jti) {
            this.valid = valid;
            this.missing = missing;
            this.errorMessage = errorMessage;
            this.nonce = nonce;
            this.jktThumbprint = jktThumbprint;
            this.jti = jti;
        }

        public static DPoPValidationResult valid() {
            return new DPoPValidationResult(true, false, null, null, null, null);
        }

        public static DPoPValidationResult valid(String jktThumbprint, String jti) {
            return new DPoPValidationResult(true, false, null, null, jktThumbprint, jti);
        }

        public static DPoPValidationResult invalid(String errorMessage) {
            return new DPoPValidationResult(false, false, errorMessage, UUID.randomUUID().toString(), null, null);
        }

        public static DPoPValidationResult invalid(String errorMessage, String nonce) {
            return new DPoPValidationResult(false, false, errorMessage, nonce, null, null);
        }

        public static DPoPValidationResult missing() {
            return new DPoPValidationResult(false, true, "DPoP proof required", UUID.randomUUID().toString(), null, null);
        }

        public static DPoPValidationResult missing(String nonce) {
            return new DPoPValidationResult(false, true, "DPoP proof required", nonce, null, null);
        }

        public boolean isValid() {
            return valid;
        }

        public boolean isMissing() {
            return missing;
        }

        public String getErrorMessage() {
            return errorMessage;
        }

        public String getNonce() {
            return nonce;
        }

        public String getJktThumbprint() {
            return jktThumbprint;
        }

        public String getJti() {
            return jti;
        }
    }
}
