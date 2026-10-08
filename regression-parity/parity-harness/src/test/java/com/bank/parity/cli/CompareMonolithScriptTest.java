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

    /** A dry run prints the arguments and exits 3, so it can never pass a job. */
    private static final int DRY_RUN_EXIT = 3;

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

        assertThat(r.exit()).isEqualTo(DRY_RUN_EXIT);
        assertThat(r.args()).contains("--service-url", "svc-ln-loan-lifecycle=http://loan:8080")
                .doesNotContain("--cutover", "--explore");
        assertThat(r.args().subList(r.args().size() - 2, r.args().size())).containsExactly("--context", "loan");
    }

    @Test
    void cutoverAddsTheCutoverGateAndRevisions() throws Exception {
        Result r = run(Map.of("PARITY_CUTOVER", "true", "FBX_REVISION_MONOLITH", "abc1234",
                "FBX_REVISION_LN_LOAN_LIFECYCLE", "c9de96c"));

        assertThat(r.exit()).isEqualTo(DRY_RUN_EXIT);
        assertThat(r.args()).contains("--cutover", "monolith=abc1234", "ln-loan-lifecycle=c9de96c")
                .doesNotContain("--explore");
    }

    @Test
    void exploreIsANonGatingRunOutsideCutover() throws Exception {
        Result r = run(Map.of("PARITY_EXPLORE", "true"));

        assertThat(r.exit()).isEqualTo(DRY_RUN_EXIT);
        assertThat(r.args()).contains("--explore").doesNotContain("--cutover");
    }

    @Test
    void cutoverRefusesExplore() throws Exception {
        Result r = run(Map.of("PARITY_CUTOVER", "true", "PARITY_EXPLORE", "true"));

        assertThat(r.exit()).isEqualTo(2);
        assertThat(r.stderr()).contains("cannot be combined");
    }

    @Test
    void theRemovedAllowNotRunnableSwitchIsRefusedWhateverItsValue() throws Exception {
        for (String value : List.of("true", "false")) {
            Result r = run(Map.of("PARITY_ALLOW_NOT_RUNNABLE", value));

            assertThat(r.exit()).as("PARITY_ALLOW_NOT_RUNNABLE=" + value).isEqualTo(2);
            assertThat(r.stderr()).contains("NOT_RUNNABLE never passes");
        }
    }

    @Test
    void anythingButTrueOrFalseIsRefusedSoACutoverJobCannotFallBackToTheOrdinaryGate() throws Exception {
        for (String value : List.of("TRUE", "1", "yes", "True")) {
            Result cutover = run(Map.of("PARITY_CUTOVER", value));
            Result explore = run(Map.of("PARITY_EXPLORE", value));

            assertThat(cutover.exit()).as("PARITY_CUTOVER=" + value).isEqualTo(2);
            assertThat(cutover.stderr()).contains("PARITY_CUTOVER must be true or false");
            assertThat(explore.exit()).as("PARITY_EXPLORE=" + value).isEqualTo(2);
        }
        assertThat(run(Map.of("PARITY_CUTOVER", "false")).args()).doesNotContain("--cutover", "--explore");
    }
}
