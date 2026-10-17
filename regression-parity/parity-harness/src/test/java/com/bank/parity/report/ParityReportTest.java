package com.bank.parity.report;

import com.bank.parity.classify.Classified;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.run.Coverage;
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

    /** Section 4: the gate names each row and facet a run did not compare, with the reason, not a global line. */
    @Test
    void withEveryUsedRuleApprovedCutoverStillFailsPerRowAndFacetNotCompared() {
        ParityReport report = ParityReport.of(accepted, "r", Map.of(),
                Map.of("INT-CURRENCY", rule("INT-CURRENCY", IntentionalDifference.Approval.State.APPROVED)));

        assertThat(report.passed(ParityReport.Gate.PARITY)).isTrue();
        assertThat(report.scope()).isEqualTo("response-only");
        assertThat(report.notCompared()).containsExactly(
                "ELMS-LN-001 domain events: no event source",
                "ELMS-LN-001 stored state: no state.yaml read-back table");
        assertThat(report.gateFailures(ParityReport.Gate.CUTOVER)).containsExactly(
                "ELMS-LN-001 not compared (--cutover): domain events (no event source; ADR-029 section 2.3)",
                "ELMS-LN-001 not compared (--cutover): stored state (no state.yaml read-back table; ADR-029 section 2.3)");
    }

    private static ScenarioResult covered(String id, String row, Coverage coverage) {
        return new ScenarioResult(id, "loan", "title " + id, row, Verdict.MATCH, List.of(), null, coverage);
    }

    @Test
    void aRowsFacetIsComparedOnlyWhenEveryExecutedScenarioComparedItAndScopeFollows() {
        Coverage full = new Coverage(Coverage.Facet.compared("registered"), Coverage.Facet.compared(Coverage.STATE_BASIS));
        Coverage eventsOff = new Coverage(Coverage.Facet.notCompared("oracle recorder off"), Coverage.Facet.notApplicable("read-only scenario"));
        ScenarioResult notRun = new ScenarioResult("LN-09", "loan", "t", "LP-01", Verdict.NOT_RUNNABLE, List.of(), "no route",
                Coverage.responseOnly());

        ParityReport mixed = ParityReport.of(List.of(covered("LN-01", "LP-01", full), covered("LN-02", "LP-01", eventsOff),
                covered("CU-01", "CR-01", full), notRun), "r");
        ParityReport whole = ParityReport.of(List.of(covered("LN-01", "LP-01", full),
                covered("LN-M01", "LP-02", new Coverage(Coverage.Facet.compared("monolith emits none"), Coverage.Facet.notApplicable("read-only scenario")))), "r");
        ParityReport none = ParityReport.of(List.of(covered("LN-01", "LP-01", Coverage.responseOnly())), "r");

        assertThat(mixed.coverage().get("LP-01").get("events").status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(mixed.coverage().get("LP-01").get("events").reason()).isEqualTo("oracle recorder off");
        assertThat(mixed.coverage().get("LP-01").get("state").status()).isEqualTo(Coverage.Status.COMPARED);
        assertThat(mixed.coverage().get("CR-01").get("events").basis()).isEqualTo("registered");
        assertThat(mixed.coverage()).doesNotContainKey("LP-09");
        assertThat(mixed.scope()).isEqualTo("mixed");
        assertThat(mixed.notCompared()).containsExactly("LP-01 domain events: oracle recorder off");
        assertThat(mixed.gateFailures(ParityReport.Gate.CUTOVER)).contains(
                "LP-01 not compared (--cutover): domain events (oracle recorder off; ADR-029 section 2.3)")
                .noneMatch(l -> l.contains("CR-01"));
        assertThat(whole.scope()).isEqualTo("full");
        assertThat(whole.notCompared()).isEmpty();
        assertThat(whole.passed(ParityReport.Gate.CUTOVER)).isTrue();
        assertThat(whole.coverage().get("LP-02").get("state").status()).isEqualTo(Coverage.Status.NOT_APPLICABLE);
        assertThat(none.scope()).isEqualTo("response-only");
    }

    /** A row's basis names what the monolith emitted; "monolith emits none" is only stated when no scenario saw a basis. */
    @Test
    void aRowsBasisDropsMonolithEmitsNoneWhenAnotherScenarioOfTheRowSawABasis() {
        Coverage registered = new Coverage(Coverage.Facet.compared("registered"), Coverage.Facet.compared(Coverage.STATE_BASIS));
        Coverage silent = new Coverage(Coverage.Facet.compared("monolith emits none"), Coverage.Facet.compared(Coverage.STATE_BASIS));

        ParityReport mixed = ParityReport.of(List.of(covered("LN-19", "LP-01", silent), covered("LN-01", "LP-01", registered)), "r");
        ParityReport onlySilent = ParityReport.of(List.of(covered("RK-01", "CR-04", silent), covered("RK-02", "CR-04", silent)), "r");

        assertThat(mixed.coverage().get("LP-01").get("events").basis()).isEqualTo("registered");
        assertThat(onlySilent.coverage().get("CR-04").get("events").basis()).isEqualTo("monolith emits none");
    }

    /** A scenario that read one operation back on one side only qualifies the row's basis; the plain basis is not repeated beside it. */
    @Test
    void aRowsStateBasisKeepsTheQualifiedFormWhenOneScenarioReadAnOperationBackOnOneSideOnly() {
        String qualified = Coverage.STATE_BASIS + " (journal.post: services side only)";
        Coverage plain = new Coverage(Coverage.Facet.compared("registered"), Coverage.Facet.compared(Coverage.STATE_BASIS));
        Coverage oneSided = new Coverage(Coverage.Facet.compared("registered"), Coverage.Facet.compared(qualified));

        ParityReport report = ParityReport.of(List.of(covered("AC-01-S01", "AC-01", plain), covered("AC-01-S02", "AC-01", oneSided)), "r");

        assertThat(report.coverage().get("AC-01").get("state").status()).isEqualTo(Coverage.Status.COMPARED);
        assertThat(report.coverage().get("AC-01").get("state").basis()).isEqualTo(qualified);
    }

    /** Two scenarios of a row missing read-backs for overlapping operations name each operation once. */
    @Test
    void aRowsMissingReadBacksAreNamedOnceAcrossItsScenarios() {
        Coverage openOnly = new Coverage(Coverage.Facet.compared("registered"), Coverage.Facet.notCompared("no read-back for account.open"));
        Coverage openAndPost = new Coverage(Coverage.Facet.compared("registered"), Coverage.Facet.notCompared("no read-back for account.open, journal.post"));
        Coverage stopped = new Coverage(Coverage.Facet.compared("registered"), Coverage.Facet.notCompared("scenario stopped early at step x"));

        ParityReport report = ParityReport.of(List.of(covered("AC-01-S01", "AC-01", openOnly), covered("AC-01-S02", "AC-01", openAndPost),
                covered("AC-01-S03", "AC-01", stopped)), "r");

        assertThat(report.coverage().get("AC-01").get("state").reason())
                .isEqualTo("no read-back for account.open, journal.post; scenario stopped early at step x");
    }

    @Test
    void theReportWritesCoveragePerRowAndTheMigratedSnapshot(@TempDir Path dir) throws Exception {
        Coverage full = new Coverage(Coverage.Facet.compared("registered"), Coverage.Facet.compared(Coverage.STATE_BASIS));
        ScenarioResult migrated = covered("LN-M01", "LP-02", new Coverage(Coverage.Facet.compared("monolith emits none"),
                Coverage.Facet.notApplicable("read-only scenario")))
                .withMigrated(new com.bank.parity.run.MigratedRun("legacy-rows", Map.of("database", "parity_monolith", "rowCount", "6"),
                        new com.bank.parity.run.MigratedRun.Sample("r", 6, List.of("a", "b")), "USD (declared; the monolith stores none)"));

        ParityReport.of(List.of(covered("LN-01", "LP-01", full), migrated), "r").write(dir, ParityReport.Gate.CUTOVER);
        JsonNode json = new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json")));
        String md = Files.readString(dir.resolve("parity-report.md"));

        assertThat(json.get("scope").asText()).isEqualTo("full");
        assertThat(json.get("notCompared")).isEmpty();
        assertThat(json.get("coverage").get("LP-01").get("events").get("status").asText()).isEqualTo("COMPARED");
        assertThat(json.get("coverage").get("LP-01").get("events").get("basis").asText()).isEqualTo("registered");
        assertThat(json.get("coverage").get("LP-02").get("state").get("status").asText()).isEqualTo("NOT_APPLICABLE");
        JsonNode m = json.get("scenarios").get(1).get("migrated");
        assertThat(m.get("monolithSide").asText()).isEqualTo("legacy-rows");
        assertThat(m.get("snapshot").get("database").asText()).isEqualTo("parity_monolith");
        assertThat(m.get("sample").get("selected")).hasSize(2);
        assertThat(m.get("currency").asText()).startsWith("USD (declared");
        assertThat(md).contains("## Coverage").contains("| LP-01 |").contains("compared (registered)")
                .contains("| LP-02 |").contains("not applicable (read-only scenario)")
                .contains("scope: full");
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

    private static final String NOT_EVIDENCE = "not cut-over evidence";

    /** A run without --cutover passes the ordinary gate and is still marked, in JSON and on the first markdown line. */
    @Test
    void aReportOnlyRunIsMarkedNotCutOverEvidenceEvenWhenItsGatePasses(@TempDir Path dir) throws Exception {
        ParityReport report = ParityReport.of(accepted, "r", Map.of(),
                Map.of("INT-CURRENCY", rule("INT-CURRENCY", IntentionalDifference.Approval.State.PROPOSED)));
        assertThat(report.passed(ParityReport.Gate.PARITY)).isTrue();

        report.write(dir, ParityReport.Gate.PARITY);

        JsonNode json = new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json")));
        assertThat(json.get("passed").asBoolean()).isTrue();
        assertThat(json.get("cutover").asBoolean()).isFalse();
        JsonNode evidence = json.get("evidence");
        assertThat(evidence.get("cutoverEvidence").asBoolean()).isFalse();
        assertThat(evidence.get("reasons")).extracting(JsonNode::asText).containsExactly(
                "report-only run (--cutover off)",
                "unapproved rules applied: INT-CURRENCY (proposed)");
        String md = Files.readString(dir.resolve("parity-report.md"));
        assertThat(md.lines().findFirst().orElseThrow()).isEqualTo("> **REPORT-ONLY — " + NOT_EVIDENCE + ".** "
                + "report-only run (--cutover off); unapproved rules applied: INT-CURRENCY (proposed)");
        assertThat(md).contains("# Parity report r");
    }

    /** A --cutover run that failed (here on a pending rule) names the gate and the rules it relied on. */
    @Test
    void aFailedCutoverRunIsMarkedNotCutOverEvidenceWithTheUnapprovedRules(@TempDir Path dir) throws Exception {
        ParityReport report = ParityReport.of(accepted, "r", Map.of(),
                Map.of("INT-CURRENCY", rule("INT-CURRENCY", IntentionalDifference.Approval.State.PENDING_DECISION)));

        report.write(dir, ParityReport.Gate.CUTOVER);

        JsonNode evidence = new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json"))).get("evidence");
        assertThat(evidence.get("cutoverEvidence").asBoolean()).isFalse();
        assertThat(evidence.get("reasons")).extracting(JsonNode::asText).containsExactly(
                "cut-over gate FAILED",
                "unapproved rules applied: INT-CURRENCY (pending_decision)");
        assertThat(Files.readString(dir.resolve("parity-report.md")).lines().findFirst().orElseThrow())
                .isEqualTo("> **FAILED — " + NOT_EVIDENCE + ".** cut-over gate FAILED; "
                        + "unapproved rules applied: INT-CURRENCY (pending_decision)");
    }

    /** A rule the registry does not know is named as such; the ordinary gate accepted it, so it is not a gate failure. */
    @Test
    void aReportOnlyRunNamesARuleMissingFromTheRegistryAmongTheUnapprovedOnes(@TempDir Path dir) throws Exception {
        ParityReport.of(accepted, "r", Map.of(), Map.of()).write(dir, ParityReport.Gate.PARITY);

        JsonNode evidence = new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json"))).get("evidence");
        assertThat(evidence.get("reasons")).extracting(JsonNode::asText)
                .contains("unapproved rules applied: INT-CURRENCY (not in registry)");
    }

    /** The only report without a banner: --cutover, PASSED, every rule used approved. The existing fields stay. */
    @Test
    void aPassingCutoverRunWithOnlyApprovedRulesIsCutOverEvidenceAndHasNoBanner(@TempDir Path dir) throws Exception {
        Coverage full = new Coverage(Coverage.Facet.compared("registered"), Coverage.Facet.compared(Coverage.STATE_BASIS));
        StepResult step = new StepResult("s1", "op.LN-02", 200, 200, List.of(new Classified(
                new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"USD\""),
                Verdict.INTENTIONAL, "INT-CURRENCY")), Verdict.INTENTIONAL);
        ScenarioResult intentional = new ScenarioResult("LN-02", "loan", "title LN-02", "LP-01", Verdict.INTENTIONAL,
                List.of(step), null, full);
        ParityReport report = ParityReport.of(List.of(covered("LN-01", "LP-01", full), intentional), "r", Map.of(),
                Map.of("INT-CURRENCY", rule("INT-CURRENCY", IntentionalDifference.Approval.State.APPROVED)));
        assertThat(report.passed(ParityReport.Gate.CUTOVER)).isTrue();

        report.write(dir, ParityReport.Gate.CUTOVER);

        JsonNode json = new ObjectMapper().readTree(Files.readString(dir.resolve("parity-report.json")));
        assertThat(json.get("evidence").get("cutoverEvidence").asBoolean()).isTrue();
        assertThat(json.get("evidence").get("reasons")).isEmpty();
        assertThat(json.get("passed").asBoolean()).isTrue();
        assertThat(json.get("cutover").asBoolean()).isTrue();
        assertThat(json.get("verdict").asText()).isEqualTo("PASSED");
        assertThat(json.get("rulesUsed").get(0).get("approval").asText()).isEqualTo("approved");
        String md = Files.readString(dir.resolve("parity-report.md"));
        assertThat(md).startsWith("# Parity report r").doesNotContain(NOT_EVIDENCE).contains("Gate: PASSED");
    }
}
