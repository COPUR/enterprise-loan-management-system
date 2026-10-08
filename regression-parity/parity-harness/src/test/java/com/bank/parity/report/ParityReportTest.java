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
        assertThat(ParityReport.of(results, "run-1").passed(false)).isFalse();
        assertThat(ParityReport.of(results.subList(0, 2), "run-1").passed(false)).isTrue();
    }

    @Test
    void additiveDifferencesAlsoFailTheGateBecauseEveryDifferenceMustBeAccepted() {
        ScenarioResult additive = result("LN-03", "loan", Verdict.ADDITIVE, new Classified(
                new Difference("$.version", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE, null));

        assertThat(ParityReport.of(List.of(additive), "r").passed(false)).isFalse();
    }

    @Test
    void notRunnableFailsOnlyWhenAllScenariosAreRequired() {
        List<ScenarioResult> mixed = List.of(result("LN-01", "loan", Verdict.MATCH),
                result("CUS-01", "customer", Verdict.NOT_RUNNABLE));

        assertThat(ParityReport.of(mixed, "r").passed(false)).isTrue();
        assertThat(ParityReport.of(mixed, "r").passed(true)).isFalse();
        assertThat(ParityReport.of(mixed, "r").gateFailures(true)).anyMatch(r -> r.contains("CUS-01"));
    }

    @Test
    void aRunWhereNoScenarioExecutedFailsTheGate() {
        List<ScenarioResult> allNotRunnable = List.of(result("CUS-01", "customer", Verdict.NOT_RUNNABLE),
                result("CUS-02", "customer", Verdict.NOT_RUNNABLE));

        assertThat(ParityReport.of(allNotRunnable, "r").passed(false)).isFalse();
        assertThat(ParityReport.of(allNotRunnable, "r").gateFailures(false)).anyMatch(r -> r.contains("no scenario executed"));
    }

    @Test
    void anEmptyRunFailsTheGate(@TempDir Path dir) throws Exception {
        ParityReport empty = ParityReport.of(List.of(), "r");

        assertThat(empty.passed(false)).isFalse();
        assertThat(empty.gateFailures(false)).anyMatch(r -> r.contains("no scenarios"));
        empty.write(dir);
        assertThat(new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json"))).get("passed").asBoolean())
                .isFalse();
        assertThat(Files.readString(dir.resolve("parity-report.md"))).contains("Gate: FAILED").contains("no scenarios");
    }

    @Test
    void theWrittenGateHonoursRequireAll(@TempDir Path dir) throws Exception {
        List<ScenarioResult> mixed = List.of(result("LN-01", "loan", Verdict.MATCH),
                result("CUS-01", "customer", Verdict.NOT_RUNNABLE));

        ParityReport.of(mixed, "r").write(dir, true);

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

        assertThat(report.passed(new ParityReport.Gate(false, false))).isTrue();
        assertThat(report.passed(new ParityReport.Gate(false, true))).isFalse();
        assertThat(report.gateFailures(new ParityReport.Gate(false, true)))
                .contains("INT-CURRENCY is proposed, not approved (--cutover): used by LN-02");
    }

    @Test
    void withEveryUsedRuleApprovedCutoverStillFailsOnWhatIsNotCompared() {
        ParityReport report = ParityReport.of(accepted, "r", Map.of(),
                Map.of("INT-CURRENCY", rule("INT-CURRENCY", IntentionalDifference.Approval.State.APPROVED)));

        assertThat(report.passed(new ParityReport.Gate(true, false))).isTrue();
        assertThat(report.gateFailures(new ParityReport.Gate(false, true))).containsExactly(
                "response-only parity (--cutover): not compared: domain events, stored state after commands, money scale"
                        + " (ADR-029 section 2.3)");
    }

    @Test
    void cutoverFailsOnAnAcceptedDifferenceWhoseRuleIsUnknown() {
        ParityReport report = ParityReport.of(accepted, "r", Map.of(), Map.of());

        assertThat(report.gateFailures(new ParityReport.Gate(false, true)))
                .contains("INT-CURRENCY is not in the registry (--cutover): used by LN-02");
    }

    @Test
    void theReportListsEveryUsedRuleWithOwnerDecisionAndApproval(@TempDir Path dir) throws Exception {
        ParityReport report = ParityReport.of(accepted, "r", Map.of(),
                Map.of("INT-CURRENCY", rule("INT-CURRENCY", IntentionalDifference.Approval.State.PENDING_DECISION),
                        "INT-UNUSED", rule("INT-UNUSED", IntentionalDifference.Approval.State.APPROVED)));

        report.write(dir, new ParityReport.Gate(true, true));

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
