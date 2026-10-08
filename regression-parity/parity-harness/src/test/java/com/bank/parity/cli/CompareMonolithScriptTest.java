package com.bank.parity.cli;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The arguments compare-monolith.sh builds for each combination of its gate variables (PARITY_DRY_RUN). */
class CompareMonolithScriptTest {

    private static final Path SCRIPT = Path.of("../scripts/compare-monolith.sh");

    private record Result(int exit, List<String> args, String stderr) {
    }

    private static Result run(Map<String, String> env) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder("bash", SCRIPT.toString(), "--context", "loan");
        pb.environment().keySet().removeIf(k -> k.startsWith("FBX_") || k.startsWith("PARITY_"));
        pb.environment().put("FBX_MONOLITH_BASE_URL", "http://monolith:8080");
        pb.environment().put("FBX_BASE_URL_LN_LOAN_LIFECYCLE", "http://loan:8080");
        pb.environment().put("PARITY_DRY_RUN", "true");
        pb.environment().putAll(env);
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Result(p.waitFor(), out.lines().toList(), err);
    }

    @Test
    void theDefaultGateRequiresEveryScenario() throws Exception {
        Result r = run(Map.of());

        assertThat(r.exit()).isZero();
        assertThat(r.args()).contains("--require-all", "--service-url", "svc-ln-loan-lifecycle=http://loan:8080")
                .doesNotContain("--cutover");
        assertThat(r.args().subList(r.args().size() - 2, r.args().size())).containsExactly("--context", "loan");
    }

    @Test
    void cutoverAddsTheCutoverGateAndRevisions() throws Exception {
        Result r = run(Map.of("PARITY_CUTOVER", "true", "FBX_REVISION_MONOLITH", "abc1234",
                "FBX_REVISION_LN_LOAN_LIFECYCLE", "c9de96c"));

        assertThat(r.exit()).isZero();
        assertThat(r.args()).contains("--cutover", "monolith=abc1234", "ln-loan-lifecycle=c9de96c")
                .doesNotContain("--require-all");
    }

    @Test
    void allowNotRunnableDropsRequireAllOutsideCutover() throws Exception {
        Result r = run(Map.of("PARITY_ALLOW_NOT_RUNNABLE", "true"));

        assertThat(r.exit()).isZero();
        assertThat(r.args()).doesNotContain("--require-all", "--cutover");
    }

    @Test
    void cutoverRefusesAllowNotRunnable() throws Exception {
        Result r = run(Map.of("PARITY_CUTOVER", "true", "PARITY_ALLOW_NOT_RUNNABLE", "true"));

        assertThat(r.exit()).isEqualTo(2);
        assertThat(r.stderr()).contains("cannot be combined");
    }

    @Test
    void anythingButTrueOrFalseIsRefusedSoACutoverJobCannotFallBackToTheOrdinaryGate() throws Exception {
        for (String value : List.of("TRUE", "1", "yes", "True")) {
            Result cutover = run(Map.of("PARITY_CUTOVER", value));
            Result allow = run(Map.of("PARITY_ALLOW_NOT_RUNNABLE", value));

            assertThat(cutover.exit()).as("PARITY_CUTOVER=" + value).isEqualTo(2);
            assertThat(cutover.stderr()).contains("PARITY_CUTOVER must be true or false");
            assertThat(allow.exit()).as("PARITY_ALLOW_NOT_RUNNABLE=" + value).isEqualTo(2);
        }
        assertThat(run(Map.of("PARITY_CUTOVER", "false")).args()).contains("--require-all");
    }
}
