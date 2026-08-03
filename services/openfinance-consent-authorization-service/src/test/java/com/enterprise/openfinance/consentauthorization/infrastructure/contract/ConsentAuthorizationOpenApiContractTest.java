package com.enterprise.openfinance.consentauthorization.infrastructure.contract;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConsentAuthorizationOpenApiContractTest {

    @Test
    void shouldContainImplementedConsentLifecycleEndpoints() throws IOException {
        String spec = loadSpec();

        assertThat(spec).contains("\n  /consents:\n");
        assertThat(spec).contains("\n  /consents/{ConsentId}:\n");
        assertThat(spec).contains("\n  /consents/{ConsentId}/authorize:\n");
        assertThat(spec).contains("\n  /consents/{ConsentId}/revoke:\n");
    }

    @Test
    void shouldRequireDpopForConsentOperations() throws IOException {
        String spec = loadSpec();

        assertThat(spec).contains("DPoP:");
        assertThat(spec).contains("name: DPoP");
        assertThat(spec).contains("in: header");
        assertThat(spec).contains("required: true");
        assertThat(spec).contains("dpopAuth:");
    }

    private static String loadSpec() throws IOException {
        return loadFromCandidates("consent-authorization-service.yaml");
    }

    private static String loadFromCandidates(String fileName) throws IOException {
        List<Path> candidates = List.of(
                Path.of("api/openapi", fileName),
                Path.of("../api/openapi", fileName),
                Path.of("../../api/openapi", fileName),
                Path.of("../../../api/openapi", fileName)
        );
        for (Path candidate : candidates) {
            if (Files.exists(candidate)) {
                return Files.readString(candidate);
            }
        }
        throw new IOException("Unable to locate " + fileName);
    }
}
