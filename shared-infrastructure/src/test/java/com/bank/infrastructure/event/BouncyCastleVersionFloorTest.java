package com.bank.infrastructure.event;

import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class BouncyCastleVersionFloorTest {

    @Test
    void shouldPinBouncyCastleProviderAndPkixAtPatchedFloor187OrHigher() {
        BouncyCastleProvider provider = new BouncyCastleProvider();
        String providerVersion = provider.getVersionStr();
        assertThat(compareVersion(providerVersion, "1.87"))
                .withFailMessage("Expected bcprov version >= 1.87 (GHSA-9pwp-9qqc-pr26 / GHSA-qp49-qgx5-5m26), got %s", providerVersion)
                .isGreaterThanOrEqualTo(0);

        String bcpkixLocation = X509CertificateHolder.class.getProtectionDomain().getCodeSource().getLocation().toString();
        assertThat(bcpkixLocation)
                .withFailMessage("Expected bcpkix-jdk18on >= 1.87 jar, got %s", bcpkixLocation)
                .contains("bcpkix-jdk18on-1.87");
    }

    private static int compareVersion(String actual, String minimum) {
        String[] actualParts = actual.trim().split("\\.");
        String[] minParts = minimum.trim().split("\\.");
        int maxLen = Math.max(actualParts.length, minParts.length);
        for (int i = 0; i < maxLen; i++) {
            int a = i < actualParts.length ? Integer.parseInt(actualParts[i].replaceAll("[^0-9]", "")) : 0;
            int b = i < minParts.length ? Integer.parseInt(minParts[i].replaceAll("[^0-9]", "")) : 0;
            if (a != b) {
                return Integer.compare(a, b);
            }
        }
        return 0;
    }
}
