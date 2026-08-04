package com.enterprise.openfinance.confirmationofpayee.infrastructure.contract;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConfirmationOfPayeeOpenApiContractTest {

    @Test
    void shouldExposeTheConfirmationOperation() throws IOException {
        String spec = loadSpec();

        assertThat(spec).contains("\n  /confirmation-of-payee/confirmation:\n");
        assertThat(spec).contains("operationId: confirmPayee");
        assertThat(spec).contains("ConfirmationRequest");
        assertThat(spec).contains("ConfirmationResponse");
    }

    @Test
    void shouldRequireDpopForPayeeVerification() throws IOException {
        String spec = loadSpec();

        assertThat(spec).contains("DPoP:");
        assertThat(spec).contains("name: DPoP");
        assertThat(spec).contains("in: header");
        assertThat(spec).contains("required: true");
        assertThat(spec).contains("dpopAuth:");
    }

    private static String loadSpec() throws IOException {
        return loadFromCandidates("confirmation-of-payee-service.yaml");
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
