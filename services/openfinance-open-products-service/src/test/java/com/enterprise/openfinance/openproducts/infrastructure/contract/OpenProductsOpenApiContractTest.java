package com.enterprise.openfinance.openproducts.infrastructure.contract;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OpenProductsOpenApiContractTest {

    @Test
    void shouldExposeThePublicProductCatalogueOperation() throws IOException {
        String spec = loadSpec();

        assertThat(spec).contains("\n  /products:\n");
        assertThat(spec).contains("operationId: listProducts");
        assertThat(spec).contains("AuthorizationOptional");
        assertThat(spec).contains("ProductListResponse");
    }

    @Test
    void shouldPublishCacheAndInteractionHeaders() throws IOException {
        String spec = loadSpec();

        assertThat(spec).contains("X-FAPI-Interaction-ID:");
        assertThat(spec).contains("X-OF-Cache:");
        assertThat(spec).contains("ETag:");
        assertThat(spec).contains("'304':");
    }

    private static String loadSpec() throws IOException {
        return loadFromCandidates("open-products-service.yaml");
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
