package com.bank.parity.report;

import com.bank.parity.classify.Classified;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.run.ScenarioResult;
import com.bank.parity.run.StepResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParityReportTest {

    private static ScenarioResult result(String id, String context, Verdict verdict, Classified... diffs) {
        StepResult step = new StepResult("s1", "op." + id, 200, 200, List.of(diffs), verdict);
        return new ScenarioResult(id, context, "title " + id, "ELMS-LN-001", verdict, List.of(step),
                verdict == Verdict.NOT_RUNNABLE ? "no route for op" : null);
    }

    private final List<ScenarioResult> results = List.of(
            result("LN-01", "loan", Verdict.MATCH),
            result("LN-02", "loan", Verdict.INTENTIONAL, new Classified(
                    new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"USD\""),
                    Verdict.INTENTIONAL, "INT-CURRENCY")),
            result("PAY-01", "payment", Verdict.REGRESSION, new Classified(
                    new Difference("$.status", DifferenceKind.VALUE, "\"COMPLETED\"", "\"PENDING\""),
                    Verdict.REGRESSION, null)),
            result("CUS-01", "customer", Verdict.NOT_RUNNABLE));

    @Test
    void gateFailsWhenAnyUnacceptedDifferenceExists() {
        assertThat(ParityReport.of(results, "run-1").passed()).isFalse();
        assertThat(ParityReport.of(results.subList(0, 2), "run-1").passed()).isTrue();
    }

    @Test
    void additiveDifferencesAlsoFailTheGateBecauseEveryDifferenceMustBeAccepted() {
        ScenarioResult additive = result("LN-03", "loan", Verdict.ADDITIVE, new Classified(
                new Difference("$.version", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE, null));

        assertThat(ParityReport.of(List.of(additive), "r").passed()).isFalse();
    }

    @Test
    void notRunnableFailsEveryGate() {
        List<ScenarioResult> mixed = List.of(result("LN-01", "loan", Verdict.MATCH),
                result("CUS-01", "customer", Verdict.NOT_RUNNABLE));

        assertThat(ParityReport.of(mixed, "r").passed(new ParityReport.Gate(false, false))).isFalse();
        assertThat(ParityReport.of(mixed, "r").passed(ParityReport.Gate.CUTOVER)).isFalse();
        assertThat(ParityReport.of(mixed, "r").gateFailures()).contains("CUS-01 NOT_RUNNABLE");
    }

    @Test
    void allowNotRunnableMakesARunThatOnlyLacksScenariosIncompleteNeverPassed(@TempDir Path dir) throws Exception {
        List<ScenarioResult> mixed = List.of(result("LN-01", "loan", Verdict.MATCH),
                result("CUS-01", "customer", Verdict.NOT_RUNNABLE));
        ParityReport report = ParityReport.of(mixed, "r");

        assertThat(report.outcome(ParityReport.Gate.PARITY)).isEqualTo(ParityReport.Outcome.FAILED);
        assertThat(report.outcome(ParityReport.Gate.ALLOW_NOT_RUNNABLE)).isEqualTo(ParityReport.Outcome.INCOMPLETE);
        assertThat(report.passed(ParityReport.Gate.ALLOW_NOT_RUNNABLE)).isFalse();
        report.write(dir, ParityReport.Gate.ALLOW_NOT_RUNNABLE);
        JsonNode json = new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json")));
        assertThat(json.get("passed").asBoolean()).isFalse();
        assertThat(json.get("verdict").asText()).isEqualTo("INCOMPLETE");
        assertThat(json.get("notRunnable").asInt()).isEqualTo(1);
        assertThat(Files.readString(dir.resolve("parity-report.md"))).contains("Gate: INCOMPLETE")
                .contains("Not runnable: 1. These numbers may not be used as a matrix parity label.");
        assertThatThrownBy(() -> new ParityReport.Gate(true, true)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void allowNotRunnableStillFailsOnARegressionOrWhenNothingRan() {
        List<ScenarioResult> withRegression = List.of(result("LN-01", "loan", Verdict.REGRESSION),
                result("CUS-01", "customer", Verdict.NOT_RUNNABLE));
        List<ScenarioResult> nothingRan = List.of(result("CUS-01", "customer", Verdict.NOT_RUNNABLE));

        assertThat(ParityReport.of(withRegression, "r").outcome(ParityReport.Gate.ALLOW_NOT_RUNNABLE))
                .isEqualTo(ParityReport.Outcome.FAILED);
        assertThat(ParityReport.of(nothingRan, "r").outcome(ParityReport.Gate.ALLOW_NOT_RUNNABLE))
                .isEqualTo(ParityReport.Outcome.FAILED);
    }

    @Test
    void aRunWhereNoScenarioExecutedFailsTheGate() {
        List<ScenarioResult> allNotRunnable = List.of(result("CUS-01", "customer", Verdict.NOT_RUNNABLE),
                result("CUS-02", "customer", Verdict.NOT_RUNNABLE));

        assertThat(ParityReport.of(allNotRunnable, "r").passed()).isFalse();
        assertThat(ParityReport.of(allNotRunnable, "r").gateFailures()).anyMatch(r -> r.contains("no scenario executed"));
    }

    @Test
    void anEmptyRunFailsTheGate(@TempDir Path dir) throws Exception {
        ParityReport empty = ParityReport.of(List.of(), "r");

        assertThat(empty.passed()).isFalse();
        assertThat(empty.gateFailures()).anyMatch(r -> r.contains("no scenarios"));
        empty.write(dir);
        assertThat(new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json"))).get("passed").asBoolean())
                .isFalse();
        assertThat(Files.readString(dir.resolve("parity-report.md"))).contains("Gate: FAILED").contains("no scenarios");
    }

    @Test
    void theWrittenGateFailsOnNotRunnable(@TempDir Path dir) throws Exception {
        List<ScenarioResult> mixed = List.of(result("LN-01", "loan", Verdict.MATCH),
                result("CUS-01", "customer", Verdict.NOT_RUNNABLE));

        ParityReport.of(mixed, "r").write(dir);

        assertThat(new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json"))).get("passed").asBoolean())
                .isFalse();
    }

    @Test
    void writesJsonAndMarkdownWithRegressionsSeparatedFromIntentionalDifferences(@TempDir Path dir) throws Exception {
        ParityReport report = ParityReport.of(results, "run-1");

        report.write(dir);

        JsonNode json = new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json")));
        assertThat(json.get("runId").asText()).isEqualTo("run-1");
        assertThat(json.get("totals").get("REGRESSION").asInt()).isEqualTo(1);
        assertThat(json.get("scenarios")).hasSize(4);

        String md = Files.readString(dir.resolve("parity-report.md"));
        int regressions = md.indexOf("## Regressions");
        int intentional = md.indexOf("## Intentional differences");
        assertThat(regressions).isPositive();
        assertThat(intentional).isGreaterThan(regressions);
        assertThat(md.substring(regressions, intentional)).contains("PAY-01").contains("$.status").doesNotContain("INT-CURRENCY");
        assertThat(md.substring(intentional)).contains("LN-02").contains("INT-CURRENCY");
        assertThat(md).contains("## Not runnable").contains("CUS-01");
        assertThat(md).contains("| loan |").contains("| payment |");
        assertThat(md).contains("Gate: FAILED");
    }

    private static IntentionalDifference rule(String id, IntentionalDifference.Approval.State state) {
        return new IntentionalDifference(id, "desc " + id, "Payments squad", "ADR-029 " + id,
                new IntentionalDifference.Approval(state,
                        state == IntentionalDifference.Approval.State.APPROVED ? "Architecture Board" : null,
                        state == IntentionalDifference.Approval.State.APPROVED ? "2026-10-08" : null),
                null);
    }

    private final List<ScenarioResult> accepted = List.of(result("LN-02", "loan", Verdict.INTENTIONAL, new Classified(
            new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"USD\""),
            Verdict.INTENTIONAL, "INT-CURRENCY")));

    @Test
    void cutoverFailsOnAnAcceptedDifferenceWhoseRuleIsNotApproved() {
        ParityReport report = ParityReport.of(accepted, "r", Map.of(),
                Map.of("INT-CURRENCY", rule("INT-CURRENCY", IntentionalDifference.Approval.State.PROPOSED)));

        assertThat(report.passed(ParityReport.Gate.PARITY)).isTrue();
        assertThat(report.passed(ParityReport.Gate.CUTOVER)).isFalse();
        assertThat(report.gateFailures(ParityReport.Gate.CUTOVER))
                .contains("INT-CURRENCY is proposed, not approved (--cutover): used by LN-02");
    }

    @Test
    void withEveryUsedRuleApprovedCutoverStillFailsOnWhatIsNotCompared() {
        ParityReport report = ParityReport.of(accepted, "r", Map.of(),
                Map.of("INT-CURRENCY", rule("INT-CURRENCY", IntentionalDifference.Approval.State.APPROVED)));

        assertThat(report.passed(ParityReport.Gate.PARITY)).isTrue();
        assertThat(report.gateFailures(ParityReport.Gate.CUTOVER)).containsExactly(
                "response-only parity (--cutover): not compared: domain events, stored state after commands"
                        + " (ADR-029 section 2.3)");
    }

    @Test
    void cutoverFailsOnAnAcceptedDifferenceWhoseRuleIsUnknown() {
        ParityReport report = ParityReport.of(accepted, "r", Map.of(), Map.of());

        assertThat(report.gateFailures(ParityReport.Gate.CUTOVER))
                .contains("INT-CURRENCY is not in the registry (--cutover): used by LN-02");
    }

    @Test
    void theReportListsEveryUsedRuleWithOwnerDecisionAndApproval(@TempDir Path dir) throws Exception {
        ParityReport report = ParityReport.of(accepted, "r", Map.of(),
                Map.of("INT-CURRENCY", rule("INT-CURRENCY", IntentionalDifference.Approval.State.PENDING_DECISION),
                        "INT-UNUSED", rule("INT-UNUSED", IntentionalDifference.Approval.State.APPROVED)));

        report.write(dir, ParityReport.Gate.CUTOVER);

        JsonNode json = new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json")));
        assertThat(json.get("cutover").asBoolean()).isTrue();
        JsonNode rules = json.get("rulesUsed");
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).get("id").asText()).isEqualTo("INT-CURRENCY");
        assertThat(rules.get(0).get("owner").asText()).isEqualTo("Payments squad");
        assertThat(rules.get(0).get("decision").asText()).isEqualTo("ADR-029 INT-CURRENCY");
        assertThat(rules.get(0).get("approval").asText()).isEqualTo("pending_decision");
        assertThat(rules.get(0).get("scenarios").get(0).asText()).isEqualTo("LN-02");
        String md = Files.readString(dir.resolve("parity-report.md"));
        assertThat(md).contains("## Accepted-difference rules used")
                .contains("| INT-CURRENCY | pending_decision | Payments squad | ADR-029 INT-CURRENCY | LN-02 |")
                .doesNotContain("INT-UNUSED")
                .contains("Gate: FAILED").contains("--cutover");
    }
}
