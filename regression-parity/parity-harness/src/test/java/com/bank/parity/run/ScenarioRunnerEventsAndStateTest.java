package com.bank.parity.run;

import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.compare.CompareMode;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.events.EventMapping;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.Step;
import com.bank.parity.state.ReadBackTable;
import com.bank.parity.target.Exchange;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Sections 2.3, 3 and 4: event windows per step, read-back per side, and the coverage each scenario reports. */
class ScenarioRunnerEventsAndStateTest {

    private static final EventMapping MAPPING = EventMapping.load(Path.of("src/test/resources/events-fixture/events.yaml"));

    private static final String MONOLITH_DISBURSED = "{\"loanId\":{\"value\":\"%s\"},\"customerId\":{\"value\":\"CUST-1\"},"
            + "\"principalAmount\":{\"amount\":10000.00,\"currency\":\"USD\"},\"disbursementDate\":\"2026-10-17\"}";
    private static final String SERVICE_DISBURSED = "{\"aggregateId\":\"%s\",\"data\":{\"customerId\":\"CUST-1\","
            + "\"principalAmount\":{\"amount\":\"%s\",\"currency\":\"USD\"},\"disbursementDate\":\"2026-10-17\"}}";

    private static Step step(String id, String operation, List<String> expectEvents) {
        return new Step(id, operation, "banker", Map.of(), null, Map.of("loanId", "$.loanId"),
                CompareMode.STATUS_AND_BODY, List.of(), null, null, null, null, 0L, null, expectEvents);
    }

    private static Scenario scenario(String context, Step... steps) {
        return new Scenario("LN-06", context, "disburse", Set.of(), List.of(steps));
    }

    private final AtomicInteger pauses = new AtomicInteger();
    private final DifferenceClassifier classifier = new DifferenceClassifier(List.of(new IntentionalDifference(
            "INT-EV-RISK-ASSESSED", "once",
            new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-06"), List.of(),
                    Set.of(DifferenceKind.ADDED_IN_SERVICE), List.of("$events.riskAssessed"), null, null,
                    Map.of("$events.riskAssessed", List.of("1"))))));

    private ScenarioRunner runner(FakeEventSource monolith, FakeEventSource services) {
        return new ScenarioRunner(classifier, List.of("$.**.createdAt"), List.of(), List.of(), Map.of())
                .withPause(ms -> pauses.incrementAndGet())
                .withEvents(MAPPING, monolith, services, 300L);
    }

    @Test
    void eventsAreComparedPerStepFromEachSidesWatermarkWithKeysAsCapturedIds() {
        FakeEventSource mEvents = new FakeEventSource("oracle")
                .record("registered", "LoanDisbursedEvent", "Loan", "OLD", MONOLITH_DISBURSED.formatted("OLD"));
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.disburse", c -> {
            mEvents.record("registered", "LoanDisbursedEvent", "Loan", "LOAN-M-1", MONOLITH_DISBURSED.formatted("LOAN-M-1"));
            return Exchange.of(200, FakeTarget.json("{\"loanId\":\"LOAN-M-1\",\"status\":\"DISBURSED\"}"));
        });
        FakeTarget services = new FakeTarget("services").on("loan.disburse", c -> {
            sEvents.record("outbox", "Lending.Loan.Disbursed.v1", "Loan", "LOAN-S-9", SERVICE_DISBURSED.formatted("LOAN-S-9", "10000.00"));
            return Exchange.of(200, FakeTarget.json("{\"loanId\":\"LOAN-S-9\",\"status\":\"DISBURSED\"}"));
        });

        ScenarioResult result = runner(mEvents, sEvents).run(scenario("loan", step("disburse", "loan.disburse", List.of())), monolith, services);

        assertThat(result.note()).isNull();
        assertThat(result.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(result.steps().getFirst().differences()).isEmpty();
        assertThat(result.coverage().events().status()).isEqualTo(Coverage.Status.COMPARED);
        assertThat(result.coverage().events().basis()).isEqualTo("registered");
    }

    /**
     * The HTTP comparator never flags a generated id: ignore.yaml masks it (compared for presence) and a captured
     * id compares as ${loanId}. An event key must follow the same rule: on each side it equals the id that side
     * answered at a masked path (or captured), so two sides generating their own ids still MATCH; a key that is
     * neither is a difference at the pair's key.
     */
    @Test
    void anEventKeyEqualToTheIdTheSideAnsweredAtAMaskedPathMatchesWithoutACapture() {
        Step noCapture = new Step("create", "loan.create", "banker", Map.of(), null, Map.of(),
                CompareMode.STATUS_AND_BODY, List.of(), null, null, null, null, 0L, null, List.of());
        FakeEventSource mEvents = new FakeEventSource("oracle");
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.create", c -> {
            mEvents.record("registered", "LoanDisbursedEvent", "Loan", "LOAN-9E272D2F", MONOLITH_DISBURSED.formatted("LOAN-9E272D2F"));
            return Exchange.of(201, FakeTarget.json("{\"loanId\":\"LOAN-9E272D2F\",\"status\":\"CREATED\"}"));
        });
        FakeTarget services = new FakeTarget("services").on("loan.create", c -> {
            sEvents.record("outbox", "Lending.Loan.Disbursed.v1", "Loan", "LOAN-3028275E", SERVICE_DISBURSED.formatted("LOAN-3028275E", "10000.00"));
            return Exchange.of(201, FakeTarget.json("{\"loanId\":\"LOAN-3028275E\",\"status\":\"CREATED\"}"));
        });
        ScenarioRunner masked = new ScenarioRunner(classifier, List.of("$.**.createdAt"), List.of("$.loanId"), List.of(), Map.of())
                .withPause(ms -> pauses.incrementAndGet())
                .withEvents(MAPPING, mEvents, sEvents, 300L);

        ScenarioResult result = masked.run(scenario("loan", noCapture), monolith, services);

        assertThat(result.steps().getFirst().differences()).isEmpty();
        assertThat(result.verdict()).isEqualTo(Verdict.MATCH);

        // a key that is neither the answered id nor a captured one stays a literal difference
        FakeEventSource sOther = new FakeEventSource("outbox");
        FakeTarget otherServices = new FakeTarget("services").on("loan.create", c -> {
            sOther.record("outbox", "Lending.Loan.Disbursed.v1", "Loan", "LOAN-OTHER", SERVICE_DISBURSED.formatted("LOAN-OTHER", "10000.00"));
            return Exchange.of(201, FakeTarget.json("{\"loanId\":\"LOAN-3028275E\",\"status\":\"CREATED\"}"));
        });
        ScenarioResult wrongKey = new ScenarioRunner(classifier, List.of("$.**.createdAt"), List.of("$.loanId"), List.of(), Map.of())
                .withPause(ms -> pauses.incrementAndGet())
                .withEvents(MAPPING, mEvents, sOther, 300L)
                .run(scenario("loan", noCapture), monolith, otherServices);

        assertThat(wrongKey.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(wrongKey.steps().getFirst().differences()).extracting(c -> c.difference().path() + " " + c.difference().kind())
                .containsExactly("$events.loanDisbursed[0].key VALUE");
        assertThat(wrongKey.steps().getFirst().differences().getFirst().difference().serviceValue()).isEqualTo("\"LOAN-OTHER\"");
    }

    /**
     * Review B2: a captured name wins over an {@code answered:<path>} name. Once create captured loanId, a service
     * that answers a later command and emits its event for a different loan (LOAN-S-2 instead of LOAN-S-1) must
     * not pass: the masked HTTP path never shows the wrong id, so the event key is the only check left.
     */
    @Test
    void anEventForTheWrongAggregateIsARegressionOnceTheIdWasCaptured() {
        Step create = new Step("create", "loan.create", "banker", Map.of(), null, Map.of("loanId", "$.loanId"),
                CompareMode.STATUS_AND_BODY, List.of(), null, null, null, null, 0L, null, List.of());
        Step disburse = new Step("disburse", "loan.disburse", "banker", Map.of("loanId", "${loanId}"), null, Map.of(),
                CompareMode.STATUS_AND_BODY, List.of(), null, null, null, null, 0L, null, List.of());
        FakeEventSource mEvents = new FakeEventSource("oracle");
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith")
                .on("loan.create", c -> Exchange.of(201, FakeTarget.json("{\"loanId\":\"LOAN-M-1\"}")))
                .on("loan.disburse", c -> {
                    mEvents.record("registered", "LoanDisbursedEvent", "Loan", "LOAN-M-1", MONOLITH_DISBURSED.formatted("LOAN-M-1"));
                    return Exchange.of(200, FakeTarget.json("{\"loanId\":\"LOAN-M-1\",\"status\":\"DISBURSED\"}"));
                });
        FakeTarget services = new FakeTarget("services")
                .on("loan.create", c -> Exchange.of(201, FakeTarget.json("{\"loanId\":\"LOAN-S-1\"}")))
                .on("loan.disburse", c -> {
                    sEvents.record("outbox", "Lending.Loan.Disbursed.v1", "Loan", "LOAN-S-2", SERVICE_DISBURSED.formatted("LOAN-S-2", "10000.00"));
                    return Exchange.of(200, FakeTarget.json("{\"loanId\":\"LOAN-S-2\",\"status\":\"DISBURSED\"}"));
                });

        ScenarioResult result = new ScenarioRunner(classifier, List.of(), List.of("$.loanId"), List.of(), Map.of())
                .withPause(ms -> pauses.incrementAndGet())
                .withEvents(MAPPING, mEvents, sEvents, 0L)
                .run(new Scenario("LN-X", "loan", "wrong aggregate", Set.of(), List.of(create, disburse)), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(result.steps().get(1).differences()).extracting(c -> c.difference().path() + " " + c.difference().kind())
                .containsExactly("$events.loanDisbursed[0].key VALUE");
        assertThat(result.steps().get(1).differences().getFirst().difference().monolithValue()).isEqualTo("\"${loanId}\"");
    }

    @Test
    void aFieldThatDiffersIsClassifiedOnTheStepAndAServiceOnlyEventNeedsAPinnedRule() {
        FakeEventSource mEvents = new FakeEventSource("oracle");
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.disburse", c -> {
            mEvents.record("registered", "LoanDisbursedEvent", "Loan", "LOAN-M-1", MONOLITH_DISBURSED.formatted("LOAN-M-1"));
            return Exchange.of(200, FakeTarget.json("{\"loanId\":\"LOAN-M-1\"}"));
        });
        FakeTarget services = new FakeTarget("services").on("loan.disburse", c -> {
            sEvents.record("outbox", "Lending.Loan.Disbursed.v1", "Loan", "LOAN-S-9", SERVICE_DISBURSED.formatted("LOAN-S-9", "10000.0000"));
            sEvents.record("outbox", "Risk.RiskAssessment.Assessed.v1", "RiskAssessment", "RA-1", "{\"aggregateId\":\"RA-1\"}");
            return Exchange.of(200, FakeTarget.json("{\"loanId\":\"LOAN-S-9\"}"));
        });

        ScenarioResult result = runner(mEvents, sEvents).run(scenario("loan", step("disburse", "loan.disburse", List.of())), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(result.steps().getFirst().differences()).extracting(c -> c.difference().path() + " " + c.verdict() + " " + c.ruleId())
                .containsExactlyInAnyOrder("$events.loanDisbursed[0].principalAmount REGRESSION null",
                        "$events.riskAssessed INTENTIONAL INT-EV-RISK-ASSESSED");
    }

    @Test
    void aStepWaitsUntilTwoConsecutiveReadsAgreeSoALateEventIsStillCompared() {
        FakeEventSource mEvents = new FakeEventSource("oracle");
        FakeEventSource sEvents = new FakeEventSource("outbox").arriveLate(1);
        FakeTarget monolith = new FakeTarget("monolith").on("loan.disburse", c -> {
            mEvents.record("registered", "LoanDisbursedEvent", "Loan", "LOAN-M-1", MONOLITH_DISBURSED.formatted("LOAN-M-1"));
            return Exchange.of(200, FakeTarget.json("{\"loanId\":\"LOAN-M-1\"}"));
        });
        FakeTarget services = new FakeTarget("services").on("loan.disburse", c -> {
            sEvents.record("outbox", "Lending.Loan.Disbursed.v1", "Loan", "LOAN-S-9", SERVICE_DISBURSED.formatted("LOAN-S-9", "10000.00"));
            return Exchange.of(200, FakeTarget.json("{\"loanId\":\"LOAN-S-9\"}"));
        });

        ScenarioResult result = runner(mEvents, sEvents).run(scenario("loan", step("disburse", "loan.disburse", List.of())), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(pauses.get()).isGreaterThan(0);
        assertThat(sEvents.reads).isGreaterThanOrEqualTo(3);
    }

    @Test
    void theMonolithWindowMustHoldExactlyTheExpectedEventsOrTheCatalogIsWrong() {
        FakeEventSource mEvents = new FakeEventSource("oracle");
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.disburse", c -> {
            mEvents.record("registered", "LoanApprovedEvent", "Loan", "LOAN-M-1", "{}");
            return Exchange.of(200, FakeTarget.json("{\"loanId\":\"LOAN-M-1\"}"));
        });
        FakeTarget services = new FakeTarget("services").on("loan.disburse", 200, "{\"loanId\":\"LOAN-S-9\"}");

        ScenarioResult result = runner(mEvents, sEvents)
                .run(scenario("loan", step("disburse", "loan.disburse", List.of("loanDisbursed"))), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.ORACLE_MISMATCH);
        assertThat(result.note()).contains("disburse: catalog expected events [loanDisbursed]").contains("LoanApprovedEvent");
    }

    @Test
    void eventsAreNotComparedWhenASideIsUnavailableTheContextIsNotListedOrNothingIsConfigured() {
        FakeTarget monolith = new FakeTarget("monolith").on("loan.disburse", 200, "{\"loanId\":\"M\"}");
        FakeTarget services = new FakeTarget("services").on("loan.disburse", 200, "{\"loanId\":\"S\"}");
        Scenario loan = scenario("loan", step("disburse", "loan.disburse", List.of()));

        Coverage.Facet off = runner(new FakeEventSource("oracle"), FakeEventSource.unavailable("no --service-db for svc-cus-profile-kyc"))
                .run(loan, monolith, services).coverage().events();
        Coverage.Facet payment = runner(new FakeEventSource("oracle"), new FakeEventSource("outbox"))
                .run(scenario("payment", step("disburse", "loan.disburse", List.of())), monolith, services).coverage().events();
        Coverage.Facet none = new ScenarioRunner(classifier, List.of(), Map.of()).run(loan, monolith, services).coverage().events();

        assertThat(off.status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(off.reason()).isEqualTo("no --service-db for svc-cus-profile-kyc");
        assertThat(payment.status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(payment.reason()).contains("payment").contains("compareIn");
        assertThat(none.status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(none.reason()).contains("no event source");
    }

    @Test
    void aMonolithSilentRowIsComparedWithThatBasisStated() {
        FakeEventSource mEvents = new FakeEventSource("oracle");
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith").on("risk.assess", 201, "{\"decision\":\"ALLOW\"}");
        FakeTarget services = new FakeTarget("services").on("risk.assess", c -> {
            sEvents.record("outbox", "Risk.RiskAssessment.Assessed.v1", "RiskAssessment", "RA-1", "{\"aggregateId\":\"RA-1\"}");
            return Exchange.of(201, FakeTarget.json("{\"decision\":\"ALLOW\"}"));
        });
        Step assess = new Step("assess", "risk.assess", "svc_payment", Map.of(), null, Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);

        ScenarioResult result = runner(mEvents, sEvents).run(scenario("risk", assess), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(result.coverage().events().status()).isEqualTo(Coverage.Status.COMPARED);
        assertThat(result.coverage().events().basis()).isEqualTo("monolith emits none");
    }

    /** Review m10: a scenario that stopped early (a step errored or could not run) did not compare the rest. */
    @Test
    void aScenarioThatStoppedEarlyReportsEventsNotCompared() {
        FakeEventSource mEvents = new FakeEventSource("oracle");
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.create", 201, "{\"loanId\":\"M-1\"}")
                .on("loan.disburse", 200, "{\"loanId\":\"M-1\"}");
        FakeTarget services = new FakeTarget("services").on("loan.create", 201, "{\"loanId\":\"S-1\"}")
                .on("loan.disburse", c -> Exchange.transportError("connection refused"));
        Scenario twoSteps = scenario("loan", step("create", "loan.create", List.of()), step("disburse", "loan.disburse", List.of()));

        ScenarioResult result = runner(mEvents, sEvents).run(twoSteps, monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.ERROR);
        assertThat(result.coverage().events().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(result.coverage().events().reason()).contains("disburse").contains("stopped");
    }

    // ---- stored state: read-back per side (section 3)

    private static final ReadBackTable READ_BACK = ReadBackTable.of(Map.of(
            "loan.create", new ReadBackTable.ReadBack("loan.get", "banker", Map.of()),
            "risk.assess", new ReadBackTable.ReadBack("risk.get", "svc_payment", Map.of("transactionId", "$.transactionId"))));

    private ScenarioRunner stateRunner() {
        return new ScenarioRunner(classifier, List.of("$.**.createdAt"), List.of("$.loanId"), List.of(), Map.of())
                .withReadBack(READ_BACK);
    }

    private static Step create() {
        return new Step("create", "loan.create", "banker", Map.of(), FakeTarget.json("{\"amount\":1000}"),
                Map.of("loanId", "$.loanId"), CompareMode.STATUS_AND_BODY, List.of(), null);
    }

    private static FakeTarget side(String name, String createStatus, String readStatus) {
        return new FakeTarget(name)
                .on("loan.create", 201, "{\"loanId\":\"" + name + "-1\",\"status\":\"" + createStatus + "\",\"amount\":1000.00,\"createdAt\":\"t\"}")
                .on("loan.get", c -> Exchange.of(200, FakeTarget.json("{\"loanId\":\"" + c.pathParams().get("loanId")
                        + "\",\"status\":\"" + readStatus + "\",\"amount\":1000.00,\"extra\":true}")));
    }

    // ---- a refused side emits nothing: the status rule explains the silence (live run 2026-10-17, LN-19, LN-18, PM-15...)

    private static final String STATUS_RULE = "INT-STATUS-RULE";
    private final DifferenceClassifier withStatusRules = new DifferenceClassifier(List.of(
            new IntentionalDifference(STATUS_RULE, "the service validates, the monolith does not",
                    new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-06"), List.of(),
                            Set.of(DifferenceKind.STATUS), List.of(), "201", "400", Map.of())),
            new IntentionalDifference("INT-STATUS-RULE-500", "the monolith fails where the service answers",
                    new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-06"), List.of(),
                            Set.of(DifferenceKind.STATUS), List.of(), "500", "201", Map.of()))));

    private ScenarioResult refusalRun(int mStatus, boolean mEmits, int sStatus, boolean sEmits, boolean sEmitsExtra,
                                      DifferenceClassifier registry) {
        return refusalRun(mStatus, mEmits, sStatus, e -> {
            if (sEmits) {
                e.record("outbox", "Lending.Loan.Disbursed.v1", "Loan", "LOAN-S-1", SERVICE_DISBURSED.formatted("LOAN-S-1", "10000.00"));
            }
            if (sEmitsExtra) {
                e.record("outbox", "Risk.RiskAssessment.Assessed.v1", "RiskAssessment", "RA-1", "{\"aggregateId\":\"RA-1\"}");
            }
        }, registry);
    }

    private ScenarioResult refusalRun(int mStatus, boolean mEmits, int sStatus, java.util.function.Consumer<FakeEventSource> sEmit,
                                      DifferenceClassifier registry) {
        FakeEventSource mEvents = new FakeEventSource("oracle");
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.create", c -> {
            if (mEmits) {
                mEvents.record("registered", "LoanDisbursedEvent", "Loan", "LOAN-M-1", MONOLITH_DISBURSED.formatted("LOAN-M-1"));
            }
            return Exchange.of(mStatus, FakeTarget.json("{\"loanId\":\"LOAN-M-1\"}"));
        });
        FakeTarget services = new FakeTarget("services").on("loan.create", c -> {
            sEmit.accept(sEvents);
            return Exchange.of(sStatus, FakeTarget.json("{\"loanId\":\"LOAN-S-1\"}"));
        });
        Step create = new Step("create", "loan.create", "banker", Map.of(), null, Map.of(), CompareMode.STATUS_ONLY, List.of(), null);
        return new ScenarioRunner(registry, List.of(), List.of("$.loanId"), List.of(), Map.of())
                .withPause(ms -> pauses.incrementAndGet()).withEvents(MAPPING, mEvents, sEvents, 0L)
                .run(scenario("loan", create), monolith, services);
    }

    /**
     * Only the refusing service's silence is explained by its status rule. When the monolith refused and the
     * service accepted, what the service emitted is the service's own behaviour (re-check N1): it stays ADDITIVE
     * until a count-pinned event rule accepts it, as INT-EV-RISK-ASSESSED does.
     */
    @Test
    void aRefusingServicesSilenceIsAcceptedUnderItsStatusRuleButAnAcceptingServicesEventsAreNot() {
        ScenarioResult serviceRefused = refusalRun(201, true, 400, false, false, withStatusRules);
        ScenarioResult monolithRefused = refusalRun(500, false, 201, true, false, withStatusRules);

        assertThat(serviceRefused.verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(serviceRefused.steps().getFirst().differences())
                .extracting(c -> c.difference().path() + " " + c.difference().kind() + " " + c.verdict() + " " + c.ruleId())
                .containsExactlyInAnyOrder("status STATUS INTENTIONAL " + STATUS_RULE,
                        "$events.loanDisbursed MISSING_IN_SERVICE INTENTIONAL " + STATUS_RULE);
        assertThat(monolithRefused.verdict()).isEqualTo(Verdict.ADDITIVE);
        assertThat(monolithRefused.steps().getFirst().differences())
                .extracting(c -> c.difference().path() + " " + c.difference().kind() + " " + c.verdict() + " " + c.ruleId())
                .containsExactlyInAnyOrder("status STATUS INTENTIONAL INT-STATUS-RULE-500",
                        "$events.loanDisbursed ADDED_IN_SERVICE ADDITIVE null");
    }

    /** The reviewer's probe (re-check N1): the accepting service emits twice, once for another loan with 1.00. */
    @Test
    void anAcceptingServicesDoubleEmissionIsNeverExplainedByTheMonolithsRefusalAndACountPinSeesIt() {
        java.util.function.Consumer<FakeEventSource> twice = e -> {
            e.record("outbox", "Lending.Loan.Disbursed.v1", "Loan", "LOAN-S-1", SERVICE_DISBURSED.formatted("LOAN-S-1", "10000.00"));
            e.record("outbox", "Lending.Loan.Disbursed.v1", "Loan", "LOAN-OTHER", SERVICE_DISBURSED.formatted("LOAN-OTHER", "1.00"));
        };
        DifferenceClassifier statusAndCountPin = new DifferenceClassifier(List.of(
                new IntentionalDifference("INT-STATUS-RULE-500", "the monolith fails where the service answers",
                        new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-06"), List.of(),
                                Set.of(DifferenceKind.STATUS), List.of(), "500", "201", Map.of())),
                new IntentionalDifference("INT-EV-ONCE", "exactly one disbursed",
                        new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-06"), List.of(),
                                Set.of(DifferenceKind.ADDED_IN_SERVICE), List.of("$events.loanDisbursed"), null, null,
                                Map.of("$events.loanDisbursed", List.of("1"))))));

        ScenarioResult doubleUnderStatusRule = refusalRun(500, false, 201, twice, withStatusRules);
        ScenarioResult doubleUnderCountPin = refusalRun(500, false, 201, twice, statusAndCountPin);
        ScenarioResult onceUnderCountPin = refusalRun(500, false, 201, e -> e.record("outbox", "Lending.Loan.Disbursed.v1",
                "Loan", "LOAN-S-1", SERVICE_DISBURSED.formatted("LOAN-S-1", "10000.00")), statusAndCountPin);

        assertThat(doubleUnderStatusRule.verdict()).isEqualTo(Verdict.ADDITIVE);
        assertThat(doubleUnderStatusRule.steps().getFirst().differences()).filteredOn(c -> c.difference().path().equals("$events.loanDisbursed"))
                .singleElement().satisfies(c -> {
                    assertThat(c.difference().serviceValue()).isEqualTo("2");
                    assertThat(c.verdict()).isEqualTo(Verdict.ADDITIVE);
                });
        assertThat(doubleUnderCountPin.verdict()).isEqualTo(Verdict.ADDITIVE);
        assertThat(onceUnderCountPin.verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(onceUnderCountPin.steps().getFirst().differences()).filteredOn(c -> c.difference().path().equals("$events.loanDisbursed"))
                .singleElement().satisfies(c -> assertThat(c.ruleId()).isEqualTo("INT-EV-ONCE"));
    }

    @Test
    void onlyTheRefusingSidesSilenceIsExplainedNeverAnExtraEventNorAnUnruledRefusal() {
        // the refusing service also emitted something: that extra event is still its own difference
        ScenarioResult extra = refusalRun(201, true, 400, false, true, withStatusRules);
        // a silence on the side that answered 2xx is not explained by the refusal
        ScenarioResult answeringSideSilent = refusalRun(201, false, 400, true, false, withStatusRules);
        // no rule for the status: the silence stays a regression
        ScenarioResult unruled = refusalRun(201, true, 400, false, false, classifier);
        // both refused: no refusing side explains anything
        ScenarioResult bothRefused = refusalRun(500, false, 422, true, false, new DifferenceClassifier(List.of(
                new IntentionalDifference("INT-BOTH", "both refuse", new IntentionalDifference.Match(List.of(), List.of(),
                        List.of("LN-06"), List.of(), Set.of(DifferenceKind.STATUS), List.of(), "500", "422", Map.of())))));

        assertThat(extra.verdict()).isEqualTo(Verdict.ADDITIVE);
        assertThat(extra.steps().getFirst().differences()).filteredOn(c -> c.difference().path().equals("$events.riskAssessed"))
                .singleElement().satisfies(c -> assertThat(c.verdict()).isEqualTo(Verdict.ADDITIVE));
        assertThat(answeringSideSilent.verdict()).isEqualTo(Verdict.ADDITIVE);
        assertThat(unruled.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(bothRefused.verdict()).isEqualTo(Verdict.ADDITIVE);
    }

    // ---- an idempotent replay (sameAs) answers its original's position; its read-back shows the current one

    /**
     * A credit side scripted per reserve call: {@code stored[i]} is the position after call i (what customer.get
     * shows from then on), {@code answered[i]} what the call answers. An idempotent replay answers its original's
     * position and leaves the stored one alone; the monolith applies it again.
     */
    private static FakeTarget creditSide(String name, int[] stored, int[] answered) {
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger position = new java.util.concurrent.atomic.AtomicInteger();
        return new FakeTarget(name)
                .on("customer.reserveCredit", c -> {
                    int i = calls.getAndIncrement();
                    position.set(stored[i]);
                    return Exchange.of(200, com.bank.parity.json.ExactJson.parse("{\"customerId\":\"C-1\",\"usedCredit\":" + answered[i] + ".00}"));
                })
                .on("customer.get", c -> Exchange.of(200, com.bank.parity.json.ExactJson.parse("{\"customerId\":\"C-1\",\"usedCredit\":" + position.get() + ".00}")));
    }

    private static Scenario replayScenario() {
        Step reserve = new Step("reserve", "customer.reserveCredit", "banker", Map.of("customerId", "C-1"), null, Map.of(),
                CompareMode.STATUS_AND_BODY, List.of(), null);
        Step other = new Step("reserve-other", "customer.reserveCredit", "banker", Map.of("customerId", "C-1"), null, Map.of(),
                CompareMode.STATUS_AND_BODY, List.of(), null);
        // STATUS_ONLY: the cross-side body of a replay (monolith re-applies, the service answers its original) is a
        // catalog matter (INT-CUS-CREDIT-REPLAY-POSITION); this test is about the read-back after the replay
        Step replay = new Step("replay-reserve", "customer.reserveCredit", "banker", Map.of("customerId", "C-1"), null, Map.of(),
                CompareMode.STATUS_ONLY, List.of(), null, null, null, null, 0L, "reserve");
        return new Scenario("CU-14", "customer", "replay", Set.of(), List.of(reserve, other, replay));
    }

    private ScenarioRunner replayRunner() {
        return new ScenarioRunner(classifier, List.of(), List.of(), List.of(), Map.of()).withoutUniformChecks()
                .withReadBack(ReadBackTable.of(Map.of("customer.reserveCredit", new ReadBackTable.ReadBack("customer.get", "banker", Map.of()))));
    }

    @Test
    void aReplaysReadBackPassesWhenTheStateIsUnchangedSinceTheLastReadBackAndFailsWhenItMoved() {
        // the monolith applies the replay again: 4000, 6000, 10000, answered and stored alike
        int[] monolithStored = {4000, 6000, 10000};
        // the idempotent service answers the original position (4000) on the replay and stays at 6000
        ScenarioResult unchanged = replayRunner().run(replayScenario(),
                creditSide("monolith", monolithStored, monolithStored), creditSide("services", new int[]{4000, 6000, 6000}, new int[]{4000, 6000, 4000}));

        assertThat(unchanged.steps()).extracting(StepResult::stepId)
                .containsExactly("reserve", "reserve~state", "reserve-other", "reserve-other~state", "replay-reserve", "replay-reserve~state");
        assertThat(unchanged.steps().get(5).differences()).as("replay read-back: unchanged since reserve-other~state").isEmpty();
        assertThat(unchanged.verdict()).isNotIn(Verdict.REGRESSION, Verdict.ORACLE_MISMATCH, Verdict.ERROR);
        assertThat(unchanged.coverage().state().status()).isEqualTo(Coverage.Status.COMPARED);

        // a service whose stored position moved on the replay (6000 -> 9000) while it answered the original: not persisted
        ScenarioResult drift = replayRunner().run(replayScenario(),
                creditSide("monolith", monolithStored, monolithStored), creditSide("services", new int[]{4000, 6000, 9000}, new int[]{4000, 6000, 4000}));

        assertThat(drift.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(drift.steps().get(5).differences()).singleElement().satisfies(c -> {
            assertThat(c.difference().path()).isEqualTo("$state.usedCredit");
            assertThat(c.difference().kind()).isEqualTo(DifferenceKind.STATE_NOT_PERSISTED);
            assertThat(c.difference().monolithValue()).isEqualTo("4000.00");
            assertThat(c.difference().serviceValue()).isEqualTo("9000.00");
        });
    }

    @Test
    void afterA2xxCommandEachSideIsReadBackAndComparedWithItsOwnAnswerOnSharedPaths() {
        FakeTarget monolith = side("M", "CREATED", "CREATED");
        FakeTarget services = side("S", "CREATED", "APPROVED");

        ScenarioResult result = stateRunner().run(scenario("loan", create()), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(result.steps()).extracting(StepResult::stepId).containsExactly("create", "create~state");
        StepResult state = result.steps().get(1);
        assertThat(state.operation()).isEqualTo("loan.get");
        assertThat(state.monolithStatus()).isEqualTo(200);
        assertThat(state.differences()).singleElement().satisfies(c -> {
            assertThat(c.difference().path()).isEqualTo("$state.status");
            assertThat(c.difference().kind()).isEqualTo(DifferenceKind.STATE_NOT_PERSISTED);
            assertThat(c.difference().monolithValue()).isEqualTo("\"CREATED\"");
            assertThat(c.difference().serviceValue()).isEqualTo("\"APPROVED\"");
            assertThat(c.verdict()).isEqualTo(Verdict.REGRESSION);
        });
        assertThat(services.calls.get(1).pathParams()).containsEntry("loanId", "S-1");
        assertThat(monolith.calls.get(1).pathParams()).containsEntry("loanId", "M-1");
        assertThat(result.coverage().state().status()).isEqualTo(Coverage.Status.COMPARED);
    }

    @Test
    void aMonolithReadBackMismatchIsAnOracleMismatchAndAgreementIsAMatch() {
        assertThat(stateRunner().run(scenario("loan", create()), side("M", "CREATED", "DISBURSED"), side("S", "CREATED", "CREATED")).verdict())
                .isEqualTo(Verdict.ORACLE_MISMATCH);
        ScenarioResult agreed = stateRunner().run(scenario("loan", create()), side("M", "CREATED", "CREATED"), side("S", "CREATED", "CREATED"));
        assertThat(agreed.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(agreed.steps()).hasSize(2);
        assertThat(agreed.steps().get(1).differences()).isEmpty();
    }

    @Test
    void aRefusedCommandHasNoReadBackAndAReadOnlyScenarioIsNotApplicable() {
        FakeTarget monolith = new FakeTarget("monolith").on("loan.create", 500, "{}").on("loan.get", 200, "{}");
        FakeTarget services = new FakeTarget("services").on("loan.create", 500, "{}").on("loan.get", 200, "{}");
        Step refused = new Step("create", "loan.create", "banker", Map.of(), null, Map.of(), CompareMode.STATUS_ONLY, List.of(), null);
        Step get = new Step("get", "loan.get", "banker", Map.of("loanId", "L"), null, Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);

        ScenarioResult refusedRun = stateRunner().run(scenario("loan", refused), monolith, services);
        ScenarioResult readOnly = stateRunner().run(scenario("loan", get), monolith, services);
        ScenarioResult noTable = new ScenarioRunner(classifier, List.of(), Map.of()).run(scenario("loan", get), monolith, services);

        assertThat(refusedRun.steps()).extracting(StepResult::stepId).containsExactly("create");
        assertThat(refusedRun.coverage().state().status()).isEqualTo(Coverage.Status.NOT_APPLICABLE);
        assertThat(refusedRun.coverage().state().reason()).contains("refused");
        assertThat(readOnly.coverage().state().status()).isEqualTo(Coverage.Status.NOT_APPLICABLE);
        assertThat(readOnly.coverage().state().reason()).contains("read-only");
        assertThat(noTable.coverage().state().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(noTable.coverage().state().reason()).contains("state.yaml");
    }

    /**
     * Review M1: a money-moving operation the read-back table does not know is NOT_COMPARED, named; "not
     * applicable" is only for a scenario that issues no write at all.
     */
    @Test
    void aWriteWithoutAReadBackIsNotComparedAndNamesTheOperation() {
        ReadBackTable partial = ReadBackTable.of(
                Map.of("loan.create", new ReadBackTable.ReadBack("loan.get", "banker", Map.of())),
                Set.of("loan.create", "journal.post", "account.close"));
        FakeTarget monolith = side("M", "CREATED", "CREATED").on("journal.post", 201, "{\"journalEntryId\":\"J-M\"}")
                .on("account.close", 200, "{}");
        FakeTarget services = side("S", "CREATED", "CREATED").on("journal.post", 201, "{\"journalEntryId\":\"J-S\"}")
                .on("account.close", 200, "{}");
        Step post = new Step("credit", "journal.post", "svc_payment", Map.of(), null, Map.of(), CompareMode.STATUS_ONLY, List.of(), null);
        Step close = new Step("close", "account.close", "banker", Map.of(), null, Map.of(), CompareMode.STATUS_ONLY, List.of(), null);
        ScenarioRunner runner = new ScenarioRunner(classifier, List.of(), List.of("$.loanId"), List.of(), Map.of()).withReadBack(partial);

        ScenarioResult mixed = runner.run(scenario("loan", create(), post, close, post), monolith, services);

        assertThat(mixed.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(mixed.steps()).extracting(StepResult::stepId).containsExactly("create", "create~state", "credit", "close", "credit");
        assertThat(mixed.coverage().state().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(mixed.coverage().state().reason()).isEqualTo("no read-back for journal.post, account.close");
    }

    /** Review m4: a read-back whose body shares no path with the command's answer compared nothing. */
    @Test
    void aReadBackSharingNoPathWithTheCommandResponseIsNotCompared() {
        FakeTarget monolith = new FakeTarget("monolith").on("loan.create", 201, "{\"loanId\":\"M-1\",\"accepted\":true}")
                .on("loan.get", 200, "{\"loanId\":\"M-1\",\"status\":\"CREATED\"}");
        FakeTarget services = new FakeTarget("services").on("loan.create", 201, "{\"loanId\":\"S-1\",\"accepted\":true}")
                .on("loan.get", 200, "{\"status\":\"CREATED\"}");

        ScenarioResult result = stateRunner().run(scenario("loan", create()), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(result.steps()).extracting(StepResult::stepId).containsExactly("create");
        assertThat(result.coverage().state().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(result.coverage().state().reason()).contains("services").contains("shares no path").contains("loan.get");
    }

    /**
     * Re-check N2: when only one side accepted a write (a status rule explains the other's refusal), the accepting
     * side is still read back and compared with its own answer; "not applicable" is only for writes both refused.
     */
    @Test
    void aWriteOnlyOneSideAcceptedIsReadBackOnTheAcceptingSide() {
        DifferenceClassifier rules = new DifferenceClassifier(List.of(new IntentionalDifference("INT-403-200", "service token",
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-06"), List.of(),
                        Set.of(DifferenceKind.STATUS), List.of(), "403", "200", Map.of()))));
        // bodies parsed as a target parses them (ExactJson): the money keeps its scale
        java.util.function.Function<String, Exchange> credit = used -> Exchange.of(200,
                com.bank.parity.json.ExactJson.parse("{\"customerId\":\"C-1\",\"usedCredit\":" + used + "}"));
        FakeTarget monolith = new FakeTarget("monolith").on("customer.reserveCredit", 403, "{}")
                .on("customer.get", c -> credit.apply("0.00"));
        FakeTarget drifting = new FakeTarget("services").on("customer.reserveCredit", c -> credit.apply("4000.00"))
                .on("customer.get", c -> credit.apply("9000.00"));
        FakeTarget persisted = new FakeTarget("services").on("customer.reserveCredit", c -> credit.apply("4000.00"))
                .on("customer.get", c -> credit.apply("4000.00"));
        FakeTarget refusing = new FakeTarget("services").on("customer.reserveCredit", 403, "{}").on("customer.get", 200, "{}");
        Step reserve = new Step("reserve", "customer.reserveCredit", "svc_loan", Map.of("customerId", "C-1"), null, Map.of(),
                CompareMode.STATUS_ONLY, List.of(), null);
        ScenarioRunner runner = new ScenarioRunner(rules, List.of(), List.of(), List.of(), Map.of()).withoutUniformChecks()
                .withReadBack(ReadBackTable.of(Map.of("customer.reserveCredit", new ReadBackTable.ReadBack("customer.get", "banker", Map.of()))));

        ScenarioResult drift = runner.run(scenario("customer", reserve), monolith, drifting);
        ScenarioResult kept = runner.run(scenario("customer", reserve), monolith, persisted);
        ScenarioResult bothRefused = runner.run(scenario("customer", reserve), monolith, refusing);

        assertThat(drift.steps()).extracting(StepResult::stepId).containsExactly("reserve", "reserve~state");
        assertThat(drift.steps().get(1).monolithStatus()).as("the refusing side shows its refusal, nothing was read there").isEqualTo(403);
        assertThat(drift.steps().get(1).differences()).singleElement().satisfies(c -> {
            assertThat(c.difference().path()).isEqualTo("$state.usedCredit");
            assertThat(c.difference().kind()).isEqualTo(DifferenceKind.STATE_NOT_PERSISTED);
            assertThat(c.difference().monolithValue()).isEqualTo("4000.00");
            assertThat(c.difference().serviceValue()).isEqualTo("9000.00");
            assertThat(c.verdict()).isEqualTo(Verdict.REGRESSION);
        });
        assertThat(drift.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(drift.coverage().state().status()).isEqualTo(Coverage.Status.COMPARED);
        assertThat(monolith.calls).as("nothing is read back on the side that refused").extracting(FakeTarget.Call::operation)
                .doesNotContain("customer.get");

        assertThat(kept.verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(kept.steps()).extracting(StepResult::stepId).containsExactly("reserve", "reserve~state");
        assertThat(kept.coverage().state().status()).isEqualTo(Coverage.Status.COMPARED);

        assertThat(bothRefused.steps()).extracting(StepResult::stepId).containsExactly("reserve");
        assertThat(bothRefused.coverage().state().status()).isEqualTo(Coverage.Status.NOT_APPLICABLE);
        assertThat(bothRefused.coverage().state().reason()).contains("refused");
    }

    /** Re-check N4: a masked id or a captured id in common is a lookup key, not a compared value. */
    @Test
    void aReadBackSharingOnlyMaskedOrCapturedIdsWithTheCommandResponseIsNotCompared() {
        FakeTarget monolith = new FakeTarget("monolith").on("loan.create", 201, "{\"loanId\":\"M-1\",\"accepted\":true}")
                .on("loan.get", 200, "{\"loanId\":\"M-1\",\"status\":\"CREATED\"}");
        // the services read shares accepted, an ordinary leaf: compared, and it agrees
        FakeTarget services = new FakeTarget("services").on("loan.create", 201, "{\"loanId\":\"S-1\",\"accepted\":true}")
                .on("loan.get", 200, "{\"loanId\":\"S-1\",\"accepted\":true}");

        // $.loanId masked (stateRunner): the monolith read shares only the masked id
        ScenarioResult masked = stateRunner().run(scenario("loan", create()), monolith, services);
        // nothing masked, but loanId captured by the step: the monolith read shares only the captured id
        ScenarioResult captured = new ScenarioRunner(classifier, List.of(), List.of(), List.of(), Map.of()).withReadBack(READ_BACK)
                .run(scenario("loan", create()), monolith, services);

        for (ScenarioResult result : List.of(masked, captured)) {
            assertThat(result.verdict()).isEqualTo(Verdict.MATCH);
            assertThat(result.steps()).extracting(StepResult::stepId).containsExactly("create");
            assertThat(result.coverage().state().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
            assertThat(result.coverage().state().reason()).contains("monolith").contains("shares no path").doesNotContain("services");
        }
    }

    @Test
    void readBackKeysComeFromTheCommandResponseWhenTheStepCapturesNothing() {
        FakeTarget monolith = new FakeTarget("monolith").on("risk.assess", 201, "{\"transactionId\":\"TX-1\",\"decision\":\"ALLOW\"}")
                .on("risk.get", c -> Exchange.of(200, FakeTarget.json("{\"transactionId\":\"" + c.pathParams().get("transactionId") + "\",\"decision\":\"ALLOW\"}")));
        FakeTarget services = new FakeTarget("services").on("risk.assess", 201, "{\"transactionId\":\"TX-1\",\"decision\":\"ALLOW\"}")
                .on("risk.get", c -> Exchange.of(200, FakeTarget.json("{\"transactionId\":\"" + c.pathParams().get("transactionId") + "\",\"decision\":\"ALLOW\"}")));
        FakeTarget keyless = new FakeTarget("services").on("risk.assess", 201, "{\"decision\":\"ALLOW\"}").on("risk.get", 200, "{}");
        Step assess = new Step("assess", "risk.assess", "svc_payment", Map.of(), null, Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);

        ScenarioResult result = stateRunner().run(scenario("risk", assess), monolith, services);
        ScenarioResult missing = stateRunner().run(scenario("risk", assess), monolith, keyless);

        assertThat(result.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(services.calls.get(1).pathParams()).containsEntry("transactionId", "TX-1");
        assertThat(result.coverage().state().status()).isEqualTo(Coverage.Status.COMPARED);
        assertThat(missing.coverage().state().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(missing.coverage().state().reason()).contains("assess").contains("$.transactionId").contains("services");
    }

    // ---- derived fields of a migrated read (section 1.2)

    @Test
    void aDerivedPathRecordsItsRuleAsUsedAndADifferingDerivedValueIsARegression() {
        Scenario migrated = new Scenario("LN-M01", "loan", "migrated", Set.of("migrated"), List.of(
                new Step("get@L-1", "loan.get", "banker", Map.of("loanId", "L-1"), null, Map.of(), CompareMode.STATUS_AND_BODY, List.of(), 200)),
                "LP-02", null, Map.of("$.status", "INT-LP02-STATUS", "$.rateBasis", "INT-LP02-RATE-BASIS"));
        FakeTarget rows = new FakeTarget("legacy-rows").on("loan.get", 200, "{\"loanId\":\"L-1\",\"status\":\"DISBURSED\",\"rateBasis\":\"FLAT_TOTAL\"}");
        FakeTarget agree = new FakeTarget("services").on("loan.get", 200, "{\"loanId\":\"L-1\",\"status\":\"DISBURSED\",\"rateBasis\":\"FLAT_TOTAL\"}");
        FakeTarget disagree = new FakeTarget("services").on("loan.get", 200, "{\"loanId\":\"L-1\",\"status\":\"ACTIVE\",\"rateBasis\":\"FLAT_TOTAL\"}");
        ScenarioRunner plain = new ScenarioRunner(classifier, List.of(), Map.of());

        ScenarioResult agreed = plain.run(migrated, rows, agree);
        ScenarioResult differed = plain.run(migrated, rows, disagree);

        assertThat(agreed.verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(agreed.steps().getFirst().differences())
                .extracting(c -> c.difference().path() + " " + c.difference().kind() + " " + c.verdict() + " " + c.ruleId() + " " + c.difference().serviceValue())
                .containsExactlyInAnyOrder("$.status DERIVED INTENTIONAL INT-LP02-STATUS \"DISBURSED\"",
                        "$.rateBasis DERIVED INTENTIONAL INT-LP02-RATE-BASIS \"FLAT_TOTAL\"");
        assertThat(differed.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(differed.steps().getFirst().differences())
                .extracting(c -> c.difference().path() + " " + c.difference().kind() + " " + c.verdict())
                .containsExactlyInAnyOrder("$.status VALUE REGRESSION", "$.rateBasis DERIVED INTENTIONAL");
        assertThat(agreed.coverage().state().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
    }
}
