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
                .hasMessageContaining("INT-NO-PATHS: paths are required")
                .hasMessageContaining("INT-UNPINNED-VALUE: VALUE, TYPE and ADDED_IN_SERVICE rules must pin serviceValues or stepValues")
                .hasMessageContaining("INT-APPROVED-BY-NOBODY: an approved rule needs approvedBy")
                .hasMessageContaining("INT-APPROVED-BY-NOBODY: an approved rule needs approvedOn as YYYY-MM-DD")
                .hasMessageContaining("INT-APPROVED-BAD-DATE: an approved rule needs approvedOn as YYYY-MM-DD")
                .hasMessageContaining("INT-BAD-STEP-VALUES: stepValues key LN-05 must be SCENARIO/stepId")
                .hasMessageContaining("INT-BAD-STEP-VALUES: stepValues key LN-06/create is not in scenarios")
                .hasMessageContaining("INT-BAD-REGEX: serviceValues value re:( is a free pattern; use a named shape")
                .hasMessageContaining("INT-IMPOSSIBLE-DATE: an approved rule needs approvedOn as YYYY-MM-DD")
                .hasMessageContaining("INT-ONE-PATH-PINNED: path $.y is not pinned")
                .hasMessageContaining("INT-CATCH-ALL-REGEX: serviceValues value re:.* is a free pattern; use a named shape")
                .hasMessageContaining("INT-ANY-STRING-REGEX: serviceValues value re:\"[^\"]*\" is a free pattern; use a named shape")
                .hasMessageContaining("INT-STATUS-PIN-WILDCARD: a STATUS rule pins the service body only at $ or $.field paths, not $.items[*].code")
                .hasMessageContaining("INT-MIXED-PIN-WILDCARD: a STATUS rule pins the service body only at $ or $.field paths, not $.items[*].code")
                .hasMessageContaining("INT-UNKNOWN-SHAPE: serviceValues value shape:anything is not a known shape (shape:currency, shape:iso-date, shape:iso-instant, shape:prefixed-uuid, shape:uuid)");
    }

    /** Review m2: a match-less rule (a derived field cites one) goes through the same governance checks. */
    @Test
    void aMatchlessRuleNeedsOwnerDecisionAndACompleteApprovalToo() {
        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/matchless.yaml"),
                java.time.LocalDate.of(2026, 10, 17)))
                .hasMessageContaining("INT-DOC-NO-OWNER: owner is required")
                .hasMessageContaining("INT-DOC-NO-OWNER: decision is required")
                .hasMessageContaining("INT-DOC-NO-OWNER: approval is required")
                .hasMessageContaining("INT-DOC-UNSIGNED: an approved rule needs approvedBy")
                .hasMessageContaining("INT-DOC-UNSIGNED: an approved rule needs approvedOn as YYYY-MM-DD")
                .hasMessageContaining("INT-DOC-PENDING-FOREVER: a pending_decision rule needs expires as YYYY-MM-DD");
    }

    @Test
    void anExpiredInterimRuleFailsTheLoadUntilRenewedAndPendingDecisionsMustExpire() {
        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/expiry.yaml"),
                java.time.LocalDate.of(2026, 10, 8)))
                .hasMessageContaining("INT-EXPIRED: expired on 2026-10-01; renew or remove it")
                .hasMessageContaining("INT-BAD-EXPIRY: expires must be YYYY-MM-DD")
                .hasMessageContaining("INT-PENDING-FOREVER: a pending_decision rule needs expires as YYYY-MM-DD")
                .message().doesNotContain("INT-CURRENT");
    }

    @Test
    void aNonUniformAnswerIsNeverAcceptedByARule() {
        IntentionalDifference wide = new IntentionalDifference("INT-ANY", "accepts every kind", new IntentionalDifference.Match(
                List.of(), List.of("authz"), List.of("LN-01"), java.util.EnumSet.allOf(DifferenceKind.class), List.of("**"),
                null, null));
        DifferenceClassifier c = new DifferenceClassifier(List.of(wide));

        assertThat(c.classify(new DifferenceContext("LN-01", Set.of("authz"), "loan.get"),
                new Difference("sameAs:unknown", DifferenceKind.NOT_UNIFORM, "404 {}", "404 {\"a\":1}")).verdict())
                .isEqualTo(Verdict.REGRESSION);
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

    @Test
    void stepValuesPinTheServiceAnswerPerStep() {
        IntentionalDifference rule = new IntentionalDifference("INT-SCHEDULE", "schedule totals", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-01", "LN-18"), List.of(),
                        Set.of(DifferenceKind.VALUE), List.of("$.outstandingBalance"), null, null, Map.of(),
                        Map.of("LN-01/create", Map.of("$.outstandingBalance", List.of("10691.12")),
                                "LN-18/create", Map.of("$.outstandingBalance", List.of("32073.3")))));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        DifferenceContext ln01 = new DifferenceContext("LN-01", Set.of(), "loan.create", "create");

        assertThat(c.classify(ln01, new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10000", "10691.12")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(ln01, new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10000", "32073.3")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(new DifferenceContext("LN-01", Set.of(), "loan.get", "get"),
                new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10000", "10691.12")).verdict())
                .isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void serviceValuesCanBeNamedShapes() {
        IntentionalDifference rule = new IntentionalDifference("INT-ID", "service-generated id", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("OF-ATM-01"), List.of(),
                        Set.of(DifferenceKind.VALUE), List.of("$.id", "$.on", "$.ccy"), null, null,
                        Map.of("$.id", List.of("shape:uuid"), "$.on", List.of("shape:iso-date"), "$.ccy", List.of("shape:currency"))));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        DifferenceContext atm = new DifferenceContext("OF-ATM-01", Set.of(), "of.atm.list", "all");

        assertThat(c.classify(atm, new Difference("$.id", DifferenceKind.VALUE, "\"A-1\"",
                "\"3f2b6c1e-8a4d-4c2b-9f00-1a2b3c4d5e6f\"")).verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(atm, new Difference("$.id", DifferenceKind.VALUE, "\"A-1\"", "\"x\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(atm, new Difference("$.on", DifferenceKind.VALUE, "\"x\"", "\"2026-10-10\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(atm, new Difference("$.ccy", DifferenceKind.VALUE, "\"aed\"", "\"AED\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(atm, new Difference("$.ccy", DifferenceKind.VALUE, "\"AED\"", "\"aed\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void anAmountAtScalePinHoldsBothSidesEqualAndTheServiceAtThatScale() {
        // round-13 DevSecOps finding: a serviceValues pin never reads the monolith side, so "26" or "250" against
        // "25.00" would pass it; amountAtScale compares the figures and checks the service's decimal places
        IntentionalDifference rule = new IntentionalDifference("INT-SCALE", "collection answered at AED scale", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LP-08-S04"), List.of(),
                        Set.of(DifferenceKind.VALUE), List.of("$.Data.InstructedAmount.Amount"), null, null,
                        Map.of(), Map.of(), 2));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        DifferenceContext collect = new DifferenceContext("LP-08-S04", Set.of(), "vrp.payment.create", "collect");
        String amount = "$.Data.InstructedAmount.Amount";

        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"25\"", "\"25.00\"")).ruleId())
                .isEqualTo("INT-SCALE");
        // JSON numbers and a longer monolith scale are the same figure
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "25", "25.00")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"25.000\"", "\"25.00\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        // a different monolith figure
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"26\"", "\"25.00\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"250\"", "\"25.00\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        // a different service figure
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"25\"", "\"25.01\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"25\"", "\"250\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        // the wrong scale on the service side, either way
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"25\"", "\"25.0\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"25\"", "\"25.000\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        // not a decimal on either side, or no monolith value at all
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"twenty-five\"", "\"25.00\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"25\"", "\"2.5E1\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, null, "\"25.00\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        // another kind of difference at the path is never held by the pin, even on an unvalidated in-code rule
        DifferenceClassifier typed = new DifferenceClassifier(List.of(new IntentionalDifference("INT-SCALE-TYPE", "x",
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LP-08-S04"), List.of(),
                        Set.of(DifferenceKind.VALUE, DifferenceKind.TYPE), List.of(amount), null, null, Map.of(), Map.of(), 2))));
        assertThat(typed.classify(collect, new Difference(amount, DifferenceKind.TYPE, "25", "\"25.00\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(typed.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"25\"", "\"25.00\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
    }

    @Test
    void anAmountAtScalePinLoadsWithoutAServiceValuesPinAndIsBoundedToValueRulesAndMinorUnits() {
        DifferenceClassifier c = DifferenceClassifier.load(Path.of("src/test/resources/amount-at-scale.yaml"));
        assertThat(c.rule("INT-SCALE").match().amountAtScale()).isEqualTo(2);
        assertThat(c.classify(new DifferenceContext("LP-08-S04", Set.of(), "vrp.payment.create", "collect"),
                new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"25\"", "\"25.00\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(new DifferenceContext("LP-08-S04", Set.of(), "vrp.payment.create", "collect"),
                new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"26\"", "\"25.00\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);

        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/amount-at-scale.yaml")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INT-SCALE-TOO-BIG: amountAtScale must be 0..4")
                .hasMessageContaining("INT-SCALE-NEGATIVE: amountAtScale must be 0..4")
                .hasMessageContaining("INT-SCALE-KINDS: amountAtScale holds a VALUE difference only; kinds must be [VALUE]")
                .hasMessageContaining("INT-SCALE-NO-STEPS: an amountAtScale rule must list steps (SCENARIO/stepId)");
    }

    @Test
    void anAmountAtScalePinReadsNoSignedOrTrailingTextOnEitherSide() {
        // round-13 DevSecOps should-fix: a leading plus or trailing text is not a plain decimal on either side; a
        // leading minus is a figure, so it is equal only to the same negative figure at the scale
        IntentionalDifference rule = new IntentionalDifference("INT-SCALE", "x",
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LP-08-S04"), List.of(),
                        Set.of(DifferenceKind.VALUE), List.of("$.Data.InstructedAmount.Amount"), null, null,
                        Map.of(), Map.of(), 2));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        DifferenceContext collect = new DifferenceContext("LP-08-S04", Set.of(), "vrp.payment.create", "collect");
        String amount = "$.Data.InstructedAmount.Amount";

        for (String monolith : List.of("\"-25\"", "\"+25\"", "\"25abc\"", "\" 25\"", "\"25 \"")) {
            assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, monolith, "\"25.00\"")).verdict())
                    .as("monolith " + monolith).isEqualTo(Verdict.REGRESSION);
        }
        for (String service : List.of("\"-25.00\"", "\"+25.00\"", "\"25.00abc\"", "\" 25.00\"", "\"25.00 \"")) {
            assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"25\"", service)).verdict())
                    .as("service " + service).isEqualTo(Verdict.REGRESSION);
        }
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"+25\"", "\"+25.00\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(collect, new Difference(amount, DifferenceKind.VALUE, "\"-25\"", "\"-25.00\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
    }

    @Test
    void monolithStepValuesPinTheMonolithSidePerStepWithExactSemantics() {
        // round-13 DevSecOps finding on INT-BULK-REPORT-AMOUNT-MINOR-UNITS: a stepValues pin never reads the monolith
        // side, so "1499.00" or "15000.00" against the pinned "1500" would pass it; monolithStepValues pins the
        // monolith figure the run showed on each step, with the same exact-value semantics as the service pin
        String amount = "$.Data.Items[*].Amount";
        IntentionalDifference rule = new IntentionalDifference("INT-MINOR-UNITS", "report amounts at minor units", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LP-09-D10"),
                        List.of("LP-09-D10/report-jpy", "LP-09-D10/report-kwd"),
                        Set.of(DifferenceKind.VALUE), List.of(amount), null, null, Map.of(),
                        Map.of("LP-09-D10/report-jpy", Map.of(amount, List.of("\"1500\"")),
                                "LP-09-D10/report-kwd", Map.of(amount, List.of("\"1.234\""))),
                        null, Map.of(),
                        Map.of("LP-09-D10/report-jpy", Map.of(amount, List.of("\"1500.00\"")),
                                "LP-09-D10/report-kwd", Map.of(amount, List.of("\"1.23\"")))));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        DifferenceContext jpy = new DifferenceContext("LP-09-D10", Set.of("money"), "bulk.file.report", "report-jpy");
        DifferenceContext kwd = new DifferenceContext("LP-09-D10", Set.of("money"), "bulk.file.report", "report-kwd");
        String item = "$.Data.Items[0].Amount";

        assertThat(c.classify(jpy, new Difference(item, DifferenceKind.VALUE, "\"1500.00\"", "\"1500\"")).ruleId())
                .isEqualTo("INT-MINOR-UNITS");
        assertThat(c.classify(kwd, new Difference(item, DifferenceKind.VALUE, "\"1.23\"", "\"1.234\"")).ruleId())
                .isEqualTo("INT-MINOR-UNITS");
        // a different monolith figure on the same step
        assertThat(c.classify(jpy, new Difference(item, DifferenceKind.VALUE, "\"1499.00\"", "\"1500\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(jpy, new Difference(item, DifferenceKind.VALUE, "\"15000.00\"", "\"1500\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(kwd, new Difference(item, DifferenceKind.VALUE, "\"1.24\"", "\"1.234\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(kwd, new Difference(item, DifferenceKind.VALUE, "\"12.30\"", "\"1.234\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        // exact semantics: a bare JSON number, a longer scale or a missing monolith value is not the pinned string
        assertThat(c.classify(jpy, new Difference(item, DifferenceKind.VALUE, "1500.00", "\"1500\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(jpy, new Difference(item, DifferenceKind.VALUE, "\"1500.000\"", "\"1500\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(jpy, new Difference(item, DifferenceKind.VALUE, null, "\"1500\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        // one step's pair on the other step, and a step the rule does not pin
        assertThat(c.classify(jpy, new Difference(item, DifferenceKind.VALUE, "\"1.23\"", "\"1.234\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(kwd, new Difference(item, DifferenceKind.VALUE, "\"1500.00\"", "\"1500\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(new DifferenceContext("LP-09-D10", Set.of("money"), "bulk.file.status", "upload-jpy"),
                new Difference(item, DifferenceKind.VALUE, "\"1500.00\"", "\"1500\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void monolithValuesPinTheMonolithSideRuleWideAndAcceptNamedShapes() {
        IntentionalDifference rule = new IntentionalDifference("INT-CCY", "currency upper-cased, date re-answered", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("OF-ATM-01"), List.of(),
                        Set.of(DifferenceKind.VALUE), List.of("$.ccy", "$.on"), null, null,
                        Map.of("$.ccy", List.of("\"AED\""), "$.on", List.of("shape:iso-date")), Map.of(), null,
                        Map.of("$.ccy", List.of("\"aed\""), "$.on", List.of("shape:iso-date")), Map.of()));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        DifferenceContext atm = new DifferenceContext("OF-ATM-01", Set.of(), "of.atm.list", "all");

        assertThat(c.classify(atm, new Difference("$.ccy", DifferenceKind.VALUE, "\"aed\"", "\"AED\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(atm, new Difference("$.ccy", DifferenceKind.VALUE, "\"usd\"", "\"AED\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(atm, new Difference("$.on", DifferenceKind.VALUE, "\"2026-10-10\"", "\"2026-10-11\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(atm, new Difference("$.on", DifferenceKind.VALUE, "\"10/10/2026\"", "\"2026-10-11\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
        // a pin on an ancestor path covers the leaf beneath it
        IntentionalDifference parent = new IntentionalDifference("INT-PARENT", "x",
                new IntentionalDifference.Match(List.of(), List.of(), List.of("OF-ATM-01"), List.of(),
                        Set.of(DifferenceKind.VALUE), List.of("$.data"), null, null,
                        Map.of("$.data", List.of("\"b\"")), Map.of(), null, Map.of("$.data", List.of("\"a\"")), Map.of()));
        DifferenceClassifier p = new DifferenceClassifier(List.of(parent));
        assertThat(p.classify(atm, new Difference("$.data.x", DifferenceKind.VALUE, "\"a\"", "\"b\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(p.classify(atm, new Difference("$.data.x", DifferenceKind.VALUE, "\"c\"", "\"b\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void monolithPinsLoadAtTheRulesOwnPathsAndStepsAndAreRefusedAnywhereElse() {
        DifferenceClassifier c = DifferenceClassifier.load(Path.of("src/test/resources/monolith-values.yaml"));
        assertThat(c.rule("INT-MONO-STEP").match().monolithStepValues())
                .containsOnlyKeys("LP-09-D10/report-jpy", "LP-09-D10/report-kwd");
        assertThat(c.rule("INT-MONO-RULE").match().monolithValues()).containsOnlyKeys("$.ccy", "$.on");
        DifferenceContext kwd = new DifferenceContext("LP-09-D10", Set.of("money"), "bulk.file.report", "report-kwd");
        assertThat(c.classify(kwd, new Difference("$.Data.Items[0].Amount", DifferenceKind.VALUE, "\"1.23\"", "\"1.234\"")).ruleId())
                .isEqualTo("INT-MONO-STEP");
        assertThat(c.classify(kwd, new Difference("$.Data.Items[0].Amount", DifferenceKind.VALUE, "\"1.24\"", "\"1.234\"")).verdict())
                .isEqualTo(Verdict.REGRESSION);

        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/monolith-values.yaml")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INT-MONO-PATH: monolithValues path $.Data.Items[*].Currency is not in paths")
                .hasMessageContaining("INT-MONO-STEP: monolithStepValues key LP-09-D10/report-kwd is not in steps")
                .hasMessageContaining("INT-MONO-STEP: monolithStepValues path $.Data.Items[*].Currency on LP-09-D10/report-jpy is not in paths")
                .hasMessageContaining("INT-MONO-NO-STEPS: monolithStepValues key LP-09-D10/report-jpy is not in steps")
                .hasMessageContaining("INT-MONO-KEY: monolithStepValues key LP-09-D10 must be SCENARIO/stepId")
                .hasMessageContaining("INT-MONO-REGEX: monolithValues value re:.* is a free pattern; use a named shape")
                .hasMessageContaining("INT-MONO-SHAPE: monolithValues value shape:money is not a known shape")
                .hasMessageContaining("INT-MONO-EMPTY: monolithValues path $.Data.Items[*].Amount pins no value")
                .hasMessageContaining("INT-MONO-KINDS: monolithValues and monolithStepValues hold paired differences only");
        // a typo in the key is refused like any other unknown key
        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/monolith-values-typo.yaml")))
                .hasMessageContaining("monolithStepValue");
    }

    @Test
    void aStatusRuleWithPinnedValuesAlsoChecksTheServiceBody() {
        // CU-09: 200 -> 422 is accepted only when the service names the refusal it was ruled to give
        IntentionalDifference rule = new IntentionalDifference("INT-RELEASE", "release refused", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("CU-09"), List.of(),
                        Set.of(DifferenceKind.STATUS), List.of(), "200", "422",
                        Map.of("$.code", List.of("\"RESERVATION_NOT_FOUND\""))));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        Difference status = new Difference("status", DifferenceKind.STATUS, "200", "422");

        assertThat(c.classify(cu09(body("{\"code\":\"RESERVATION_NOT_FOUND\",\"message\":\"m\"}")), status).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(cu09(body("{\"code\":\"RELEASE_EXCEEDS_RESERVATION\"}")), status).verdict())
                .isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(cu09(body("{\"message\":\"m\"}")), status).verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(cu09(null), status).verdict()).isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void aStatusRulesStepValuesPinTheServiceBodyPerStep() {
        IntentionalDifference rule = new IntentionalDifference("INT-RELEASE", "release refused", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("CU-09"), List.of(),
                        Set.of(DifferenceKind.STATUS), List.of(), "200", "422", Map.of(),
                        Map.of("CU-09/release-more", Map.of("$.code", List.of("\"RESERVATION_NOT_FOUND\"")))));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        Difference status = new Difference("status", DifferenceKind.STATUS, "200", "422");

        assertThat(c.classify(cu09(body("{\"code\":\"RESERVATION_NOT_FOUND\"}")), status).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(cu09(body("{\"code\":\"OTHER\"}")), status).verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(new DifferenceContext("CU-09", Set.of(), "customer.releaseCredit", "other-step", null),
                status).verdict()).isEqualTo(Verdict.REGRESSION);
    }

    @Test
    void aRuleThatAlsoAcceptsValuesChecksItsBodyPinsOnAStatusDifferenceToo() {
        // LN-11/pay-after-payoff: 500 -> 200 is accepted only with the pinned loan status
        IntentionalDifference rule = new IntentionalDifference("INT-PAYOFF", "payoff", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-11"), List.of(),
                        Set.of(DifferenceKind.STATUS, DifferenceKind.VALUE), List.of("$.status"), "500", "200",
                        Map.of("$.status", List.of("\"DISBURSED\""))));
        DifferenceClassifier c = new DifferenceClassifier(List.of(rule));
        Difference status = new Difference("status", DifferenceKind.STATUS, "500", "200");
        java.util.function.Function<String, DifferenceContext> ln11 = json -> new DifferenceContext("LN-11", Set.of(),
                "loan.pay", "pay-after-payoff", json == null ? null : body(json));

        assertThat(c.classify(ln11.apply("{\"status\":\"DISBURSED\"}"), status).verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(ln11.apply("{\"status\":\"CLOSED\"}"), status).verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(ln11.apply(null), status).verdict()).isEqualTo(Verdict.REGRESSION);
    }

    private static DifferenceContext cu09(com.fasterxml.jackson.databind.JsonNode serviceBody) {
        return new DifferenceContext("CU-09", Set.of(), "customer.releaseCredit", "release-more", serviceBody);
    }

    private static com.fasterxml.jackson.databind.JsonNode body(String json) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** Section 2.3 step 4: an ADDED event rule pins the count, which is the "emitted exactly once" check. */
    @Test
    void anAddedEventRuleNeedsAPinnedCountAndThePinAcceptsOnlyThatCount() {
        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/event-unpinned.yaml")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INT-EV-RISK-ASSESSED")
                .hasMessageContaining("pin");

        DifferenceClassifier pinned = new DifferenceClassifier(List.of(new IntentionalDifference("INT-EV-RISK-ASSESSED", "once",
                new IntentionalDifference.Match(List.of(), List.of(), List.of("RK-01"), List.of(),
                        Set.of(DifferenceKind.ADDED_IN_SERVICE), List.of("$events.riskAssessed"), null, null,
                        Map.of("$events.riskAssessed", List.of("1"))))));
        DifferenceContext ctx = new DifferenceContext("RK-01", Set.of(), "risk.assess", "assess");

        assertThat(pinned.classify(ctx, new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(pinned.classify(ctx, new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "2")).verdict())
                .isEqualTo(Verdict.ADDITIVE);
        assertThat(pinned.classify(ctx, new Difference("$events.unmapped.Weird.v1", DifferenceKind.ADDED_IN_SERVICE, null, "1")).verdict())
                .isEqualTo(Verdict.ADDITIVE);
    }

    /**
     * Review round 12, B1: the scenario says what the services side must write; a count other than that is a
     * REGRESSION whatever the registry holds, and a rule naming the kind does not load.
     */
    @Test
    void noRuleMayAcceptAServiceEventCountTheScenarioExpectedOtherwise() {
        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/service-event-expected-kind.yaml")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INT-EXPECTED")
                .hasMessageContaining("SERVICE_EVENT_EXPECTED cannot be accepted");
        DifferenceClassifier wide = new DifferenceClassifier(List.of(new IntentionalDifference("INT-WIDE", "everything",
                new IntentionalDifference.Match(List.of(), List.of(), List.of(), List.of(),
                        Set.of(DifferenceKind.SERVICE_EVENT_EXPECTED, DifferenceKind.ADDED_IN_SERVICE), List.of("$events.**"),
                        null, null, Map.of("$events.**", List.of("1", "0"))))));

        Classified c = wide.classify(new DifferenceContext("OF-CON-01", Set.of(), "of.consent.create", "create"),
                new Difference("$events.consentCreated", DifferenceKind.SERVICE_EVENT_EXPECTED, "1", "0"));

        assertThat(c.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(c.ruleId()).isNull();
    }

    /**
     * Review round 12, M5 and M6, and the re-check's RM1: a count pin ({@code $events.<name>}) pins the count only,
     * so the event's key and field leaves are a REGRESSION under a rule that pins just the count and are held by a
     * rule that pins them (a leaf the rule does not pin is never accepted); under
     * stepValues a step accepts only the paths its own entry (or serviceValues) pins, so a path the registry lists
     * for another step is not accepted on this one, and the registry needs every listed path pinned in some entry.
     */
    @Test
    void aCountPinHoldsTheCountOnlyAndAStepValuesEntryAcceptsOnlyWhatItPins() {
        IntentionalDifference countOnly = new IntentionalDifference("INT-EV-COUNT", "count only", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("AC-01-S02"), List.of(),
                        Set.of(DifferenceKind.ADDED_IN_SERVICE), List.of("$events.accountDebited"), null, null,
                        Map.of("$events.accountDebited", List.of("1"))));
        IntentionalDifference pinned = new IntentionalDifference("INT-EV-LEG", "the leg itself", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("AC-01-S02", "LN-11"), List.of(),
                        Set.of(DifferenceKind.ADDED_IN_SERVICE),
                        List.of("$events.accountDebited", "$events.accountDebited[*].amount", "$events.creditReleased"), null, null,
                        Map.of("$events.accountDebited[*].amount", List.of("\"1000.00\"")),
                        Map.of("AC-01-S02/credit-1000", Map.of("$events.accountDebited", List.of("1")),
                                "LN-11/payoff", Map.of("$events.creditReleased", List.of("1")))));
        DifferenceContext credit = new DifferenceContext("AC-01-S02", Set.of(), "journal.post", "credit-1000");
        Difference count = new Difference("$events.accountDebited", DifferenceKind.ADDED_IN_SERVICE, null, "1");
        Difference amount = new Difference("$events.accountDebited[0].amount", DifferenceKind.ADDED_IN_SERVICE, null, "\"1.00\"");
        Difference key = new Difference("$events.accountDebited[0].key", DifferenceKind.ADDED_IN_SERVICE, null, "\"${clearingAccountId}\"");

        DifferenceClassifier loose = new DifferenceClassifier(List.of(countOnly));
        assertThat(loose.classify(credit, count).verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(loose.classify(credit, amount).verdict()).as("a count-only rule accepts the count path only").isEqualTo(Verdict.REGRESSION);

        DifferenceClassifier strict = new DifferenceClassifier(List.of(pinned));
        assertThat(strict.classify(credit, count).verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(strict.classify(credit, amount).verdict()).as("the wrong amount").isEqualTo(Verdict.REGRESSION);
        assertThat(strict.classify(credit, new Difference("$events.accountDebited[0].amount", DifferenceKind.ADDED_IN_SERVICE, null, "\"1000.00\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(strict.classify(credit, key).verdict()).as("an unpinned leaf under a pinned count is a REGRESSION").isEqualTo(Verdict.REGRESSION);
        assertThat(strict.classify(credit, new Difference("$events.creditReleased", DifferenceKind.ADDED_IN_SERVICE, null, "1")).verdict())
                .as("a path pinned on another step only").isEqualTo(Verdict.ADDITIVE);
        assertThat(strict.classify(new DifferenceContext("LN-11", Set.of(), "loan.pay", "payoff"),
                new Difference("$events.creditReleased", DifferenceKind.ADDED_IN_SERVICE, null, "1")).verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(strict.classify(new DifferenceContext("LN-11", Set.of(), "loan.pay", "payoff"), count).verdict())
                .as("the debit count is pinned on the credit step only").isEqualTo(Verdict.ADDITIVE);
    }

    /** Section 3: a read-back mismatch is a side's own inconsistency; no registry entry can accept it. */
    @Test
    void noRuleMayNameStateNotPersistedOrDerivedAndAStateMismatchIsAlwaysARegression() {
        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/state-kind.yaml")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INT-STATE")
                .hasMessageContaining("STATE_NOT_PERSISTED cannot be accepted");
        assertThatThrownBy(() -> DifferenceClassifier.load(Path.of("src/test/resources/registry-invalid/derived-kind.yaml")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INT-DERIVED")
                .hasMessageContaining("DERIVED");

        DifferenceClassifier wide = new DifferenceClassifier(List.of(new IntentionalDifference("INT-WIDE", "everything",
                new IntentionalDifference.Match(List.of(), List.of(), List.of(), List.of(),
                        Set.of(DifferenceKind.STATE_NOT_PERSISTED, DifferenceKind.VALUE), List.of("$state.**", "$.**"),
                        null, null, Map.of()))));
        Classified c = wide.classify(new DifferenceContext("LN-01", Set.of(), "loan.create", "create"),
                new Difference("$state.status", DifferenceKind.STATE_NOT_PERSISTED, "\"CREATED\"", "\"APPROVED\""));

        assertThat(c.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(c.ruleId()).isNull();
    }
}
