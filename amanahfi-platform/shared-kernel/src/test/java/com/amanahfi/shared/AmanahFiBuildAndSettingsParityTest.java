package com.amanahfi.shared;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AmanahFiBuildAndSettingsParityTest {

    private static final List<String> REQUIRED_AMANAHFI_MODULES = List.of(
            "onboarding-context",
            "accounts-context",
            "payments-context",
            "murabaha-context",
            "compliance-context",
            "event-streaming",
            "shared-kernel",
            "api-gateway"
    );

    @Test
    void shouldIncludeEventStreamingAndMatchRootAmanahFiModulesInStandaloneSettings() throws IOException {
        Path repoRoot = locateRepoRoot();
        String rootSettings = Files.readString(repoRoot.resolve("settings.gradle"));
        String amanahfiSettings = Files.readString(repoRoot.resolve("amanahfi-platform/settings.gradle"));

        List<String> rootModules = extractMatches(rootSettings, "include\\s+['\"]amanahfi-platform:([^'\"]+)['\"]");
        List<String> standaloneModules = extractMatches(amanahfiSettings, "include\\s+['\"]([^'\"]+)['\"]");

        assertThat(standaloneModules)
                .as("amanahfi-platform/settings.gradle must include every amanahfi-platform module present in root settings.gradle (especially event-streaming)")
                .containsAll(rootModules)
                .contains("event-streaming");
    }

    @Test
    void shouldEnforceJacoco85PercentCoverageGateAndPluginParityInAmanahFiBuild() throws IOException {
        Path repoRoot = locateRepoRoot();
        String amanahfiBuild = Files.readString(repoRoot.resolve("amanahfi-platform/build.gradle"));
        String amanahfiSettings = Files.readString(repoRoot.resolve("amanahfi-platform/settings.gradle"));

        assertThat(amanahfiBuild)
                .contains("apply plugin: 'jacoco'")
                .contains("jacocoTestCoverageVerification")
                .contains("minimum = 0.85");
        assertThat(amanahfiSettings)
                .contains("org.springframework.boot")
                .contains("4.2.0");
    }

    @Test
    void shouldProvideAutomatedTestsAcrossAllActiveAmanahFiContexts() throws IOException {
        Path repoRoot = locateRepoRoot();
        for (String module : REQUIRED_AMANAHFI_MODULES) {
            Path testDir = repoRoot.resolve("amanahfi-platform").resolve(module).resolve("src/test/java");
            assertThat(Files.isDirectory(testDir))
                    .as("Expected test directory for AmanahFi module %s at %s", module, testDir)
                    .isTrue();
            long testFileCount;
            try (Stream<Path> walk = Files.walk(testDir)) {
                testFileCount = walk.filter(p -> p.toString().endsWith("Test.java")).count();
            }
            assertThat(testFileCount)
                    .as("Expected at least one *Test.java in %s", module)
                    .isGreaterThan(0);
        }
    }

    private static Path locateRepoRoot() {
        Path dir = Path.of("").toAbsolutePath().normalize();
        while (dir != null) {
            if (Files.isRegularFile(dir.resolve("settings.gradle"))
                    && Files.isRegularFile(dir.resolve("amanahfi-platform/settings.gradle"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("Could not locate ELMS repository root from " + Path.of("").toAbsolutePath());
    }

    private static List<String> extractMatches(String source, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(source);
        java.util.ArrayList<String> results = new java.util.ArrayList<>();
        while (matcher.find()) {
            results.add(matcher.group(1));
        }
        return results;
    }
}
