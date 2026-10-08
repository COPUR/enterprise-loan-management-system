package com.bank.parity.classify;

import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DifferenceClassifierTest {

    private static final IntentionalDifference CURRENCY = new IntentionalDifference(
            "INT-CURRENCY", "Currency is a required field in the new services",
            new IntentionalDifference.Match(List.of("loan.*", "payment.create"), List.of(), List.of(),
                    Set.of(DifferenceKind.ADDED_IN_SERVICE), List.of("$.currency"), null, null));

    private static final IntentionalDifference OWNERSHIP = new IntentionalDifference(
            "INT-OWNERSHIP", "Ownership checks added",
            new IntentionalDifference.Match(List.of(), List.of("ownership"), List.of(),
                    Set.of(DifferenceKind.STATUS), List.of(), "2xx", "403"));

    private final DifferenceClassifier classifier = new DifferenceClassifier(List.of(CURRENCY, OWNERSHIP));

    @Test
    void matchingIntentionalRuleClassifiesAsIntentional() {
        Classified c = classifier.classify(
                new DifferenceContext("LN-01", Set.of("happy-path"), "loan.create"),
                new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"USD\""));

        assertThat(c.verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.ruleId()).isEqualTo("INT-CURRENCY");
    }

    @Test
    void statusRuleMatchesStatusFamilies() {
        Classified c = classifier.classify(
                new DifferenceContext("PAY-07", Set.of("ownership"), "payment.get"),
                new Difference("status", DifferenceKind.STATUS, "200", "403"));

        assertThat(c.verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.ruleId()).isEqualTo("INT-OWNERSHIP");
    }

    @Test
    void statusRuleDoesNotMatchOtherStatuses() {
        Classified c = classifier.classify(
                new DifferenceContext("PAY-07", Set.of("ownership"), "payment.get"),
                new Difference("status", DifferenceKind.STATUS, "200", "500"));

        assertThat(c.verdict()).isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void unmatchedValueChangeIsARegression() {
        Classified c = classifier.classify(
                new DifferenceContext("LN-03", Set.of(), "loan.get"),
                new Difference("$.status", DifferenceKind.VALUE, "\"APPROVED\"", "\"PENDING\""));

        assertThat(c.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(c.ruleId()).isNull();
    }

    @Test
    void unmatchedAddedFieldIsAdditiveNotARegression() {
        Classified c = classifier.classify(
                new DifferenceContext("LN-03", Set.of(), "loan.get"),
                new Difference("$.version", DifferenceKind.ADDED_IN_SERVICE, null, "1"));

        assertThat(c.verdict()).isEqualTo(Verdict.ADDITIVE);
    }

    @Test
    void ruleScopedToOperationDoesNotLeakToOthers() {
        Classified c = classifier.classify(
                new DifferenceContext("CUS-01", Set.of(), "customer.create"),
                new Difference("$.currency", DifferenceKind.MISSING_IN_SERVICE, "\"USD\"", null));

        assertThat(c.verdict()).isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void ruleCanBeScopedToScenarioIds() {
        IntentionalDifference scenarioRule = new IntentionalDifference("INT-X", "x",
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-0*"),
                        Set.of(DifferenceKind.VALUE), List.of("$.**.amount"), null, null));
        DifferenceClassifier c = new DifferenceClassifier(List.of(scenarioRule));

        assertThat(c.classify(new DifferenceContext("LN-02", Set.of(), "loan.get"),
                new Difference("$.installments[0].amount", DifferenceKind.VALUE, "1", "2")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(new DifferenceContext("LN-12", Set.of(), "loan.get"),
                new Difference("$.installments[0].amount", DifferenceKind.VALUE, "1", "2")).verdict())
                .isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void documentationOnlyRuleWithoutMatchNeverMatches() {
        DifferenceClassifier c = new DifferenceClassifier(List.of(
                new IntentionalDifference("INT-DOC", "not observable over the API", null)));

        assertThat(c.classify(new DifferenceContext("LN-01", Set.of(), "loan.get"),
                new Difference("$.status", DifferenceKind.VALUE, "1", "2")).verdict()).isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void loadsTheRegistryFromYaml() {
        DifferenceClassifier c = DifferenceClassifier.load(java.nio.file.Path.of("src/test/resources/intentional-fixture.yaml"));

        assertThat(c.rules()).extracting(IntentionalDifference::id).containsExactly("INT-CURRENCY", "INT-DOC");
        assertThat(c.classify(new DifferenceContext("LN-01", Set.of(), "loan.create"),
                new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"USD\"")).ruleId())
                .isEqualTo("INT-CURRENCY");
    }

    @Test
    void registryRejectsUnknownKeysSoATypoCannotWidenARule() {
        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/typo.yaml")))
                .hasMessageContaining("path");
    }

    @Test
    void registryRequiresOwnerDecisionApprovalScenariosAndPinnedStatuses() {
        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/incomplete.yaml")))
                .hasMessageContaining("INT-NO-OWNER: owner is required")
                .hasMessageContaining("INT-NO-OWNER: decision is required")
                .hasMessageContaining("INT-NO-OWNER: approval is required")
                .hasMessageContaining("INT-NO-OWNER: scenarios must list scenario ids")
                .hasMessageContaining("INT-WIDE-STATUS: scenarios must list scenario ids")
                .hasMessageContaining("INT-WIDE-STATUS: serviceStatus must be an exact code")
                .hasMessageContaining("INT-AUTH-AS-ERROR: accepting 403 needs an authorization tag")
                .hasMessageContaining("INT-NO-PATHS: paths are required");
    }

    @Test
    void approvalStateIsLoaded() {
        DifferenceClassifier c = DifferenceClassifier.load(Path.of("src/test/resources/intentional-fixture.yaml"));

        assertThat(c.rule("INT-CURRENCY").approved()).isTrue();
        assertThat(c.rule("INT-CURRENCY").owner()).isEqualTo("lending squad");
    }

    @Test
    void ruleCanBeScopedToSteps() {
        IntentionalDifference rule = new IntentionalDifference("INT-ERR-409", "state conflict", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-08"), List.of("LN-08/approve-twice"),
                        Set.of(DifferenceKind.STATUS), List.of(), "500", "409", Map.of()));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        Difference conflict = new Difference("status", DifferenceKind.STATUS, "500", "409");

        assertThat(c.classify(new DifferenceContext("LN-08", Set.of(), "loan.approve", "approve-twice"), conflict).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(new DifferenceContext("LN-08", Set.of(), "loan.cancel", "cancel-after-reject"), conflict).verdict())
                .isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void serviceValuesPinWhatTheServiceMayAnswer() {
        IntentionalDifference rule = new IntentionalDifference("INT-USD-ONLY", "non-USD is reviewed", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("RK-12"), List.of(),
                        Set.of(DifferenceKind.VALUE), List.of("$.decision"), null, null,
                        Map.of("$.decision", List.of("\"REVIEW\""))));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        DifferenceContext rk12 = new DifferenceContext("RK-12", Set.of(), "risk.assess", "assess");

        assertThat(c.classify(rk12, new Difference("$.decision", DifferenceKind.VALUE, "\"ALLOW\"", "\"REVIEW\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(rk12, new Difference("$.decision", DifferenceKind.VALUE, "\"ALLOW\"", "\"BLOCK\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
    }
}
