package com.bank.parity.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/**
 * RFC 9449 proof JWTs: {@code typ=dpop+jwt}, ES256, the public key in {@code jwk}; claims htm, htu (request URL
 * without query and fragment), iat, a fresh jti, when a token is given ath = base64url(SHA-256(token)), and the
 * server's {@code DPoP-Nonce} as {@code nonce} when one was asked for.
 */
public final class DpopProof {

    private static final JOSEObjectType TYPE = new JOSEObjectType("dpop+jwt");

    private DpopProof() {
    }

    public static String create(ECKey key, String method, String url, String accessToken) {
        return create(key, method, url, accessToken, null);
    }

    /** With {@code nonce}: the value a server sent in {@code DPoP-Nonce} (RFC 9449 section 8 and 9). */
    public static String create(ECKey key, String method, String url, String accessToken, String nonce) {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .claim("htm", method.toUpperCase(Locale.ROOT))
                .claim("htu", htu(url))
                .issueTime(new Date())
                .jwtID(UUID.randomUUID().toString());
        if (accessToken != null) {
            claims.claim("ath", ath(accessToken));
        }
        if (nonce != null) {
            claims.claim("nonce", nonce);
        }
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(TYPE)
                    .jwk(key.toPublicJWK()).build(), claims.build());
            jwt.sign(new ECDSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    static String htu(String url) {
        int cut = url.length();
        int q = url.indexOf('?');
        int f = url.indexOf('#');
        if (q >= 0) {
            cut = q;
        }
        if (f >= 0 && f < cut) {
            cut = f;
        }
        return url.substring(0, cut);
    }

    static String ath(String accessToken) {
        try {
            return Base64URL.encode(MessageDigest.getInstance("SHA-256")
                    .digest(accessToken.getBytes(StandardCharsets.US_ASCII))).toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
