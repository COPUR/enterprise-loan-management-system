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
            "INT-EV-RISK-ASSESSED", "once, for the assessment RA-1",
            new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-06"), List.of(),
                    Set.of(DifferenceKind.ADDED_IN_SERVICE), List.of("$events.riskAssessed", "$events.riskAssessed[*].key"), null, null,
                    Map.of("$events.riskAssessed", List.of("1"), "$events.riskAssessed[*].key", List.of("\"RA-1\""))))));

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
                        "$events.riskAssessed INTENTIONAL INT-EV-RISK-ASSESSED",
                        // the service-only event's key, accepted because the rule pins it (re-check RM1: a count pin alone would not)
                        "$events.riskAssessed[0].key INTENTIONAL INT-EV-RISK-ASSESSED");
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

    /**
     * A context whose monolith emits nothing (events.yaml monolithEmitsNone: the open-finance oracle has no event
     * class) is compared against an empty monolith window whatever the oracle recorder says: a service event there
     * is ADDED_IN_SERVICE (its count ADDITIVE, its leaves REGRESSION) until a rule pins it, and the facet names the basis.
     */
    @Test
    void aMonolithEmitsNoneContextIsComparedAgainstNothingEvenWithTheRecorderOff() {
        EventMapping none = EventMapping.load(Path.of("src/test/resources/events-fixture/monolith-none.yaml"));
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith").on("of.consent.create", 201, "{\"consentId\":\"C-M\"}");
        FakeTarget services = new FakeTarget("services").on("of.consent.create", c -> {
            sEvents.record("outbox", "OpenFinance.Consent.Created.v1", "Consent", "C-S", "{\"aggregateId\":\"C-S\",\"data\":{\"status\":\"PENDING\"}}");
            return Exchange.of(201, FakeTarget.json("{\"consentId\":\"C-S\"}"));
        });
        Step create = new Step("create", "of.consent.create", "of_tpp_psu", Map.of(), null, Map.of("consentId", "$.consentId"),
                CompareMode.STATUS_AND_BODY, List.of(), null);
        ScenarioRunner runner = new ScenarioRunner(classifier, List.of(), List.of(), List.of(), Map.of())
                .withPause(ms -> pauses.incrementAndGet())
                .withEvents(none, FakeEventSource.unavailable("oracle recorder off"), sEvents, 0L);

        ScenarioResult of = runner.run(new Scenario("OF-CON-01", "openfinance", "create", Set.of(), List.of(create)), monolith, services);
        ScenarioResult loan = runner.run(scenario("loan", step("disburse", "loan.disburse", List.of())),
                new FakeTarget("monolith").on("loan.disburse", 200, "{\"loanId\":\"M\"}"),
                new FakeTarget("services").on("loan.disburse", 200, "{\"loanId\":\"S\"}"));

        assertThat(of.coverage().events().status()).isEqualTo(Coverage.Status.COMPARED);
        assertThat(of.coverage().events().basis()).isEqualTo("monolith emits none");
        assertThat(of.verdict()).as("the unpinned leaves are a REGRESSION (re-check RM1)").isEqualTo(Verdict.REGRESSION);
        // the count, then what the service event carries (its key as the captured id), each ADDED_IN_SERVICE
        assertThat(of.steps().getFirst().differences()).extracting(c -> c.difference().path() + " " + c.difference().kind() + " " + c.difference().serviceValue())
                .containsExactly("$events.consentCreated ADDED_IN_SERVICE 1",
                        "$events.consentCreated[0].key ADDED_IN_SERVICE \"${consentId}\"",
                        "$events.consentCreated[0].status ADDED_IN_SERVICE \"PENDING\"");
        assertThat(loan.coverage().events().status()).as("the loan context still needs the recorder").isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(loan.coverage().events().reason()).isEqualTo("oracle recorder off");
    }

    /**
     * Review round 12, B1: where the monolith emits none a service that writes nothing compared equal to nothing. A
     * step's {@code expectServiceEvents} says what the services side must write in its window; any other count is
     * SERVICE_EVENT_EXPECTED, a REGRESSION no rule accepts, and the expected count is shown on the monolith side.
     */
    @Test
    void aStepExpectsWhatTheServicesSideMustWriteWhateverTheMonolithDid() {
        EventMapping none = EventMapping.load(Path.of("src/test/resources/events-fixture/monolith-none.yaml"));
        DifferenceClassifier accepting = new DifferenceClassifier(List.of(new IntentionalDifference("INT-EV-CREATED", "once, for the captured consent",
                new IntentionalDifference.Match(List.of(), List.of(), List.of("OF-CON-01"), List.of(),
                        Set.of(DifferenceKind.ADDED_IN_SERVICE),
                        List.of("$events.consentCreated", "$events.consentCreated[*].key", "$events.consentCreated[*].status"), null, null,
                        Map.of("$events.consentCreated", List.of("1"), "$events.consentCreated[*].key", List.of("\"${consentId}\""),
                                "$events.consentCreated[*].status", List.of("\"PENDING\""))))));
        Step create = new Step("create", "of.consent.create", "of_tpp_psu", Map.of(), null, Map.of("consentId", "$.consentId"),
                CompareMode.STATUS_AND_BODY, List.of(), null).withExpectServiceEvents(Map.of("consentCreated", 1));
        FakeTarget monolith = new FakeTarget("monolith").on("of.consent.create", 201, "{\"consentId\":\"C-M\"}");
        for (int writes : List.of(0, 1, 2)) {
            FakeEventSource sEvents = new FakeEventSource("outbox");
            FakeTarget services = new FakeTarget("services").on("of.consent.create", c -> {
                for (int i = 0; i < writes; i++) {
                    sEvents.record("outbox", "OpenFinance.Consent.Created.v1", "Consent", "C-S", "{\"aggregateId\":\"C-S\",\"data\":{\"status\":\"PENDING\"}}");
                }
                return Exchange.of(201, FakeTarget.json("{\"consentId\":\"C-S\"}"));
            });
            ScenarioResult r = new ScenarioRunner(accepting, List.of(), List.of(), List.of(), Map.of())
                    .withPause(ms -> pauses.incrementAndGet())
                    .withEvents(none, FakeEventSource.unavailable("oracle recorder off"), sEvents, 0L)
                    .run(new Scenario("OF-CON-01", "openfinance", "create", Set.of(), List.of(create)), monolith, services);
            List<String> expectation = r.steps().getFirst().differences().stream()
                    .filter(c -> c.difference().kind() == DifferenceKind.SERVICE_EVENT_EXPECTED)
                    .map(c -> c.difference().path() + " " + c.difference().monolithValue() + "/" + c.difference().serviceValue() + " " + c.verdict()).toList();
            if (writes == 1) {
                assertThat(expectation).as("one written, one expected").isEmpty();
                assertThat(r.verdict()).isEqualTo(Verdict.INTENTIONAL);
            } else {
                assertThat(expectation).as(writes + " written").containsExactly("$events.consentCreated 1/" + writes + " REGRESSION");
                assertThat(r.verdict()).isEqualTo(Verdict.REGRESSION);
            }
            assertThat(r.coverage().events().status()).isEqualTo(Coverage.Status.COMPARED);
        }
    }

    /**
     * OF-CON-04's cap steps: a service with no cap answers 201 like the monolith (the status MATCHes), so only the
     * services-side expectation of no Created shows it, as a REGRESSION; a capped service answers 400 and writes none.
     */
    @Test
    void anExpectationOfNoEventCatchesAServiceThatAcceptsWhatItShouldRefuse() {
        EventMapping none = EventMapping.load(Path.of("src/test/resources/events-fixture/monolith-none.yaml"));
        Step beyondCap = new Step("expiry-366-days", "of.consent.create", "of_tpp_psu", Map.of(), null, Map.of(),
                CompareMode.STATUS_ONLY, List.of(), null).withExpectServiceEvents(Map.of("consentCreated", 0));
        FakeTarget monolith = new FakeTarget("monolith").on("of.consent.create", 201, "{\"consentId\":\"C-M\"}");
        for (boolean capped : List.of(false, true)) {
            FakeEventSource sEvents = new FakeEventSource("outbox");
            FakeTarget services = new FakeTarget("services").on("of.consent.create", c -> {
                if (capped) {
                    return Exchange.of(400, FakeTarget.json("{\"error\":\"expiresAt beyond the maximum validity\"}"));
                }
                sEvents.record("outbox", "OpenFinance.Consent.Created.v1", "Consent", "C-S", "{\"aggregateId\":\"C-S\",\"data\":{\"status\":\"PENDING\"}}");
                return Exchange.of(201, FakeTarget.json("{\"consentId\":\"C-S\"}"));
            });
            ScenarioResult r = new ScenarioRunner(new DifferenceClassifier(List.of()), List.of(), List.of(), List.of(), Map.of())
                    .withPause(ms -> pauses.incrementAndGet())
                    .withEvents(none, FakeEventSource.unavailable("oracle recorder off"), sEvents, 0L)
                    .run(new Scenario("OF-CON-04", "openfinance", "cap", Set.of(), List.of(beyondCap)), monolith, services);
            List<String> differences = r.steps().getFirst().differences().stream()
                    .map(c -> c.difference().kind() + " " + c.difference().path() + " " + c.difference().monolithValue() + "/"
                            + c.difference().serviceValue()).toList();
            if (capped) {
                assertThat(differences).as("capped: the status difference only").containsExactly("STATUS status 201/400");
            } else {
                assertThat(differences).as("no cap: the status matches, the expectation does not")
                        .contains("SERVICE_EVENT_EXPECTED $events.consentCreated 0/1").noneMatch(d -> d.startsWith("STATUS"));
                assertThat(r.verdict()).isEqualTo(Verdict.REGRESSION);
            }
        }
    }

    /** A name events.yaml does not map cannot be expected: the scenario is an ERROR, not a silent pass. */
    @Test
    void anExpectedEventTheMappingDoesNotKnowIsAnError() {
        Step create = step("create", "loan.create", List.of()).withExpectServiceEvents(Map.of("somethingElse", 1));
        ScenarioResult r = runner(new FakeEventSource("oracle"), new FakeEventSource("outbox")).run(scenario("loan", create),
                new FakeTarget("monolith").on("loan.create", 201, "{\"loanId\":\"M\"}"),
                new FakeTarget("services").on("loan.create", 201, "{\"loanId\":\"S\"}"));

        assertThat(r.verdict()).isEqualTo(Verdict.ERROR);
        assertThat(r.note()).contains("somethingElse").contains("events.yaml");
    }

    /**
     * Review round 12, M3: a step's window opens before its pause (what a scheduled processor writes while the
     * harness waits is in it), the next step's window opens as soon as the previous one has settled (a read-back's
     * write is not dropped), and the settled window after the last step is compared under {@code ~end}, where the
     * scenario's own expectation (a count over every window) is checked.
     */
    @Test
    void windowsOpenBeforeThePauseChainWithoutAGapAndTheScenarioEndWindowIsCompared() {
        EventMapping none = EventMapping.load(Path.of("src/test/resources/events-fixture/monolith-none.yaml"));
        FakeEventSource sEvents = new FakeEventSource("outbox");
        String consent = "{\"aggregateId\":\"C-S\",\"data\":{\"status\":\"PENDING\"}}";
        FakeTarget monolith = new FakeTarget("monolith").on("of.consent.create", 201, "{\"consentId\":\"C-M\",\"status\":\"PENDING\"}")
                .on("of.consent.get", 200, "{\"consentId\":\"C-M\",\"status\":\"PENDING\"}");
        FakeTarget services = new FakeTarget("services")
                .on("of.consent.create", 201, "{\"consentId\":\"C-S\",\"status\":\"PENDING\"}")
                // the read-back GET (after the create's window settled) is what writes here, like a consent expiring on read
                .on("of.consent.get", c -> {
                    sEvents.record("outbox", "OpenFinance.Consent.Created.v1", "Consent", "C-S", consent);
                    return Exchange.of(200, FakeTarget.json("{\"consentId\":\"C-S\",\"status\":\"PENDING\"}"));
                });
        Step create = new Step("create", "of.consent.create", "of_tpp_psu", Map.of(), null, Map.of("consentId", "$.consentId"),
                CompareMode.STATUS_AND_BODY, List.of(), null);
        Step paused = new Step("later", "of.consent.create", "of_tpp_psu", Map.of(), null, Map.of("consentId", "$.consentId"),
                CompareMode.STATUS_AND_BODY, List.of(), null, null, null, null, 5000L, null, List.of());
        ReadBackTable readBack = ReadBackTable.of(Map.of("of.consent.create", new ReadBackTable.ReadBack("of.consent.get", "of_tpp_psu", Map.of())));
        ScenarioRunner runner = new ScenarioRunner(classifier, List.of(), List.of(), List.of(), Map.of())
                .withPause(ms -> {
                    if (ms == 5000L) {
                        // the processor's tick during the pause
                        sEvents.record("outbox", "OpenFinance.Consent.Created.v1", "Consent", "C-S", consent);
                    }
                })
                .withEvents(none, FakeEventSource.unavailable("oracle recorder off"), sEvents, 0L)
                .withReadBack(readBack);
        Scenario twoSteps = new Scenario("OF-CON-01", "openfinance", "create", Set.of(), List.of(create, paused))
                .withExpectServiceEvents(Map.of("consentCreated", 3));

        ScenarioResult r = runner.run(twoSteps, monolith, services);

        // create's window: nothing; its read-back's write opens later's window, which also holds the pause's write;
        // later's read-back writes one more after later's window settled, which lands in the end window
        assertThat(r.steps()).extracting(StepResult::stepId).containsExactly("create", "create~state", "later", "later~state", "~end");
        assertThat(r.steps().get(2).differences()).extracting(c -> c.difference().path() + "=" + c.difference().serviceValue())
                .contains("$events.consentCreated=2");
        StepResult end = r.steps().get(4);
        assertThat(end.operation()).isEqualTo(ScenarioRunner.END_OPERATION);
        assertThat(end.differences()).extracting(c -> c.difference().path() + " " + c.difference().kind() + " " + c.difference().serviceValue())
                .contains("$events.consentCreated ADDED_IN_SERVICE 1");
        assertThat(end.differences()).noneMatch(c -> c.difference().kind() == DifferenceKind.SERVICE_EVENT_EXPECTED);

        // the scenario expected a different total: checked at ~end against every window, a REGRESSION
        ScenarioResult off = runner.run(twoSteps.withExpectServiceEvents(Map.of("consentCreated", 1)), monolith,
                new FakeTarget("services").on("of.consent.create", 201, "{\"consentId\":\"C-S\",\"status\":\"PENDING\"}")
                        .on("of.consent.get", c -> {
                            sEvents.record("outbox", "OpenFinance.Consent.Created.v1", "Consent", "C-S", consent);
                            return Exchange.of(200, FakeTarget.json("{\"consentId\":\"C-S\",\"status\":\"PENDING\"}"));
                        }));
        assertThat(off.verdict()).isEqualTo(Verdict.REGRESSION);
        StepResult offEnd = off.steps().stream().filter(s -> s.stepId().equals(ScenarioRunner.END_STEP)).findFirst().orElseThrow();
        assertThat(offEnd.differences()).extracting(c -> c.difference().path() + " " + c.difference().kind() + " " + c.difference().monolithValue() + "/" + c.difference().serviceValue())
                .contains("$events.consentCreated SERVICE_EVENT_EXPECTED 1/3");
        // the scenario's expectation is only checked once every step was played: an early stop reports no ~end
        ScenarioResult stopped = runner.run(twoSteps.withSteps(List.of(create, new Step("missing", "of.consent.nope", "of_tpp_psu",
                Map.of(), null, Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null))), monolith, services);
        assertThat(stopped.verdict()).isEqualTo(Verdict.NOT_RUNNABLE);
        assertThat(stopped.steps()).extracting(StepResult::stepId).doesNotContain(ScenarioRunner.END_STEP);
    }

    /** Both sides declared silent (monolith emits none, the called services have no outbox): the basis says so. */
    @Test
    void aRowWhereNeitherSideEmitsIsComparedWithThatBasis() {
        EventMapping none = EventMapping.load(Path.of("src/test/resources/events-fixture/monolith-none.yaml"));
        FakeTarget monolith = new FakeTarget("monolith").on("of.atm.list", 200, "[]");
        FakeTarget services = new FakeTarget("services").on("of.atm.list", 200, "[]");
        Step list = new Step("all", "of.atm.list", "anonymous", Map.of(), null, Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);
        ScenarioRunner runner = new ScenarioRunner(classifier, List.of(), List.of(), List.of(), Map.of())
                .withPause(ms -> pauses.incrementAndGet())
                .withEvents(none, FakeEventSource.unavailable("oracle recorder off"),
                        com.bank.parity.events.EventSource.empty("no outbox declared for svc-of-atm-directory"), 0L);

        ScenarioResult atm = runner.run(new Scenario("OF-ATM-01", "openfinance", "list", Set.of(), List.of(list)), monolith, services);

        assertThat(atm.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(atm.coverage().events().status()).isEqualTo(Coverage.Status.COMPARED);
        assertThat(atm.coverage().events().basis()).isEqualTo("none: monolith emits none, no outbox declared for svc-of-atm-directory");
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
     * service accepted, what the service emitted is the service's own behaviour (re-check N1): its count stays
     * ADDITIVE and its leaves are a REGRESSION until an event rule pins them, as INT-EV-RISK-ASSESSED does.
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
        assertThat(monolithRefused.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(monolithRefused.steps().getFirst().differences())
                .extracting(c -> c.difference().path() + " " + c.difference().kind() + " " + c.verdict() + " " + c.ruleId())
                .contains("status STATUS INTENTIONAL INT-STATUS-RULE-500",
                        "$events.loanDisbursed ADDED_IN_SERVICE ADDITIVE null",
                        "$events.loanDisbursed[0].key ADDED_IN_SERVICE REGRESSION null",
                        "$events.loanDisbursed[0].principalAmount ADDED_IN_SERVICE REGRESSION null");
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
                new IntentionalDifference("INT-EV-ONCE", "exactly one disbursed, for the answered loan and its figures",
                        new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-06"), List.of(),
                                Set.of(DifferenceKind.ADDED_IN_SERVICE),
                                List.of("$events.loanDisbursed", "$events.loanDisbursed[*].key", "$events.loanDisbursed[*].customerId",
                                        "$events.loanDisbursed[*].principalAmount", "$events.loanDisbursed[*].currency",
                                        "$events.loanDisbursed[*].disbursementDate"), null, null,
                                Map.of("$events.loanDisbursed", List.of("1"), "$events.loanDisbursed[*].key", List.of("\"${answered:$.loanId}\""),
                                        "$events.loanDisbursed[*].customerId", List.of("\"CUST-1\""),
                                        "$events.loanDisbursed[*].principalAmount", List.of("\"10000.00\""),
                                        "$events.loanDisbursed[*].currency", List.of("\"USD\""),
                                        "$events.loanDisbursed[*].disbursementDate", List.of("shape:iso-date"))))));

        ScenarioResult doubleUnderStatusRule = refusalRun(500, false, 201, twice, withStatusRules);
        ScenarioResult doubleUnderCountPin = refusalRun(500, false, 201, twice, statusAndCountPin);
        ScenarioResult onceUnderCountPin = refusalRun(500, false, 201, e -> e.record("outbox", "Lending.Loan.Disbursed.v1",
                "Loan", "LOAN-S-1", SERVICE_DISBURSED.formatted("LOAN-S-1", "10000.00")), statusAndCountPin);

        // the double emission's unpinned leaves are a REGRESSION (re-check RM1); its count stays ADDITIVE
        assertThat(doubleUnderStatusRule.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(doubleUnderStatusRule.steps().getFirst().differences()).filteredOn(c -> c.difference().path().equals("$events.loanDisbursed"))
                .singleElement().satisfies(c -> {
                    assertThat(c.difference().serviceValue()).isEqualTo("2");
                    assertThat(c.verdict()).isEqualTo(Verdict.ADDITIVE);
                });
        assertThat(doubleUnderCountPin.verdict()).isEqualTo(Verdict.REGRESSION);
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

        // the extra event's count is ADDITIVE, its unpinned key a REGRESSION (re-check RM1): the scenario fails either way
        assertThat(extra.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(extra.steps().getFirst().differences()).filteredOn(c -> c.difference().path().equals("$events.riskAssessed"))
                .singleElement().satisfies(c -> assertThat(c.verdict()).isEqualTo(Verdict.ADDITIVE));
        assertThat(extra.steps().getFirst().differences()).filteredOn(c -> c.difference().path().equals("$events.riskAssessed[0].key"))
                .singleElement().satisfies(c -> assertThat(c.verdict()).isEqualTo(Verdict.REGRESSION));
        assertThat(answeringSideSilent.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(unruled.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(bothRefused.verdict()).isEqualTo(Verdict.REGRESSION);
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

    /**
     * Open finance writes are played by TPP actors whose identity differs by step, so a read-back with
     * {@code actor: ${step.actor}} is played as whoever wrote, and it repeats the write's own headers (the
     * caller identity and consent context the write carried, such as x-fapi-financial-id naming another TPP).
     * A step may name another actor for its read-back ({@code readBackActor}) when the reader must differ from
     * the writer (the PSU authorises a consent the TPP then reads).
     */
    @Test
    void aReadBackIsPlayedAsTheWritingActorWithItsHeadersUnlessTheStepNamesAnotherReader() {
        ReadBackTable byWriter = ReadBackTable.of(Map.of(
                "of.consent.create", new ReadBackTable.ReadBack("of.consent.get", ReadBackTable.STEP_ACTOR, Map.of("consentId", "$.consentId")),
                "vrp.psu.authorize", new ReadBackTable.ReadBack("of.consent.get", "of_tpp_client", Map.of("consentId", "$.consentId"))));
        FakeTarget monolith = consentSide("M");
        FakeTarget services = consentSide("S");
        Step create = new Step("create", "of.consent.create", "of_tpp_other", Map.of(), null, Map.of("psuConsentId", "$.consentId"),
                CompareMode.STATUS_ONLY, List.of(), null, Map.of("x-fapi-financial-id", "TPP-002"), null, null, 0L, null, null, null);
        Step authorize = new Step("psu-authorizes", "vrp.psu.authorize", "vrp_psu", Map.of(), null, Map.of(),
                CompareMode.STATUS_ONLY, List.of(), null, null, null, null, 0L, null, null, "of_tpp_other");
        ScenarioRunner runner = new ScenarioRunner(classifier, List.of(), List.of(), List.of(), Map.of()).withReadBack(byWriter);

        ScenarioResult result = runner.run(new Scenario("LP-08-D02", "recurringmandates", "other tpp", Set.of(), List.of(create, authorize)),
                monolith, services);

        assertThat(result.note()).isNull();
        assertThat(result.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(result.steps()).extracting(StepResult::stepId).containsExactly("create", "create~state", "psu-authorizes", "psu-authorizes~state");
        assertThat(services.calls).extracting(FakeTarget.Call::operation)
                .containsExactly("of.consent.create", "of.consent.get", "vrp.psu.authorize", "of.consent.get");
        assertThat(services.calls.get(1).actor()).as("read as the writer").isEqualTo("of_tpp_other");
        assertThat(services.calls.get(1).extras().headers()).containsEntry("x-fapi-financial-id", "TPP-002");
        assertThat(services.calls.get(1).pathParams()).containsEntry("consentId", "S-1");
        assertThat(services.calls.get(3).actor()).as("read as the actor the step names, not the PSU").isEqualTo("of_tpp_other");
        assertThat(monolith.calls.get(3).actor()).isEqualTo("of_tpp_other");
        assertThat(result.coverage().state().status()).isEqualTo(Coverage.Status.COMPARED);
    }

    private static FakeTarget consentSide(String name) {
        return new FakeTarget(name)
                .on("of.consent.create", 201, "{\"consentId\":\"" + name + "-1\",\"status\":\"PENDING\",\"scopes\":[\"INITIATEVRP\"]}")
                .on("of.consent.get", c -> {
                    boolean authorized = c.actor() != null && Boolean.TRUE.equals(AUTHORIZED.get(name));
                    return Exchange.of(200, FakeTarget.json("{\"consentId\":\"" + c.pathParams().get("consentId")
                            + "\",\"status\":\"" + (authorized ? "AUTHORIZED" : "PENDING") + "\",\"scopes\":[\"INITIATEVRP\"]}"));
                })
                .on("vrp.psu.authorize", c -> {
                    AUTHORIZED.put(name, true);
                    return Exchange.of(200, FakeTarget.json("{\"consentId\":\"" + name + "-1\",\"status\":\"AUTHORIZED\",\"scopes\":[\"INITIATEVRP\"]}"));
                });
    }

    private static final Map<String, Boolean> AUTHORIZED = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * LP-08-S04 and D09 on the monolith: vrp.payment.create echoes {@code Meta.IdempotencyReplay} (response
     * metadata) and the instructed amount as sent, while its GET shows neither; the entry's {@code ignore} keeps
     * those paths out of the state comparison, on both sides, and the rest of the body is still compared.
     */
    @Test
    void aReadBackLeavesOutThePathsItsEntryIgnoresAndComparesTheRest() {
        ReadBackTable ignoring = ReadBackTable.of(Map.of("loan.create", new ReadBackTable.ReadBack("loan.get", "banker",
                Map.of("loanId", "$.loanId"), List.of("$.Meta.Replay", "$.amount"))));
        ReadBackTable plain = ReadBackTable.of(Map.of("loan.create", new ReadBackTable.ReadBack("loan.get", "banker",
                Map.of("loanId", "$.loanId"))));
        FakeTarget monolith = echoingSide("M", "CREATED");
        FakeTarget services = echoingSide("S", "CREATED");
        ScenarioRunner withIgnore = new ScenarioRunner(classifier, List.of(), List.of(), List.of(), Map.of()).withReadBack(ignoring);
        ScenarioRunner without = new ScenarioRunner(classifier, List.of(), List.of(), List.of(), Map.of()).withReadBack(plain);

        ScenarioResult kept = withIgnore.run(scenario("loan", create()), monolith, services);
        ScenarioResult raw = without.run(scenario("loan", create()), monolith, services);
        ScenarioResult stillCompared = withIgnore.run(scenario("loan", create()), echoingSide("M", "DISBURSED"), services);

        assertThat(kept.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(kept.steps().get(1).differences()).isEmpty();
        assertThat(raw.verdict()).isEqualTo(Verdict.ORACLE_MISMATCH);
        assertThat(raw.steps().get(1).differences()).extracting(c -> c.difference().path())
                .containsExactlyInAnyOrder("$state.Meta.Replay", "$state.amount", "$state.Meta.Replay", "$state.amount");
        assertThat(stillCompared.verdict()).as("the status is still read back").isEqualTo(Verdict.ORACLE_MISMATCH);
        assertThat(stillCompared.steps().get(1).differences()).extracting(c -> c.difference().path()).containsExactly("$state.status");
    }

    /** Answers {@code Meta.Replay: true} and the amount as sent; stores {@code false} and the scaled amount. */
    private static FakeTarget echoingSide(String name, String readStatus) {
        return new FakeTarget(name)
                .on("loan.create", 201, "{\"loanId\":\"" + name + "-1\",\"status\":\"CREATED\",\"amount\":\"25\",\"Meta\":{\"Replay\":true}}")
                .on("loan.get", c -> Exchange.of(200, FakeTarget.json("{\"loanId\":\"" + c.pathParams().get("loanId")
                        + "\",\"status\":\"" + readStatus + "\",\"amount\":\"25.00\",\"Meta\":{\"Replay\":false}}")));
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

    /**
     * AC-01: the ledger's journal entry has a GET the monolith has no counterpart for (no journal there), so its
     * read-back is played on the services side only and the facet says so; {@code replay} is a fact about the call,
     * not the stored entry, so the entry's {@code ignore} drops it from the read-back comparison and nothing else.
     */
    @Test
    void aReadBackNamingOneSideIsPlayedThereOnlyAndItsIgnoredPathsAreNotCompared() {
        ReadBackTable journal = ReadBackTable.of(Map.of("journal.post", new ReadBackTable.ReadBack("journal.get", "banker",
                Map.of("journalEntryId", "$.journalEntryId"), Set.of("services"), List.of("$.replay"))));
        String posted = "{\"journalEntryId\":\"J-1\",\"reference\":\"r\",\"narrative\":\"credit 100.00\",\"replay\":true}";
        FakeTarget monolith = new FakeTarget("monolith").on("journal.post", 201, "{\"reference\":\"r\",\"narrative\":\"credit 100.00\"}");
        FakeTarget persisted = new FakeTarget("services").on("journal.post", 201, posted)
                .on("journal.get", c -> Exchange.of(200, FakeTarget.json("{\"journalEntryId\":\"" + c.pathParams().get("journalEntryId")
                        + "\",\"reference\":\"r\",\"narrative\":\"credit 100.00\",\"replay\":false}")));
        FakeTarget drifting = new FakeTarget("services").on("journal.post", 201, posted)
                .on("journal.get", 200, "{\"journalEntryId\":\"J-1\",\"reference\":\"r\",\"narrative\":\"credit 10.00\",\"replay\":false}");
        FakeTarget refusing = new FakeTarget("services").on("journal.post", 422, "{\"code\":\"UNBALANCED_ENTRY\"}");
        Step post = new Step("credit", "journal.post", "svc_payment", Map.of(), null, Map.of(), CompareMode.STATUS_ONLY, List.of(), null);
        ScenarioRunner runner = new ScenarioRunner(classifier, List.of(), List.of("$.journalEntryId"), List.of(), Map.of())
                .withReadBack(journal);

        ScenarioResult kept = runner.run(scenario("accounts", post), monolith, persisted);
        ScenarioResult drift = runner.run(scenario("accounts", post), monolith, drifting);
        ScenarioResult serviceRefused = runner.run(scenario("accounts", post), monolith, refusing);

        assertThat(kept.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(kept.steps()).extracting(StepResult::stepId).containsExactly("credit", "credit~state");
        assertThat(kept.steps().get(1).differences()).as("replay is ignored on the read-back").isEmpty();
        assertThat(kept.steps().get(1).monolithStatus()).as("nothing was read on the monolith: its command status stands").isEqualTo(201);
        assertThat(kept.steps().get(1).serviceStatus()).isEqualTo(200);
        assertThat(monolith.calls).extracting(FakeTarget.Call::operation).as("the monolith is never read").doesNotContain("journal.get");
        assertThat(persisted.calls.get(1).pathParams()).containsEntry("journalEntryId", "J-1");
        assertThat(kept.coverage().state().status()).isEqualTo(Coverage.Status.COMPARED);
        assertThat(kept.coverage().state().basis()).startsWith(Coverage.STATE_BASIS).contains("journal.post").contains("services side only");

        assertThat(drift.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(drift.steps().get(1).differences()).singleElement().satisfies(c -> {
            assertThat(c.difference().path()).isEqualTo("$state.narrative");
            assertThat(c.difference().kind()).isEqualTo(DifferenceKind.STATE_NOT_PERSISTED);
        });

        // the only side the entry reads refused the write: nothing is read anywhere, and that is said
        assertThat(serviceRefused.steps()).extracting(StepResult::stepId).containsExactly("credit");
        assertThat(serviceRefused.coverage().state().status()).isEqualTo(Coverage.Status.NOT_APPLICABLE);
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
