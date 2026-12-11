package com.amanahfi.cbdc.journeys.infrastructure.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PSSParameterSpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class CbdcFapi2JwtDpopVerifier {

    private static final Set<String> ALLOWED_ALGS = Set.of("ES256", "RS256", "PS256");
    private static final Set<String> PRIVATE_JWK_FIELDS = Set.of("d", "p", "q", "dp", "dq", "qi", "oth", "k");

    private final CbdcFapi2SecurityProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final CbdcRoleClaimsMapper roleClaimsMapper;
    private final ConcurrentHashMap<String, Instant> seenJtis = new ConcurrentHashMap<>();
    private final JwtDecoder keycloakJwtDecoder;

    public CbdcFapi2JwtDpopVerifier(
            CbdcFapi2SecurityProperties properties,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this(properties, objectMapper, clock, null, null);
    }

    /** #160: roles from the given claims mapper (Keycloak realm_access + resource_access by default). */
    public CbdcFapi2JwtDpopVerifier(
            CbdcFapi2SecurityProperties properties,
            ObjectMapper objectMapper,
            Clock clock,
            CbdcRoleClaimsMapper roleClaimsMapper
    ) {
        this(properties, objectMapper, clock, roleClaimsMapper, null);
    }

    /**
     * ADR-019: when a Keycloak {@link JwtDecoder} is present, the access token signature, issuer, audience
     * and lifetime are validated by Spring Security against the realm JWKS; DPoP binding is still enforced here.
     * Roles always come from the one role mapper (#160 {@link CbdcRoleClaimsMapper}).
     */
    public CbdcFapi2JwtDpopVerifier(
            CbdcFapi2SecurityProperties properties,
            ObjectMapper objectMapper,
            Clock clock,
            CbdcRoleClaimsMapper roleClaimsMapper,
            JwtDecoder keycloakJwtDecoder
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.roleClaimsMapper = roleClaimsMapper != null
                ? roleClaimsMapper
                : new KeycloakRoleClaimsMapper(properties.effectiveKeycloakClientId());
        this.keycloakJwtDecoder = keycloakJwtDecoder;
    }

    public VerifiedPrincipal verify(HttpServletRequest request) {
        if (keycloakJwtDecoder == null && properties.getTrustedPublicKeysSpki().isEmpty()) {
            throw new BadCredentialsException("CBDC journeys trusted JWKS keys are not configured (fail-closed)");
        }
        if (properties.getExpectedIssuer() == null || properties.getExpectedIssuer().isBlank()
                || properties.getExpectedAudience() == null || properties.getExpectedAudience().isBlank()) {
            throw new BadCredentialsException("CBDC journeys JWT expectedIssuer/expectedAudience are not configured (fail-closed)");
        }
        RequestCredentials credentials = requireRequestCredentials(request);
        String accessToken = credentials.accessToken();
        String dpopHeader = credentials.dpopProof();

        JsonNode accessClaims = verifyAccessToken(accessToken);
        String cnfJkt = accessClaims.path("cnf").path("jkt").asText("").trim();
        if (cnfJkt.isEmpty()) {
            throw new BadCredentialsException("Access token missing cnf.jkt confirmation thumbprint");
        }

        String expectedAth = sha256Base64Url(accessToken.getBytes(StandardCharsets.US_ASCII));
        String verifiedThumbprint = verifyDpopProof(dpopHeader.trim(), request, expectedAth, cnfJkt);

        Set<String> scopes = new LinkedHashSet<>();
        JsonNode scopeNode = accessClaims.get("scope");
        if (scopeNode != null && scopeNode.isTextual()) {
            for (String item : scopeNode.asText().trim().split("\\s+")) {
                if (!item.isBlank()) {
                    scopes.add(item);
                }
            }
        }
        JsonNode scpNode = accessClaims.get("scp");
        if (scpNode != null && scpNode.isArray()) {
            for (JsonNode item : scpNode) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    scopes.add(item.asText().trim());
                }
            }
        }

        List<GrantedAuthority> authorities = new ArrayList<>();
        for (String scope : scopes) {
            authorities.add(new SimpleGrantedAuthority("SCOPE_" + scope));
        }
        // Known-role authorities only (CodeQL java/user-controlled-bypass); mapped roles stay on VerifiedPrincipal for ADR-019 guards.
        Set<String> roles = Set.copyOf(roleClaimsMapper.rolesFrom(accessClaims));
        for (String grantedRole : CbdcRoles.grantedAuthoritiesFor(roles)) {
            authorities.add(new SimpleGrantedAuthority(grantedRole));
        }
        JsonNode acrNode = accessClaims.get("acr");
        String acr = (acrNode != null && acrNode.isTextual() && !acrNode.asText().isBlank()) ? acrNode.asText().trim() : null;

        JsonNode subNode = accessClaims.get("sub");
        if (subNode == null || !subNode.isTextual() || subNode.asText().trim().isEmpty()) {
            throw new BadCredentialsException("Access token missing sub claim");
        }
        String subject = subNode.asText().trim();
        JsonNode kycNode = accessClaims.get("kyc_status");
        String kycStatus = (kycNode != null && kycNode.isTextual() && !kycNode.asText().isBlank())
                ? kycNode.asText().trim().toUpperCase()
                : null;
        return new VerifiedPrincipal(subject, verifiedThumbprint, Set.copyOf(scopes), List.copyOf(authorities), kycStatus, roles, acr);
    }

    /** Presented credentials after the fail-closed request guards (all rejections happen here, nothing else runs). */
    private record RequestCredentials(String accessToken, String dpopProof) {
    }

    private static RequestCredentials requireRequestCredentials(HttpServletRequest request) {
        String interactionId = request.getHeader("X-FAPI-Interaction-ID");
        if (interactionId == null || interactionId.isBlank()) {
            throw new BadCredentialsException("X-FAPI-Interaction-ID header is required");
        }
        try {
            UUID.fromString(interactionId.trim());
        } catch (IllegalArgumentException ex) {
            throw new BadCredentialsException("X-FAPI-Interaction-ID must be a valid UUID", ex);
        }

        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("DPoP ")) {
            throw new BadCredentialsException("Authorization header with DPoP scheme is required");
        }
        String accessToken = authHeader.substring("DPoP ".length()).trim();
        if (accessToken.isEmpty()) {
            throw new BadCredentialsException("Access token is empty");
        }

        String dpopHeader = request.getHeader("DPoP");
        if (dpopHeader == null || dpopHeader.isBlank()) {
            throw new BadCredentialsException("DPoP proof header is required");
        }
        return new RequestCredentials(accessToken, dpopHeader);
    }

    private JsonNode verifyAccessToken(String token) {
        String[] parts = splitCompactJwt(token);
        if (keycloakJwtDecoder != null) {
            try {
                keycloakJwtDecoder.decode(token);
            } catch (JwtException ex) {
                throw new BadCredentialsException("Access token rejected by Keycloak JWT validation", ex);
            }
            return decodeJson(parts[1], "JWT payload");
        }
        JsonNode header = decodeJson(parts[0], "JWT header");
        String alg = header.path("alg").asText("");
        if (!ALLOWED_ALGS.contains(alg)) {
            throw new BadCredentialsException("Disallowed JWT algorithm: " + alg);
        }
        String kid = header.path("kid").asText("").trim();
        String spki = kid.isEmpty() ? null : properties.getTrustedPublicKeysSpki().get(kid);
        if (spki == null || spki.isBlank()) {
            throw new BadCredentialsException("Unknown or untrusted JWT kid");
        }
        PublicKey publicKey = parseSpkiPublicKey(spki, alg);
        verifySignature(alg, publicKey, parts[0] + "." + parts[1], Base64.getUrlDecoder().decode(parts[2]));

        JsonNode claims = decodeJson(parts[1], "JWT payload");
        Instant now = Instant.now(clock);
        long exp = claims.path("exp").asLong(-1L);
        if (exp <= 0 || Instant.ofEpochSecond(exp).plusSeconds(30).isBefore(now)) {
            throw new BadCredentialsException("Access token expired");
        }
        if (claims.hasNonNull("nbf")) {
            long nbf = claims.path("nbf").asLong();
            if (Instant.ofEpochSecond(nbf).minusSeconds(30).isAfter(now)) {
                throw new BadCredentialsException("Access token not yet valid");
            }
        }
        if (!properties.getExpectedIssuer().equals(claims.path("iss").asText(""))) {
            throw new BadCredentialsException("Access token issuer mismatch");
        }
        JsonNode aud = claims.get("aud");
        boolean matched = aud != null && ((aud.isTextual() && properties.getExpectedAudience().equals(aud.asText()))
                || (aud.isArray() && containsText(aud, properties.getExpectedAudience())));
        if (!matched) {
            throw new BadCredentialsException("Access token audience mismatch");
        }
        return claims;
    }

    private String verifyDpopProof(String dpopJwt, HttpServletRequest request, String expectedAth, String expectedCnfJkt) {
        String[] parts = splitCompactJwt(dpopJwt);
        JsonNode header = decodeJson(parts[0], "DPoP header");
        if (!"dpop+jwt".equalsIgnoreCase(header.path("typ").asText(""))) {
            throw new BadCredentialsException("DPoP typ must be dpop+jwt");
        }
        String alg = header.path("alg").asText("");
        if (!ALLOWED_ALGS.contains(alg)) {
            throw new BadCredentialsException("Disallowed DPoP JWS algorithm");
        }
        JsonNode jwk = header.get("jwk");
        if (jwk == null || !jwk.isObject()) {
            throw new BadCredentialsException("DPoP proof missing jwk header");
        }
        for (String privateField : PRIVATE_JWK_FIELDS) {
            if (jwk.has(privateField)) {
                throw new BadCredentialsException("DPoP jwk must not contain private key parameters");
            }
        }
        PublicKey dpopPublicKey = parsePublicJwk(jwk, alg);
        verifySignature(alg, dpopPublicKey, parts[0] + "." + parts[1], Base64.getUrlDecoder().decode(parts[2]));

        String thumbprint = computeRfc7638Thumbprint(jwk);
        if (!constantTimeEquals(thumbprint, expectedCnfJkt)) {
            throw new BadCredentialsException("DPoP jwk thumbprint does not match cnf.jkt");
        }

        JsonNode claims = decodeJson(parts[1], "DPoP claims");
        String jti = claims.path("jti").asText("").trim();
        if (jti.isEmpty()) {
            throw new BadCredentialsException("DPoP jti is required");
        }
        String htm = claims.path("htm").asText("");
        if (!htm.equalsIgnoreCase(request.getMethod())) {
            throw new BadCredentialsException("DPoP htm mismatch");
        }
        String htu = claims.path("htu").asText("");
        if (!normalizeHtu(htu).equals(canonicalRequestHtu(request))) {
            throw new BadCredentialsException("DPoP htu mismatch");
        }
        long iat = claims.path("iat").asLong(-1L);
        Instant now = Instant.now(clock);
        long skew = Math.max(1L, properties.getMaxDpopIatSkewSeconds());
        Instant iatInstant = Instant.ofEpochSecond(iat);
        if (iat <= 0 || iatInstant.isBefore(now.minusSeconds(skew)) || iatInstant.isAfter(now.plusSeconds(skew))) {
            throw new BadCredentialsException("DPoP iat outside valid window");
        }
        String ath = claims.path("ath").asText("");
        if (!constantTimeEquals(ath, expectedAth)) {
            throw new BadCredentialsException("DPoP ath mismatch");
        }
        if (!consumeJti(thumbprint, jti, now, Duration.ofSeconds(Math.max(30L, properties.getJtiTtlSeconds())))) {
            throw new BadCredentialsException("DPoP jti replay detected");
        }
        return thumbprint;
    }

    private boolean consumeJti(String thumbprint, String jti, Instant now, Duration ttl) {
        int maxEntries = Math.max(16, properties.getJtiCacheMaxEntries());
        if (seenJtis.size() >= maxEntries / 2) {
            seenJtis.entrySet().removeIf(e -> !e.getValue().isAfter(now));
        }
        String key = thumbprint + ":" + jti;
        AtomicBoolean inserted = new AtomicBoolean(false);
        seenJtis.compute(key, (ignored, exp) -> {
            if (exp != null && exp.isAfter(now)) {
                return exp;
            }
            inserted.set(true);
            return now.plus(ttl);
        });
        while (seenJtis.size() > maxEntries) {
            seenJtis.entrySet().stream()
                    .min(Comparator.comparing(Map.Entry::getValue))
                    .map(Map.Entry::getKey)
                    .ifPresent(seenJtis::remove);
        }
        return inserted.get();
    }

    private static String[] splitCompactJwt(String jwt) {
        String[] parts = jwt.split("\\.");
        if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) {
            throw new BadCredentialsException("Malformed compact JWS");
        }
        return parts;
    }

    private JsonNode decodeJson(String b64u, String label) {
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(b64u);
            return objectMapper.readTree(decoded);
        } catch (Exception ex) {
            throw new BadCredentialsException("Invalid " + label, ex);
        }
    }

    private static PublicKey parseSpkiPublicKey(String base64OrPem, String alg) {
        try {
            String cleaned = base64OrPem
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] der = Base64.getDecoder().decode(cleaned);
            String keyType = "ES256".equals(alg) ? "EC" : "RSA";
            return KeyFactory.getInstance(keyType).generatePublic(new X509EncodedKeySpec(der));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new BadCredentialsException("Invalid trusted SPKI public key", ex);
        }
    }

    private static PublicKey parsePublicJwk(JsonNode jwk, String alg) {
        try {
            String kty = jwk.path("kty").asText("");
            if ("ES256".equals(alg) && "EC".equals(kty)) {
                if (!"P-256".equals(jwk.path("crv").asText(""))) {
                    throw new BadCredentialsException("ES256 requires P-256 curve");
                }
                BigInteger x = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.path("x").asText()));
                BigInteger y = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.path("y").asText()));
                AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
                params.init(new ECGenParameterSpec("secp256r1"));
                ECParameterSpec ecSpec = params.getParameterSpec(ECParameterSpec.class);
                return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), ecSpec));
            }
            if (("RS256".equals(alg) || "PS256".equals(alg)) && "RSA".equals(kty)) {
                BigInteger n = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.path("n").asText()));
                BigInteger e = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.path("e").asText()));
                RSAPublicKey pub = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, e));
                if (pub.getModulus().bitLength() < 2048) {
                    throw new BadCredentialsException("RSA DPoP key must be >= 2048 bits");
                }
                return pub;
            }
            throw new BadCredentialsException("Mismatched JWK key type for algorithm " + alg);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new BadCredentialsException("Invalid DPoP public JWK", ex);
        }
    }

    private static void verifySignature(String alg, PublicKey key, String signingInput, byte[] signatureBytes) {
        try {
            Signature sig;
            byte[] verifyBytes = signatureBytes;
            if ("ES256".equals(alg)) {
                if (!(key instanceof ECPublicKey)) {
                    throw new BadCredentialsException("ES256 requires EC public key");
                }
                sig = Signature.getInstance("SHA256withECDSA");
                verifyBytes = signatureBytes.length == 64 ? joseToDer(signatureBytes) : signatureBytes;
            } else if ("RS256".equals(alg)) {
                if (!(key instanceof RSAPublicKey)) {
                    throw new BadCredentialsException("RS256 requires RSA public key");
                }
                sig = Signature.getInstance("SHA256withRSA");
            } else if ("PS256".equals(alg)) {
                if (!(key instanceof RSAPublicKey)) {
                    throw new BadCredentialsException("PS256 requires RSA public key");
                }
                sig = Signature.getInstance("RSASSA-PSS");
                sig.setParameter(new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1));
            } else {
                throw new BadCredentialsException("Unsupported JWS algorithm");
            }
            sig.initVerify(key);
            sig.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            if (!sig.verify(verifyBytes)) {
                throw new BadCredentialsException("Invalid JWS signature");
            }
        } catch (GeneralSecurityException ex) {
            throw new BadCredentialsException("JWS signature verification failed", ex);
        }
    }

    private static final int ES256_COORDINATE_BYTES = 32;
    private static final int ES256_JOSE_SIGNATURE_BYTES = 2 * ES256_COORDINATE_BYTES;
    /** A 32-byte unsigned integer needs at most one extra sign byte in DER. */
    private static final int MAX_DER_INTEGER_BYTES = ES256_COORDINATE_BYTES + 1;

    /**
     * Converts a JOSE ES256 signature (r||s, exactly 64 bytes) to DER. The input is attacker supplied, so
     * its size is checked first and every derived length is bounded before it is written (always short-form).
     */
    private static byte[] joseToDer(byte[] joseSignature) {
        if (joseSignature == null || joseSignature.length != ES256_JOSE_SIGNATURE_BYTES) {
            throw new IllegalArgumentException("ES256 JOSE signature must be exactly 64 bytes");
        }
        byte[] r = unsignedBytes(joseSignature, 0);
        byte[] s = unsignedBytes(joseSignature, ES256_COORDINATE_BYTES);
        if (r.length > MAX_DER_INTEGER_BYTES || s.length > MAX_DER_INTEGER_BYTES) {
            throw new IllegalArgumentException("ES256 signature integers out of range");
        }
        // both lengths are now within 1..33, so the sum is at most 70 (short-form DER length)
        int sequenceBytes = 2 + r.length + 2 + s.length;
        java.io.ByteArrayOutputStream der = new java.io.ByteArrayOutputStream(sequenceBytes + 2);
        der.write(0x30);
        der.write(sequenceBytes);
        der.write(0x02);
        der.write(r.length);
        der.write(r, 0, r.length);
        der.write(0x02);
        der.write(s.length);
        der.write(s, 0, s.length);
        return der.toByteArray();
    }

    /** DER INTEGER content for the 32-byte unsigned value at {@code offset}: minimal, with a sign byte if needed. */
    private static byte[] unsignedBytes(byte[] src, int offset) {
        int start = offset;
        int end = offset + ES256_COORDINATE_BYTES;
        while (start < end - 1 && src[start] == 0) {
            start++;
        }
        int sliceLen = end - start;
        boolean needsSignPad = (src[start] & 0x80) != 0;
        byte[] out = new byte[sliceLen + (needsSignPad ? 1 : 0)];
        System.arraycopy(src, start, out, needsSignPad ? 1 : 0, sliceLen);
        return out;
    }

    public static String computeRfc7638Thumbprint(JsonNode jwk) {
        String kty = jwk.path("kty").asText("");
        String canonical;
        if ("EC".equals(kty)) {
            canonical = "{\"crv\":\"" + jwk.path("crv").asText("") + "\",\"kty\":\"EC\",\"x\":\""
                    + jwk.path("x").asText("") + "\",\"y\":\"" + jwk.path("y").asText("") + "\"}";
        } else if ("RSA".equals(kty)) {
            canonical = "{\"e\":\"" + jwk.path("e").asText("") + "\",\"kty\":\"RSA\",\"n\":\""
                    + jwk.path("n").asText("") + "\"}";
        } else {
            throw new BadCredentialsException("Unsupported JWK kty for RFC 7638 thumbprint");
        }
        return sha256Base64Url(canonical.getBytes(StandardCharsets.UTF_8));
    }

    private static String canonicalRequestHtu(HttpServletRequest request) {
        String scheme = request.getScheme() == null ? "http" : request.getScheme().toLowerCase();
        String host = request.getServerName() == null ? "localhost" : request.getServerName().toLowerCase();
        int port = request.getServerPort();
        boolean def = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443) || port <= 0;
        String path = request.getRequestURI() == null ? "" : request.getRequestURI();
        return scheme + "://" + host + (def ? "" : ":" + port) + path;
    }

    private static String normalizeHtu(String raw) {
        try {
            URI uri = URI.create(raw.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                throw new BadCredentialsException("DPoP htu must be an absolute URI");
            }
            String scheme = uri.getScheme().toLowerCase();
            String host = uri.getHost().toLowerCase();
            int port = uri.getPort();
            boolean def = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443) || port < 0;
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            return scheme + "://" + host + (def ? "" : ":" + port) + path;
        } catch (IllegalArgumentException ex) {
            throw new BadCredentialsException("Invalid DPoP htu URI", ex);
        }
    }

    private static boolean containsText(JsonNode array, String expected) {
        for (JsonNode item : array) {
            if (expected.equals(item.asText(""))) {
                return true;
            }
        }
        return false;
    }

    private static String sha256Base64Url(byte[] input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.US_ASCII),
                b.getBytes(StandardCharsets.US_ASCII)
        );
    }

    public record VerifiedPrincipal(
            String subject,
            String dpopJkt,
            Set<String> scopes,
            List<GrantedAuthority> authorities,
            String kycStatus,
            Set<String> roles,
            String acr
    ) {
        public VerifiedPrincipal {
            roles = roles == null ? Set.of() : Set.copyOf(roles);
        }

        public VerifiedPrincipal(
                String subject,
                String dpopJkt,
                Set<String> scopes,
                List<GrantedAuthority> authorities,
                String kycStatus
        ) {
            this(subject, dpopJkt, scopes, authorities, kycStatus, Set.of(), null);
        }

        public VerifiedPrincipal(
                String subject,
                String dpopJkt,
                Set<String> scopes,
                List<GrantedAuthority> authorities
        ) {
            this(subject, dpopJkt, scopes, authorities, null, Set.of(), null);
        }

        /** True when this verified principal holds the given known role (see {@link CbdcRoles}). */
        public boolean hasRole(String role) {
            String granted = CbdcRoles.authority(role);
            for (GrantedAuthority a : authorities) {
                if (granted.equals(a.getAuthority())) {
                    return true;
                }
            }
            return false;
        }
    }
}
