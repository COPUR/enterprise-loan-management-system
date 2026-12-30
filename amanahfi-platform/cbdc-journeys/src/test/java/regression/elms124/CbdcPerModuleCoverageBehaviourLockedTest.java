package regression.elms124;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locked behavioural test for ELMS-135 (PR #211 / ELMS-124 LINE coverage & arm64-compatible Postgres).
 * Committed read-only (chmod 444) before remediation; never edited afterwards.
 */
class CbdcPerModuleCoverageBehaviourLockedTest {

    private static Path repoRoot() {
        Path cur = Path.of("").toAbsolutePath().normalize();
        for (int i = 0; i < 6; i++) {
            if (Files.isRegularFile(cur.resolve("settings.gradle"))
                    && Files.isDirectory(cur.resolve("amanahfi-platform"))) {
                return cur;
            }
            if (cur.getParent() == null) {
                break;
            }
            cur = cur.getParent();
        }
        return Path.of("").toAbsolutePath().normalize();
    }

    @Test
    void loanJourneysUsesMultiArchArm64CompatiblePostgres16AlpineImage() throws Exception {
        Path containerTest = repoRoot().resolve(
                "loan-context/loan-journeys/src/test/java/com/bank/loan/journeys/AbstractLendJourneyContainersTest.java");
        String src = Files.readString(containerTest, StandardCharsets.UTF_8);
        assertThat(src)
                .as("loan-journeys must use multi-arch arm64-compatible postgres:16-alpine")
                .contains("postgres:16-alpine")
                .doesNotContain("new PostgreSQLContainer<>()")
                .doesNotContain("new PostgreSQLContainer()");
    }

    @Test
    void rootBuildWiresJacocoTestReportFinalizedByOnAllJavaSubprojects() throws Exception {
        String rootBuild = Files.readString(repoRoot().resolve("build.gradle"), StandardCharsets.UTF_8);
        assertThat(rootBuild)
                .as("root build.gradle must wire jacocoTestReport finalizedBy for all Java subprojects")
                .contains("apply plugin: 'jacoco'")
                .contains("finalizedBy")
                .contains("jacocoTestReport");
    }
}
