package com.amanahfi.platform.security.application;

import com.amanahfi.platform.security.domain.DPoPToken;
import com.amanahfi.platform.security.infrastructure.adapter.DPoPNonceStoreAdapter;
import com.amanahfi.platform.security.port.out.JWKValidationClient;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("unit")
class DPoPValidationServiceTest {

    @Test
    void shouldValidateUserBoundNonceProofRejectReplayAndSupportRevocation() throws Exception {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            DPoPNonceStoreAdapter store = new DPoPNonceStoreAdapter(Optional.empty(), executor);
            JWKValidationClient jwkClient = mock(JWKValidationClient.class);
            when(jwkClient.verifySignature(anyString(), any())).thenReturn(true);
            when(jwkClient.calculateJWKThumbprint(any())).thenReturn("thumb-1");

            DPoPValidationService service = new DPoPValidationService(jwkClient, store);
            String nonce = service.generateDPoPNonce("user-alice");

            String accessToken = "access-jwt-token";
            String ath = sha256Hex(accessToken);
            String rawJwt = buildRawJwt(nonce, "POST", "https://api.amanahfi.ae/cbdc/transfer", "thumb-1", ath, "jti-1");
            DPoPToken parsed = DPoPToken.fromRawToken(rawJwt, "POST", "https://api.amanahfi.ae/cbdc/transfer");

            service.validateDPoPToken(parsed, accessToken, "POST", "https://api.amanahfi.ae/cbdc/transfer");

            // Replay same jti / reused nonce is rejected fail-closed
            assertThatThrownBy(() -> service.validateDPoPToken(
                    parsed, accessToken, "POST", "https://api.amanahfi.ae/cbdc/transfer"))
                    .isInstanceOf(DPoPValidationService.DPoPValidationException.class);

            // Second user-bound nonce revoked before proof arrives fails validation
            String revokedNonce = service.generateDPoPNonce("user-alice");
            service.revokeDPoPNoncesForUser("user-alice");
            DPoPToken revokedProof = buildProofToken(revokedNonce, "POST", "https://api.amanahfi.ae/cbdc/transfer", "thumb-1", ath, "jti-2");
            assertThatThrownBy(() -> service.validateDPoPToken(
                    revokedProof, accessToken, "POST", "https://api.amanahfi.ae/cbdc/transfer"))
                    .isInstanceOf(DPoPValidationService.DPoPValidationException.class);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldRejectInvalidProofBindingsAndExposeRequiredEndpointHelpers() {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            DPoPNonceStoreAdapter store = new DPoPNonceStoreAdapter(Optional.empty(), executor);
            JWKValidationClient jwkClient = mock(JWKValidationClient.class);
            when(jwkClient.verifySignature(anyString(), any())).thenReturn(true);
            when(jwkClient.calculateJWKThumbprint(any())).thenReturn("thumb-1");
            DPoPValidationService service = new DPoPValidationService(jwkClient, store);

            DPoPToken valid = buildProofToken(null, "GET", "https://api.amanahfi.ae/payments/1", "thumb-1", null, "jti-3");
            assertThatThrownBy(() -> service.validateDPoPToken(valid, null, "POST", "https://api.amanahfi.ae/payments/1"))
                    .isInstanceOf(DPoPValidationService.DPoPValidationException.class);
            assertThatThrownBy(() -> service.validateDPoPToken(valid, null, "GET", "https://api.amanahfi.ae/other"))
                    .isInstanceOf(DPoPValidationService.DPoPValidationException.class);
            assertThatThrownBy(() -> service.validateDPoPToken(valid, "tok", "GET", "https://api.amanahfi.ae/payments/1"))
                    .isInstanceOf(DPoPValidationService.DPoPValidationException.class);

            when(jwkClient.calculateJWKThumbprint(any())).thenReturn("other-thumb");
            assertThatThrownBy(() -> service.validateDPoPToken(valid, null, "GET", "https://api.amanahfi.ae/payments/1"))
                    .isInstanceOf(DPoPValidationService.DPoPValidationException.class);

            when(jwkClient.verifySignature(anyString(), any())).thenReturn(false);
            assertThatThrownBy(() -> service.validateDPoPToken(valid, null, "GET", "https://api.amanahfi.ae/payments/1"))
                    .isInstanceOf(DPoPValidationService.DPoPValidationException.class);

            assertThat(service.isDPoPRequired("POST", "/api/v1/cbdc/transfer", "c1")).isTrue();
            assertThat(service.isDPoPRequired("POST", "/api/v1/payments/init", "c1")).isTrue();
            assertThat(service.isDPoPRequired("GET", "/actuator/health", "c1")).isFalse();

            var err = service.createErrorResponse("use_dpop_nonce", "Nonce required", "n-123");
            assertThat(err.getNonce()).isEqualTo("n-123");
            assertThat(err.getError()).isEqualTo("use_dpop_nonce");

            assertThatThrownBy(() -> service.generateDPoPNonce(" "))
                    .isInstanceOf(DPoPValidationService.DPoPValidationException.class);
            assertThatThrownBy(() -> DPoPToken.fromRawToken("not-a-jwt", "GET", "/"))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> DPoPToken.builder().build().validate())
                    .isInstanceOf(IllegalArgumentException.class);
        } finally {
            executor.shutdownNow();
        }
    }

    private static DPoPToken buildProofToken(String nonce, String method, String uri, String jkt, String ath, String jti) {
        return DPoPToken.builder()
                .header(Map.of("alg", "ES256", "typ", "dpop+jwt", "jwk", Map.of("kty", "EC", "crv", "P-256")))
                .payload(Map.of("jti", jti))
                .signature("sig")
                .rawToken("hdr.pay.sig")
                .httpMethod(method)
                .httpUri(uri)
                .jwkThumbprint(jkt)
                .accessTokenHash(ath)
                .issuedAt(Instant.now().minusSeconds(5))
                .expiresAt(Instant.now().plusSeconds(60))
                .tokenId(jti)
                .nonce(nonce)
                .build();
    }

    private static String buildRawJwt(String nonce, String method, String uri, String jkt, String ath, String jti) {
        long iat = Instant.now().minusSeconds(5).getEpochSecond();
        long exp = Instant.now().plusSeconds(60).getEpochSecond();
        String hdr = "{\"alg\":\"ES256\",\"typ\":\"dpop+jwt\",\"jwk\":{\"kty\":\"EC\",\"crv\":\"P-256\"}}";
        String pay = "{\"jti\":\"" + jti + "\",\"htm\":\"" + method + "\",\"htu\":\"" + uri
                + "\",\"jkt\":\"" + jkt + "\",\"ath\":\"" + ath + "\",\"nonce\":\"" + nonce
                + "\",\"iat\":" + iat + ",\"exp\":" + exp + "}";
        var enc = Base64.getUrlEncoder().withoutPadding();
        return enc.encodeToString(hdr.getBytes(StandardCharsets.UTF_8))
                + "." + enc.encodeToString(pay.getBytes(StandardCharsets.UTF_8))
                + ".sig";
    }

    private static String sha256Hex(String input) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) {
                sb.append('0');
            }
            sb.append(hex);
        }
        return sb.toString();
    }
}
