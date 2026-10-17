package com.bank.parity.run;

import com.bank.parity.classify.Classified;
import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.DifferenceContext;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.compare.CompareMode;
import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.events.EventSource;
import com.bank.parity.events.RecordedEvent;
import com.bank.parity.events.Watermark;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.scenario.Step;
import com.bank.parity.target.Exchange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Round-12 re-check findings (RM1, r1..r5), each as the gap the harness or the shipped catalog still had at the
 * round-12 fix commit: red there, green after. Written against the API that commit already had.
 */
class R12RecheckRegressionTest {

    private static final Path CATALOG_DIR = Path.of("../catalog");
    private static final ParityRun.Catalog CATALOG = ParityRun.Catalog.load(CATALOG_DIR);

    private static ScenarioRunner runner(Map<String, String> runVariables) {
        return new ScenarioRunner(CATALOG.classifier(), CATALOG.ignoredPaths(), CATALOG.maskedPaths(), CATALOG.unorderedPaths(), runVariables)
                .withPause(ms -> { });
    }

    private static Scenario shipped(String context, String id) {
        return ScenarioCatalog.load(CATALOG_DIR.resolve("scenarios"), context, id).getFirst();
    }

    private static Classified classify(String scenario, String operation, String stepId, Difference diff) {
        return CATALOG.classifier().classify(new DifferenceContext(scenario, Set.of(), operation, stepId), diff);
    }

    private static Difference added(String path, String value) {
        return new Difference(path, DifferenceKind.ADDED_IN_SERVICE, null, value);
    }

    private static List<String> lines(StepResult step) {
        return step.differences().stream()
                .map(c -> c.difference().path() + "=" + c.difference().serviceValue() + " " + c.verdict() + " " + c.ruleId()).toList();
    }

    // --------------------------------------------------------------------------------------------------- RM1
    /**
     * The approved reservation rule pinned the count only, and a count pin accepted every leaf beneath it: a disburse
     * that reserved 1.00 EUR on another customer passed {@code --cutover} as accepted by an approved rule. A rule now
     * accepts a leaf only where it pins it, and the shipped rule pins the customer, the principal and the currency.
     */
    @Test
    void rm1_theApprovedReservationRuleHoldsTheReservationToItsCustomerAmountAndCurrency() {
        ScenarioResult wrong = disburse("CUST-OTHER", "1.00", "EUR");
        ScenarioResult right = disburse("CUST-12345678", "10000.00", "USD");

        List<String> wrongLines = lines(wrong.steps().getFirst());
        assertThat(wrongLines).as(wrongLines.toString()).contains(
                "$events.creditReserved=1 INTENTIONAL INT-EV-LOAN-CUSTOMER-RESERVATION",
                "$events.creditReserved[0].key=\"CUST-OTHER\" REGRESSION null",
                "$events.creditReserved[0].reservedAmount=\"1.00\" REGRESSION null",
                "$events.creditReserved[0].currency=\"EUR\" REGRESSION null");
        assertThat(wrong.verdict()).isEqualTo(Verdict.REGRESSION);
        List<String> rightLines = lines(right.steps().getFirst());
        assertThat(rightLines).as(rightLines.toString()).containsExactlyInAnyOrder(
                "$events.creditReserved=1 INTENTIONAL INT-EV-LOAN-CUSTOMER-RESERVATION",
                "$events.creditReserved[0].key=\"CUST-12345678\" INTENTIONAL INT-EV-LOAN-CUSTOMER-RESERVATION",
                "$events.creditReserved[0].reservedAmount=\"10000.00\" INTENTIONAL INT-EV-LOAN-CUSTOMER-RESERVATION",
                "$events.creditReserved[0].currency=\"USD\" INTENTIONAL INT-EV-LOAN-CUSTOMER-RESERVATION");
        assertThat(right.verdict()).isEqualTo(Verdict.INTENTIONAL);
        IntentionalDifference rule = CATALOG.classifier().rule("INT-EV-LOAN-CUSTOMER-RESERVATION");
        assertThat(rule.approval().state()).isEqualTo(IntentionalDifference.Approval.State.APPROVED);
        assertThat(rule.approval().approvedBy()).isEqualTo("COPUR");
        assertThat(rule.approval().approvedOn()).isEqualTo("2026-10-17");
    }

    private static ScenarioResult disburse(String customer, String amount, String currency) {
        FakeEventSource mEvents = new FakeEventSource("oracle");
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.disburse", 200, "{\"loanId\":\"L-M\",\"status\":\"DISBURSED\"}");
        FakeTarget services = new FakeTarget("services").on("loan.disburse", c -> {
            sEvents.record("outbox", "Customer.Customer.CreditReserved.v1", "Customer", customer,
                    "{\"aggregateId\":\"" + customer + "\",\"data\":{\"reservedAmount\":{\"amount\":\"" + amount + "\",\"currency\":\"" + currency + "\"}}}");
            return Exchange.of(200, FakeTarget.json("{\"loanId\":\"L-S\",\"status\":\"DISBURSED\"}"));
        });
        Scenario full = shipped("loan", "LN-06");
        Step disburse = full.steps().stream().filter(s -> s.id().equals("disburse")).findFirst().orElseThrow();
        return runner(Map.of()).withEvents(CATALOG.events(), mEvents, sEvents, 0L)
                .run(full.withSteps(List.of(disburse)), monolith, services);
    }

    /** No shipped rule accepting a service-only event accepts a wrong key beside the count, on any step it names. */
    @Test
    void rm1_noShippedEventRuleAcceptsAWrongKeyBesideTheCount() {
        List<String> accepting = new ArrayList<>();
        int checked = 0;
        for (IntentionalDifference rule : CATALOG.classifier().rules()) {
            IntentionalDifference.Match m = rule.match();
            if (m == null || !m.kinds().contains(DifferenceKind.ADDED_IN_SERVICE)) {
                continue;
            }
            for (String path : m.paths()) {
                if (!path.matches("\\$events\\.[A-Za-z]+")) {
                    continue;
                }
                List<String> keys = new ArrayList<>(m.steps());
                keys.addAll(m.stepValues().keySet());
                for (String key : keys) {
                    String sc = key.substring(0, key.indexOf('/'));
                    String st = key.substring(key.indexOf('/') + 1);
                    String op = st.equals(ScenarioRunner.END_STEP) ? null : opOf(sc, st);
                    Classified c = classify(sc, op, st, added(path + "[0].key", "\"WRONG-ID\""));
                    checked++;
                    if (c.verdict() != Verdict.REGRESSION) {
                        accepting.add(rule.id() + "@" + key + " " + c.verdict() + " " + c.ruleId());
                    }
                }
            }
        }
        assertThat(checked).isGreaterThan(200);
        assertThat(accepting).as("a wrong key is a REGRESSION, accepted by nobody").isEmpty();
    }

    /** A rule says what it accepts beneath the count: nothing without a pin; with a pin, the pinned value or shape only. */
    @Test
    void rm1_aLeafUnderACountPinIsAcceptedOnlyWhereTheRulePinsIt(@TempDir Path dir) throws Exception {
        Path yaml = dir.resolve("r.yaml");
        Files.writeString(yaml, """
                differences:
                  - id: T-COUNT-ONLY
                    description: probe
                    owner: probe
                    decision: probe
                    approval: {state: proposed}
                    match:
                      scenarios: ["RK-01"]
                      steps: ["RK-01/assess"]
                      kinds: ["ADDED_IN_SERVICE"]
                      paths: ["$events.riskAssessed"]
                      serviceValues: {"$events.riskAssessed": ["1"]}
                  - id: T-KEY-PINNED
                    description: probe
                    owner: probe
                    decision: probe
                    approval: {state: proposed}
                    match:
                      scenarios: ["RK-02"]
                      kinds: ["ADDED_IN_SERVICE"]
                      paths: ["$events.riskAssessed", "$events.riskAssessed[*].key"]
                      serviceValues: {"$events.riskAssessed[*].key": ["shape:uuid"]}
                      stepValues:
                        "RK-02/at-10000": {"$events.riskAssessed": ["1"]}
                  - id: T-TWO-EVENTS
                    description: probe
                    owner: probe
                    decision: probe
                    approval: {state: proposed}
                    match:
                      scenarios: ["LN-06"]
                      kinds: ["ADDED_IN_SERVICE"]
                      paths: ["$events.creditReserved", "$events.creditReserved[*].key", "$events.creditReleased", "$events.creditReleased[*].key"]
                      serviceValues:
                        "$events.creditReserved[*].key": ["\\"C-1\\""]
                        "$events.creditReleased[*].key": ["\\"C-1\\""]
                      stepValues:
                        "LN-06/disburse": {"$events.creditReserved": ["1"]}
                        "LN-06/get": {"$events.creditReleased": ["1"]}
                """);
        DifferenceClassifier c = DifferenceClassifier.load(yaml);
        DifferenceContext countOnly = new DifferenceContext("RK-01", Set.of(), "risk.assess", "assess");
        assertThat(c.classify(countOnly, added("$events.riskAssessed", "1")).verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(countOnly, added("$events.riskAssessed[0].key", "\"RISK-1\"")).verdict())
                .as("a count-only rule accepts the count path only").isEqualTo(Verdict.REGRESSION);
        DifferenceContext pinned = new DifferenceContext("RK-02", Set.of(), "risk.assess", "at-10000");
        assertThat(c.classify(pinned, added("$events.riskAssessed", "1")).verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(pinned, added("$events.riskAssessed[0].key", "\"3f2504e0-4f89-11d3-9a0c-0305e82c3301\"")).ruleId())
                .isEqualTo("T-KEY-PINNED");
        assertThat(c.classify(pinned, added("$events.riskAssessed[0].key", "\"RISK-1\"")).verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(pinned, added("$events.riskAssessed[0].decision", "\"ALLOW\"")).verdict())
                .as("an unpinned field is not accepted by the key pin").isEqualTo(Verdict.REGRESSION);
        // the leaf of an event no rule accepts at all is a REGRESSION too, not an additive extra
        assertThat(c.classify(countOnly, added("$events.complianceScreened[0].key", "\"CMP-1\"")).verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(countOnly, added("$events.complianceScreened", "1")).verdict()).isEqualTo(Verdict.ADDITIVE);
        // a key pinned once for every step (serviceValues) accepts the leaf only on a step whose entry names the event
        DifferenceContext disburse = new DifferenceContext("LN-06", Set.of(), "loan.disburse", "disburse");
        assertThat(c.classify(disburse, added("$events.creditReserved[0].key", "\"C-1\"")).ruleId()).isEqualTo("T-TWO-EVENTS");
        assertThat(c.classify(disburse, added("$events.creditReleased[0].key", "\"C-1\"")).verdict())
                .as("the release is not accepted on disburse, so neither is its key").isEqualTo(Verdict.REGRESSION);
        assertThat(c.classify(disburse, added("$events.creditReleased", "1")).verdict()).isEqualTo(Verdict.ADDITIVE);
    }

    // ---------------------------------------------------------------------------------------------------- r1
    /** D08's one Rejected was accepted for any file; it is now the scenario's own file (the captured fileId). */
    @Test
    void r1_theOneRejectedIsAcceptedOnlyForTheScenariosOwnFile() {
        ScenarioResult other = d08(1, "F-OTHER");
        ScenarioResult own = d08(1, "F-1");

        assertThat(other.steps().stream().flatMap(s -> lines(s).stream()))
                .contains("$events.bulkFileRejected[0].key=\"F-OTHER\" REGRESSION null");
        assertThat(other.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(own.steps().stream().flatMap(s -> lines(s).stream()))
                .contains("$events.bulkFileRejected[0].key=\"${fileId}\" INTENTIONAL INT-EV-BULK-FILE-REJECTED");
        assertThat(own.verdict()).as(own.note() + " " + own.steps()).isEqualTo(Verdict.INTENTIONAL);
    }

    private static ScenarioResult d08(int rejectedWrites, String rejectedFile) {
        FakeEventSource sEvents = new FakeEventSource("outbox");
        int[] polls = {0};
        String accepted = "{\"Data\":{\"FilePaymentId\":\"%s\",\"Status\":\"Pending\"}}";
        FakeTarget monolith = new FakeTarget("monolith")
                .on("bulk.file.upload", 202, accepted.formatted("F-M"))
                .on("bulk.file.status", 200, "{\"Data\":{\"Status\":\"Rejected\"}}")
                .on("bulk.file.report", 200, "{\"Data\":{\"Status\":\"Rejected\"}}");
        FakeTarget services = new FakeTarget("services")
                .on("bulk.file.upload", c -> {
                    sEvents.record("outbox", "Payments.BulkFile.Accepted.v1", "BulkFile", "F-1", "{\"aggregateId\":\"F-1\"}");
                    return Exchange.of(202, FakeTarget.json(accepted.formatted("F-1")));
                })
                .on("bulk.file.status", c -> {
                    if (polls[0]++ < rejectedWrites) {
                        sEvents.record("outbox", "Payments.BulkFile.Rejected.v1", "BulkFile", rejectedFile,
                                "{\"aggregateId\":\"" + rejectedFile + "\"}");
                    }
                    return Exchange.of(200, FakeTarget.json("{\"Data\":{\"Status\":\"Rejected\"}}"));
                })
                .on("bulk.file.report", 200, "{\"Data\":{\"Status\":\"Rejected\"}}");
        Scenario full = shipped("bulkpayments", "LP-09-D08");
        Scenario fromUpload = full.withSteps(full.steps().stream().filter(s -> !s.operation().startsWith("of.consent")
                && !s.operation().startsWith("bulk.psu")).toList());
        assertThat(fromUpload.steps()).extracting(Step::id).containsExactly("upload", "first-poll", "second-poll", "report");
        return runner(Map.of("bulkConsentId", "C-1"))
                .withEvents(CATALOG.events(), FakeEventSource.unavailable("oracle recorder off"), sEvents, 0L)
                .run(fromUpload, monolith, services);
    }

    // ---------------------------------------------------------------------------------------------------- r2
    /**
     * The next window started at a fresh watermark taken after the previous window's settled read, so an event
     * committed between the two was in no window while the facet said COMPARED. The next window now starts where
     * the settled read ended.
     */
    @Test
    void r2_anEventCommittedAfterTheSettledReadLandsInTheNextWindow() {
        FakeEventSource inner = new FakeEventSource("outbox");
        int[] reads = {0};
        EventSource racing = new EventSource() {
            @Override
            public Watermark watermark() {
                return inner.watermark();
            }

            @Override
            public List<RecordedEvent> since(Watermark mark) {
                List<RecordedEvent> answer = inner.since(mark);
                if (++reads[0] == 1) {
                    // the processor commits right after the first step's settled read (settleMs 0: one read per window)
                    inner.record("outbox", "Payments.BulkFile.Rejected.v1", "BulkFile", "F-1", "{\"aggregateId\":\"F-1\"}");
                    inner.record("outbox", "Payments.BulkFile.Rejected.v1", "BulkFile", "F-1", "{\"aggregateId\":\"F-1\"}");
                }
                return answer;
            }
        };
        FakeTarget monolith = new FakeTarget("monolith").on("bulk.file.status", 200, "{\"status\":\"PROCESSING\"}");
        FakeTarget services = new FakeTarget("services").on("bulk.file.status", 200, "{\"status\":\"PROCESSING\"}");
        Step p1 = new Step("first-poll", "bulk.file.status", "of_tpp_client", Map.of(), null, Map.of(),
                CompareMode.STATUS_AND_BODY, List.of(), null);
        Step p2 = new Step("second-poll", "bulk.file.status", "of_tpp_client", Map.of(), null, Map.of(),
                CompareMode.STATUS_AND_BODY, List.of(), null);
        ScenarioResult r = new ScenarioRunner(CATALOG.classifier(), List.of(), List.of(), List.of(), Map.of())
                .withPause(ms -> { })
                .withEvents(CATALOG.events(), FakeEventSource.unavailable("off"), racing, 0L)
                .run(new Scenario("LP-09-S01", "bulkpayments", "poll", Set.of(), List.of(p1, p2), "LP-09"), monolith, services);

        assertThat(r.steps().stream().flatMap(s -> s.differences().stream()))
                .extracting(c -> c.difference().path() + "=" + c.difference().serviceValue())
                .as(r.steps().toString()).contains("$events.bulkFileRejected=2");
        assertThat(r.steps()).filteredOn(s -> s.stepId().equals("second-poll")).singleElement()
                .satisfies(s -> assertThat(s.differences()).isNotEmpty());
        assertThat(r.verdict().failsGate()).isTrue();
        assertThat(r.coverage().events().status()).isEqualTo(Coverage.Status.COMPARED);
    }

    // ---------------------------------------------------------------------------------------------------- r3
    /** The count-path exception is for service-only events: a VALUE rule pinning an event count holds the paired fields as before. */
    @Test
    void r3_aValueRulePinningAnEventCountDoesNotAcceptPairedFieldDifferences(@TempDir Path dir) throws Exception {
        Path yaml = dir.resolve("r.yaml");
        Files.writeString(yaml, """
                differences:
                  - id: T-VALUE-COUNT
                    description: probe
                    owner: probe
                    decision: probe
                    approval: {state: proposed}
                    match:
                      scenarios: ["LN-06"]
                      kinds: ["VALUE"]
                      paths: ["$events.loanCreated"]
                      serviceValues: {"$events.loanCreated": ["2"]}
                """);
        DifferenceClassifier c = DifferenceClassifier.load(yaml);
        DifferenceContext create = new DifferenceContext("LN-06", Set.of(), "loan.create", "create");
        assertThat(c.classify(create, new Difference("$events.loanCreated", DifferenceKind.VALUE, "1", "2")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(c.classify(create, new Difference("$events.loanCreated[0].principal", DifferenceKind.VALUE, "10000.00", "1.00")).verdict())
                .isEqualTo(Verdict.REGRESSION);
    }

    // ---------------------------------------------------------------------------------------------------- r4
    /** A default dispatch ran the payments and openfinance lanes, which are red by design until the open-finance oracle runs there. */
    @Test
    void r4_theEphemeralWorkflowDispatchesTheLendingLaneByDefault() throws Exception {
        Path workflow = Path.of("../../.github/workflows/parity-ephemeral.yml");
        String text = Files.readString(workflow);
        assertThat(text).contains("default: '[\"lending\"]'");
        assertThat(text).doesNotContain("default: '[\"lending\",\"payments\",\"openfinance\"]'");
        assertThat(text).containsIgnoringCase("open-finance oracle");
    }

    // ---------------------------------------------------------------------------------------------------- r5
    /** The self-parity run (no expectations, the monolith's ignores on both sides) is a test fixture, not harness API. */
    @Test
    void r5_selfParityIsNotPartOfTheHarnessApi() throws Exception {
        assertThat(Modifier.isPublic(ParityRun.class.getDeclaredMethod("selfParity").getModifiers()))
                .as("ParityRun.selfParity is package-private").isFalse();
        assertThat(Modifier.isPublic(ScenarioRunner.class.getDeclaredMethod("withoutUniformChecks").getModifiers()))
                .as("ScenarioRunner.withoutUniformChecks is package-private").isFalse();
        Class<?> fixture = Class.forName("com.bank.parity.run.SelfParity");
        assertThat(Modifier.isPublic(fixture.getDeclaredMethod("of", ParityRun.class).getModifiers())).isTrue();
    }

    private static String opOf(String scenarioId, String stepId) {
        for (Scenario s : ScenarioCatalog.load(CATALOG_DIR.resolve("scenarios"))) {
            if (s.id().equals(scenarioId)) {
                return s.steps().stream().filter(x -> x.id().equals(stepId)).map(Step::operation).findFirst().orElse(null);
            }
        }
        return null;
    }
}
