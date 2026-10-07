package com.enterprise.openfinance.atmdirectory.infrastructure.contract;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AtmDirectoryOpenApiContractTest {

    @Test
    void shouldContainAtmListEndpoint() throws IOException {
        String spec = loadSpec();

        assertThat(spec).contains("\n  /atms:\n    get:\n");
        assertThat(spec).contains("operationId: listAtms");
    }

    @Test
    void shouldKeepAtmDirectoryPublic() throws IOException {
        String spec = loadSpec();

        assertThat(spec).doesNotContainPattern("\n\\s+security:");
        assertThat(spec).contains("\n    AuthorizationOptional:\n      name: Authorization\n      in: header\n      required: false\n");
    }

    private static String loadSpec() throws IOException {
        List<Path> candidates = List.of(
                Path.of("api/openapi/atm-directory-service.yaml"),
                Path.of("../api/openapi/atm-directory-service.yaml"),
                Path.of("../../api/openapi/atm-directory-service.yaml"),
                Path.of("../../../api/openapi/atm-directory-service.yaml")
        );

        for (Path candidate : candidates) {
            if (Files.exists(candidate)) {
                return Files.readString(candidate);
            }
        }

        throw new IOException("Unable to locate atm-directory-service.yaml");
    }
}
