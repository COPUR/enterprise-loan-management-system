package com.enterprise.openfinance.bankingmetadata.infrastructure.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class GradleBuildContractTest {

    @Test
    void bankingSecurityConventionsCoercesHasNvdApiKeyToBoolean() throws IOException {
        String script = readRelative("buildSrc/src/main/groovy/banking-security-conventions.gradle");
        assertThat(script)
                .doesNotContain("def hasNvdApiKey = nvdApiKey\n")
                .contains("boolean hasNvdApiKey =");
    }

    @Test
    void bankingSecurityConventionsEvaluatesConfiguredMainJavaSourceDirs() throws IOException {
        String script = readRelative("buildSrc/src/main/groovy/banking-security-conventions.gradle");
        assertThat(script)
                .doesNotContain("def hasMainJavaSources = !collectJavaFiles(sourceJavaDir).isEmpty()")
                .contains("sourceSets.main.java.srcDirs")
                .contains("afterEvaluate");
    }

    @Test
    void metadataServiceRegistersContractTestTask() throws IOException {
        String buildGradle = readRelative("services/openfinance-banking-metadata-service/build.gradle");
        assertThat(buildGradle)
                .contains("tasks.register('contractTest', Test)")
                .contains("com.enterprise.openfinance.bankingmetadata.infrastructure.contract.*");
    }

    private static String readRelative(String pathFromRepoRoot) throws IOException {
        for (String prefix : List.of("", "../", "../../", "../../../")) {
            Path candidate = Path.of(prefix + pathFromRepoRoot);
            if (Files.exists(candidate)) {
                return Files.readString(candidate);
            }
        }
        throw new IOException("Unable to locate " + pathFromRepoRoot);
    }
}
