package com.enterprise.openfinance.confirmationofpayee.infrastructure.contract;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConfirmationOfPayeeOpenApiContractTest {

    @Test
    void shouldContainConfirmationEndpoint() throws IOException {
        String spec = loadSpec();

        assertThat(spec).contains("\n  /confirmation-of-payee/confirmation:\n    post:\n");
        assertThat(spec).contains("operationId: confirmPayee");
    }

    @Test
    void shouldRequireDpopProofForConfirmation() throws IOException {
        String spec = loadSpec();

        assertThat(spec).contains("\n        - dpopAuth: []\n");
        assertThat(spec).contains("\n    DPoP:\n      name: DPoP\n      in: header\n      required: true\n");
    }

    private static String loadSpec() throws IOException {
        List<Path> candidates = List.of(
                Path.of("api/openapi/confirmation-of-payee-service.yaml"),
                Path.of("../api/openapi/confirmation-of-payee-service.yaml"),
                Path.of("../../api/openapi/confirmation-of-payee-service.yaml"),
                Path.of("../../../api/openapi/confirmation-of-payee-service.yaml")
        );

        for (Path candidate : candidates) {
            if (Files.exists(candidate)) {
                return Files.readString(candidate);
            }
        }

        throw new IOException("Unable to locate confirmation-of-payee-service.yaml");
    }
}
