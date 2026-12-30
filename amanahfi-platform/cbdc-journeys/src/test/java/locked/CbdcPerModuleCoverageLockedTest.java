package locked;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.Yaml;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locked compliance test (CB-16 / CB-FS-16 / CB-F16-02):
 * CI prints per-module line coverage for every production Java module in job log
 * and GITHUB_STEP_SUMMARY, and fails closed if any module is below 85%.
 *
 * Ruleset v4.0: RULE-GATE-01, RULE-GATE-02, RULE-GATE-03, RULE-GOV-03.
 * Read-only locked test (chmod 444): never edit, skip, or weaken.
 */
class CbdcPerModuleCoverageLockedTest {

    private static final Pattern INCLUDE_PATTERN =
            Pattern.compile("^\\s*include\\s+['\"]([^'\"]+)['\"]");

    private static final Pattern ALPHA_91_PATTERN =
            Pattern.compile("(?i)alpha-mod[^\\n]*91(?:\\.00|\\.0)?%");

    private static final Pattern CBDC_86_PATTERN =
            Pattern.compile("(?i)cbdc-journeys[^\\n]*86(?:\\.00|\\.0)?%");

    private static final Pattern CBDC_84_PATTERN =
            Pattern.compile("(?i)cbdc-journeys[^\\n]*84(?:\\.00|\\.0)?%");

    @Test
    void ciWorkflowPrintsAndSummarizesPerModuleCoverageForEveryProductionModule() throws IOException {
        Path root = locateRepoRoot();
        Set<String> productionModules = discoverProductionJavaModules(root);
        assertThat(productionModules.size())
                .as("Expected all production Java subprojects from settings.gradle")
                .isGreaterThanOrEqualTo(30);
        assertThat(productionModules)
                .contains(
                        ":amanahfi-platform:cbdc-journeys",
                        ":amanahfi-platform:api-gateway",
                        ":open-finance-context:open-finance-domain",
                        ":shared-kernel",
                        ":masrufi-framework");

        Path ciFile = root.resolve(".github").resolve("workflows").resolve("ci.yml");
        String ciRaw = Files.readString(ciFile, StandardCharsets.UTF_8);
        List<String> ciRunSteps = loadCiRunCommands(ciRaw);
        String joinedCi = String.join("\n", ciRunSteps);

        Path gateScript = root.resolve("tools").resolve("validation").resolve("validate-coverage-gates.sh");
        assertThat(Files.isRegularFile(gateScript)).isTrue();
        String gateScriptText = Files.readString(gateScript, StandardCharsets.UTF_8);

        boolean ciInvokesReportAll = joinedCi.contains("--report-only")
                || joinedCi.contains("validate-coverage-gates.sh --group all")
                || joinedCi.contains("validate-coverage-gates.sh --group \"all\"");

        Set<String> matrixGroups = extractCoverageMatrixGroups(ciRaw);
        boolean everyModuleCovered = ciInvokesReportAll
                || (gateScriptText.contains("settings.gradle")
                && (matrixGroups.contains("all") || joinedCi.contains("validate-coverage-gates.sh")));
        if (!everyModuleCovered) {
            everyModuleCovered = productionModules.stream().allMatch(gateScriptText::contains)
                    && matrixGroups.size() > 5;
        }
        assertThat(everyModuleCovered)
                .as("CI coverage gate must cover every production Java module in settings.gradle")
                .isTrue();

        boolean writesCoverageStepSummary = gateScriptText.contains("GITHUB_STEP_SUMMARY")
                || ciRunSteps.stream().anyMatch(cmd -> cmd.contains("validate-coverage-gates.sh")
                && cmd.contains("GITHUB_STEP_SUMMARY"));
        assertThat(writesCoverageStepSummary)
                .as("Per-module line coverage must be published to GITHUB_STEP_SUMMARY in CI")
                .isTrue();
    }

    @Test
    void validateCoverageGatesReportModePrintsPercentagesWritesSummaryAndFailsBelow85(@TempDir Path tempDir)
            throws IOException, InterruptedException {
        Path root = locateRepoRoot();
        Path gateScript = root.resolve("tools").resolve("validation").resolve("validate-coverage-gates.sh");
        assertThat(Files.isRegularFile(gateScript)).isTrue();

        Path passFixture = createMultiModuleFixture(tempDir.resolve("pass-all"), 91, 9, 86, 14, true);
        Path passSummary = tempDir.resolve("pass-summary.md");
        ScriptResult passRes = runReportOnly(gateScript, passFixture, passSummary);
        assertThat(passRes.exitCode())
                .as("Report mode must exit 0 when all modules >= 85%%; output: %s", passRes.output())
                .isZero();
        assertThat(ALPHA_91_PATTERN.matcher(passRes.output()).find())
                .as("Job log must print alpha-mod and 91%%; got: %s", passRes.output())
                .isTrue();
        assertThat(CBDC_86_PATTERN.matcher(passRes.output()).find())
                .as("Job log must print cbdc-journeys and 86%%; got: %s", passRes.output())
                .isTrue();
        assertThat(Files.exists(passSummary)).isTrue();
        String passSummaryText = Files.readString(passSummary, StandardCharsets.UTF_8);
        assertThat(ALPHA_91_PATTERN.matcher(passSummaryText).find()).isTrue();
        assertThat(CBDC_86_PATTERN.matcher(passSummaryText).find()).isTrue();

        Path failFixture = createMultiModuleFixture(tempDir.resolve("fail-below-85"), 91, 9, 84, 16, true);
        Path failSummary = tempDir.resolve("fail-summary.md");
        ScriptResult failRes = runReportOnly(gateScript, failFixture, failSummary);
        assertThat(failRes.exitCode())
                .as("Coverage gate must exit non-zero when any module is 84.00%% (< 85%%)")
                .isNotZero();
        assertThat(CBDC_84_PATTERN.matcher(failRes.output()).find())
                .as("Job log must print failing cbdc-journeys and 84%%; got: %s", failRes.output())
                .isTrue();
        assertThat(Files.exists(failSummary)).isTrue();
        String failSummaryText = Files.readString(failSummary, StandardCharsets.UTF_8);
        assertThat(CBDC_84_PATTERN.matcher(failSummaryText).find())
                .as("GITHUB_STEP_SUMMARY must print cbdc-journeys and 84%%; got: %s", failSummaryText)
                .isTrue();

        Path missingFixture = createMultiModuleFixture(tempDir.resolve("fail-missing-xml"), 91, 9, 0, 0, false);
        Path missingSummary = tempDir.resolve("missing-summary.md");
        ScriptResult missingRes = runReportOnly(gateScript, missingFixture, missingSummary);
        assertThat(missingRes.exitCode())
                .as("Coverage gate must fail when any production module lacks jacocoTestReport.xml")
                .isNotZero();
    }

    @Test
    void gradleConventionsAndSubprojectsEnforce85LineMinimumAndJacocoXml() throws IOException {
        Path root = locateRepoRoot();
        Path qualityConv = root.resolve("buildSrc/src/main/groovy/banking-quality-conventions.gradle");
        Path testingConv = root.resolve("buildSrc/src/main/groovy/banking-testing-conventions.gradle");
        assertThat(Files.isRegularFile(qualityConv)).isTrue();
        assertThat(Files.isRegularFile(testingConv)).isTrue();

        String qualityText = Files.readString(qualityConv, StandardCharsets.UTF_8);
        String testingText = Files.readString(testingConv, StandardCharsets.UTF_8);
        assertThat(qualityText)
                .as("banking-quality-conventions.gradle must raise 0.83 line minimum to 0.85")
                .doesNotContain("0.83")
                .contains("0.85");
        assertThat(testingText)
                .as("banking-testing-conventions.gradle must raise 0.83 line minimum to 0.85")
                .doesNotContain("0.83")
                .contains("0.85");

        String rootBuildText = Files.readString(root.resolve("build.gradle"), StandardCharsets.UTF_8);
        boolean rootSubprojectsAppliesJacoco = rootBuildText.contains("apply plugin: 'jacoco'")
                || rootBuildText.contains("apply(plugin: 'jacoco')");

        Set<String> productionModules = discoverProductionJavaModules(root);
        List<String> modulesWithoutJacoco = new ArrayList<>();
        for (String mod : productionModules) {
            Path modBuild = root.resolve(mod.substring(1).replace(':', '/')).resolve("build.gradle");
            String modText = Files.exists(modBuild)
                    ? Files.readString(modBuild, StandardCharsets.UTF_8)
                    : "";
            boolean hasJacoco = rootSubprojectsAppliesJacoco
                    || modText.contains("jacoco")
                    || modText.contains("banking-quality-conventions")
                    || modText.contains("banking-spring-conventions")
                    || modText.contains("banking-domain-conventions");
            if (hasJacoco && !rootSubprojectsAppliesJacoco && !modText.contains("jacoco")
                    && !modText.contains("banking-quality-conventions")) {
                hasJacoco = conventionAppliesJacoco(root, modText);
            }
            if (!hasJacoco) {
                modulesWithoutJacoco.add(mod);
            }
        }
        assertThat(modulesWithoutJacoco)
                .as("Every production Java subproject must have JaCoCo XML reporting enabled")
                .isEmpty();
    }

    @Test
    void cbdcFeatureAndMvp4ManifestIncludePerModuleCoverageGateWhilePreservingEvalHashes()
            throws IOException, NoSuchAlgorithmException {
        Path root = locateRepoRoot();
        Path cbdcDir = root.resolve("amanahfi-platform").resolve("cbdc-journeys");

        Path evalSha = cbdcDir.resolve(".eval.sha256");
        assertThat(Files.isRegularFile(evalSha)).isTrue();
        List<String> shaLines = Files.readAllLines(evalSha, StandardCharsets.UTF_8).stream()
                .filter(line -> !line.isBlank())
                .toList();
        assertThat(shaLines).hasSize(10);
        for (String line : shaLines) {
            String[] parts = line.trim().split("\\s+", 2);
            Path lockedTarget = cbdcDir.resolve(parts[1].trim());
            assertThat(Files.isRegularFile(lockedTarget)).isTrue();
            assertThat(sha256Hex(lockedTarget)).isEqualTo(parts[0]);
        }

        Path featuresDir = cbdcDir.resolve("src/test/resources/features");
        String targetFeature = "07_cbdc_per_module_coverage_print.feature";
        List<Path> foundFeatures;
        try (Stream<Path> walk = Files.walk(featuresDir)) {
            foundFeatures = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().equals(targetFeature))
                    .toList();
        }
        assertThat(foundFeatures)
                .as("07_cbdc_per_module_coverage_print.feature must exist under cbdc-journeys features")
                .isNotEmpty();

        String featureBody = Files.readString(foundFeatures.get(0), StandardCharsets.UTF_8);
        assertThat(featureBody)
                .contains("@cbdc")
                .contains("Feature:")
                .contains("Scenario:")
                .contains("Given ")
                .contains("When ")
                .contains("Then ")
                .doesNotContain("@skip")
                .doesNotContain("@ignore")
                .doesNotContain("@wip");

        Path manifest = cbdcDir.resolve("regression").resolve("MVP-4.manifest");
        String manifestText = Files.readString(manifest, StandardCharsets.UTF_8);
        assertThat(manifestText)
                .contains("CB-J1#1")
                .contains("CB-J2-FUND#1")
                .contains("CB-J3-SWEEP#1")
                .contains("CB-J4-P2P#1")
                .contains("07_cbdc_per_module_coverage_print.feature")
                .contains("CbdcPerModuleCoverageLockedTest");
    }

    private static Path locateRepoRoot() {
        Path cur = Path.of("").toAbsolutePath();
        for (int i = 0; i < 6; i++) {
            if (Files.exists(cur.resolve("settings.gradle"))
                    && Files.exists(cur.resolve("tools/validation/validate-coverage-gates.sh"))) {
                return cur;
            }
            Path parent = cur.getParent();
            if (parent == null) {
                break;
            }
            cur = parent;
        }
        return Path.of("").toAbsolutePath();
    }

    private static Set<String> discoverProductionJavaModules(Path root) throws IOException {
        Set<String> modules = new LinkedHashSet<>();
        for (String line : Files.readAllLines(root.resolve("settings.gradle"), StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("//")) {
                continue;
            }
            Matcher matcher = INCLUDE_PATTERN.matcher(trimmed);
            if (matcher.find()) {
                String mod = matcher.group(1).replaceFirst("^:", "");
                Path mainJavaDir = root.resolve(mod.replace(':', '/')).resolve("src/main/java");
                if (Files.isDirectory(mainJavaDir)) {
                    try (Stream<Path> walk = Files.walk(mainJavaDir)) {
                        if (walk.anyMatch(p -> p.getFileName().toString().endsWith(".java"))) {
                            modules.add(":" + mod);
                        }
                    }
                }
            }
        }
        return modules;
    }

    private static List<String> loadCiRunCommands(String ciYaml) {
        Object loaded = new Yaml().load(ciYaml);
        assertThat(loaded).isInstanceOf(Map.class);
        Map<?, ?> doc = (Map<?, ?>) loaded;
        List<String> commands = new ArrayList<>();
        if (doc.get("jobs") instanceof Map<?, ?> jobs) {
            for (Object jobVal : jobs.values()) {
                if (jobVal instanceof Map<?, ?> jobMap
                        && jobMap.get("steps") instanceof List<?> steps) {
                    collectStepRunCommands(steps, commands);
                }
            }
        }
        return commands;
    }

    private static void collectStepRunCommands(List<?> steps, List<String> commands) {
        for (Object stepObj : steps) {
            if (stepObj instanceof Map<?, ?> stepMap && stepMap.get("run") instanceof String runStr) {
                StringBuilder cleaned = new StringBuilder();
                for (String line : runStr.split("\\R")) {
                    if (!line.stripLeading().startsWith("#")) {
                        cleaned.append(line).append('\n');
                    }
                }
                if (!cleaned.toString().isBlank()) {
                    commands.add(cleaned.toString());
                }
            }
        }
    }

    private static Set<String> extractCoverageMatrixGroups(String ciYaml) {
        Set<String> groups = new LinkedHashSet<>();
        Object loaded = new Yaml().load(ciYaml);
        if (loaded instanceof Map<?, ?> doc && doc.get("jobs") instanceof Map<?, ?> jobs) {
            Object cg = jobs.get("coverage-gates");
            if (cg instanceof Map<?, ?> cgMap
                    && cgMap.get("strategy") instanceof Map<?, ?> strat
                    && strat.get("matrix") instanceof Map<?, ?> matrix
                    && matrix.get("group") instanceof List<?> groupList) {
                for (Object item : groupList) {
                    groups.add(String.valueOf(item));
                }
            }
        }
        return groups;
    }

    private static boolean conventionAppliesJacoco(Path root, String modBuildText) throws IOException {
        for (String conv : List.of("banking-spring-conventions", "banking-domain-conventions")) {
            if (modBuildText.contains(conv)) {
                Path convPath = root.resolve("buildSrc/src/main/groovy/" + conv + ".gradle");
                if (Files.isRegularFile(convPath)) {
                    String convText = Files.readString(convPath, StandardCharsets.UTF_8);
                    boolean applies = convText.contains("jacoco")
                            || convText.contains("banking-quality-conventions");
                    if (applies) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static Path createMultiModuleFixture(
            Path dir,
            int alphaCovered,
            int alphaMissed,
            int cbdcCovered,
            int cbdcMissed,
            boolean writeCbdcXml) throws IOException {
        Files.createDirectories(dir);
        String settings = "rootProject.name = 'enterprise-loan-management-system'\n"
                + "include 'alpha-mod'\n"
                + "include 'amanahfi-platform:cbdc-journeys'\n"
                + "include 'common:common-test'\n";
        Files.writeString(dir.resolve("settings.gradle"), settings, StandardCharsets.UTF_8);

        writeModuleFixture(dir.resolve("alpha-mod"), "alpha", alphaCovered, alphaMissed, true);
        Path cbdcMod = dir.resolve("amanahfi-platform/cbdc-journeys");
        writeModuleFixture(cbdcMod, "cbdc", cbdcCovered, cbdcMissed, writeCbdcXml);
        Files.createDirectories(dir.resolve("common/common-test/src/test/java"));
        return dir;
    }

    private static void writeModuleFixture(
            Path modDir, String pkg, int covered, int missed, boolean writeXml) throws IOException {
        Files.createDirectories(modDir.resolve("src/main/java/" + pkg));
        Files.writeString(
                modDir.resolve("src/main/java/" + pkg + "/Sample.java"),
                "package " + pkg + ";\nclass Sample {}\n",
                StandardCharsets.UTF_8);
        if (writeXml) {
            Path reportDir = modDir.resolve("build/reports/jacoco/test");
            Files.createDirectories(reportDir);
            String counter = "<counter type=\"LINE\" missed=\""
                    + missed + "\" covered=\"" + covered + "\"/>";
            String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<report name=\"" + pkg + "\">" + counter + "</report>\n";
            Files.writeString(reportDir.resolve("jacocoTestReport.xml"), xml, StandardCharsets.UTF_8);
        }
    }

    private static ScriptResult runReportOnly(Path script, Path fixtureRoot, Path summaryFile)
            throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(
                "bash",
                script.toAbsolutePath().toString(),
                "--report-only",
                "--root",
                fixtureRoot.toAbsolutePath().toString());
        pb.directory(fixtureRoot.toFile());
        pb.redirectErrorStream(true);
        pb.environment().put("GITHUB_STEP_SUMMARY", summaryFile.toAbsolutePath().toString());
        pb.environment().put("COVERAGE_THRESHOLD", "0.85");
        Process proc = pb.start();
        boolean finished = proc.waitFor(15, TimeUnit.SECONDS);
        if (!finished) {
            proc.destroyForcibly();
            throw new AssertionError("validate-coverage-gates.sh --report-only timed out");
        }
        String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ScriptResult(proc.exitValue(), output);
    }

    private static String sha256Hex(Path file) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(Files.readAllBytes(file));
        return HexFormat.of().formatHex(hash);
    }

    private record ScriptResult(int exitCode, String output) {
    }
}
