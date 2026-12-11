package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ELMS #160 (CodeQL java/tainted-arithmetic, java/tainted-numeric-cast alerts 12-15): the JOSE (r||s)
 * to DER conversion handles attacker-supplied signature bytes, so its sizes must be bounded before any
 * length arithmetic or narrowing cast. Valid signatures must still round-trip byte-for-byte.
 */
class CbdcJoseSignatureDerUnitTest {

    private static byte[] joseToDer(byte[] jose) throws Exception {
        Method m = CbdcFapi2JwtDpopVerifier.class.getDeclaredMethod("joseToDer", byte[].class);
        m.setAccessible(true);
        try {
            return (byte[]) m.invoke(null, (Object) jose);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception cause) {
                throw cause;
            }
            throw e;
        }
    }

    /** Independent DER -> JOSE (r||s) conversion for a JCA ECDSA signature (short-form lengths only). */
    private static byte[] derToJose(byte[] der) {
        int i = 3;                       // 0x30 len 0x02
        int rLen = der[i++] & 0xff;
        byte[] r = Arrays.copyOfRange(der, i, i + rLen);
        i += rLen + 1;                   // skip 0x02
        int sLen = der[i++] & 0xff;
        byte[] s = Arrays.copyOfRange(der, i, i + sLen);
        byte[] jose = new byte[64];
        copyRight(r, jose, 0);
        copyRight(s, jose, 32);
        return jose;
    }

    private static void copyRight(byte[] src, byte[] dst, int offset) {
        int len = Math.min(src.length, 32);
        System.arraycopy(src, src.length - len, dst, offset + 32 - len, len);
    }

    @Test
    void validSignaturesRoundTripToTheCanonicalDerEncoding() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = gen.generateKeyPair();
        for (int n = 0; n < 600; n++) {
            Signature sig = Signature.getInstance("SHA256withECDSA");
            sig.initSign(kp.getPrivate());
            sig.update(("payload-" + n).getBytes(StandardCharsets.UTF_8));
            byte[] der = sig.sign();
            assertThat(joseToDer(derToJose(der))).as("signature %d", n).isEqualTo(der);
        }
    }

    @Test
    void extremeValuesStayWithinShortFormDerLengths() throws Exception {
        byte[] allHigh = new byte[64];
        Arrays.fill(allHigh, (byte) 0xFF);
        byte[] der = joseToDer(allHigh);
        assertThat(der[0]).isEqualTo((byte) 0x30);
        assertThat(der[1] & 0xff).isEqualTo(der.length - 2).isLessThan(128);
        assertThat(der.length).isEqualTo(2 + 2 + 33 + 2 + 33);

        byte[] allZero = new byte[64];
        byte[] zeroDer = joseToDer(allZero);
        assertThat(zeroDer).containsExactly(0x30, 6, 0x02, 1, 0, 0x02, 1, 0);
    }

    @Test
    void anySignatureLengthOtherThan64BytesIsRejectedBeforeAnyLengthMath() {
        for (int len : new int[]{0, 1, 31, 32, 63, 65, 66, 128, 4096}) {
            assertThatThrownBy(() -> joseToDer(new byte[len]))
                    .as("length %d", len)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> joseToDer(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
