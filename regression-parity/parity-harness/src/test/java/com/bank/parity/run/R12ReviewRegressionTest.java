package com.bank.parity.run;

import com.bank.parity.classify.Classified;
import com.bank.parity.classify.DifferenceContext;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.compare.CompareMode;
import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.scenario.Step;
import com.bank.parity.state.ReadBackTable;
import com.bank.parity.target.Exchange;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Round-12 review findings, each as the regression the harness or the shipped catalog let through before the fix
 * (red on the pre-fix commit, green after). Written against the harness API that commit already had, so the same
 * test runs on both sides of the fix.
 */
class R12ReviewRegressionTest {

    private static final Path CATALOG_DIR = Path.of("../catalog");
    private static final ParityRun.Catalog CATALOG = ParityRun.Catalog.load(CATALOG_DIR);

    private static ScenarioRunner runner(Map<String, String> runVariables) {
        return new ScenarioRunner(CATALOG.classifier(), CATALOG.ignoredPaths(), CATALOG.maskedPaths(), CATALOG.unorderedPaths(), runVariables)
                .withPause(ms -> { });
    }

    private static Scenario shipped(String context, String id) {
        return ScenarioCatalog.load(CATALOG_DIR.resolve("scenarios"), context, id).getFirst();
    }

    private static Step step(String id, String op, String actor, Map<String, String> capture) {
        return new Step(id, op, actor, Map.of(), null, capture, CompareMode.STATUS_AND_BODY, List.of(), null);
    }

    private static Classified classify(String scenario, String operation, String stepId, Difference diff) {
        return CATALOG.classifier().classify(new DifferenceContext(scenario, Set.of(), operation, stepId), diff);
    }

    private static Difference added(String path, String value) {
        return new Difference(path, DifferenceKind.ADDED_IN_SERVICE, null, value);
    }

    // ---------------------------------------------------------------------------------------------------- B1
    /**
     * Where the monolith emits none (the open finance contexts) a service that writes no event at all compared
     * equal to nothing and passed, even {@code --cutover}; a step now says what the services side must write
     * ({@code expectServiceEvents}), and a count other than that is a REGRESSION no rule accepts.
     */
    @Test
    void b1_aConsentServiceThatWritesNoCreatedEventIsARegressionNotAMatch() {
        ScenarioResult silent = consentCreate(false);
        ScenarioResult emits = consentCreate(true);

        assertThat(silent.verdict()).as(silent.note() + " " + silent.steps()).isEqualTo(Verdict.REGRESSION);
        assertThat(silent.steps().getFirst().differences()).extracting(c -> c.difference().path() + " " + c.verdict())
                .contains("$events.consentCreated REGRESSION");
        assertThat(silent.coverage().events().status()).isEqualTo(Coverage.Status.COMPARED);
        // the conforming service still passes through the (proposed) count rule
        assertThat(emits.verdict()).as(emits.note() + " " + emits.steps()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(emits.steps().getFirst().differences()).extracting(Classified::ruleId).contains("INT-EV-OF-CONSENT-CREATED");
    }

    private static ScenarioResult consentCreate(boolean serviceEmits) {
        FakeEventSource sEvents = new FakeEventSource("outbox");
        String body = "{\"consentId\":\"%s\",\"status\":\"AWAITING_AUTHORISATION\"}";
        FakeTarget monolith = new FakeTarget("monolith").on("of.consent.create", 201, body.formatted("C-M"));
        FakeTarget services = new FakeTarget("services").on("of.consent.create", c -> {
            if (serviceEmits) {
                sEvents.record("outbox", "OpenFinance.Consent.Created.v1", "Consent", "C-S", "{\"aggregateId\":\"C-S\"}");
            }
            return Exchange.of(201, FakeTarget.json(body.formatted("C-S")));
        });
        Scenario full = shipped("openfinance", "OF-CON-01");
        Scenario createOnly = full.withSteps(List.of(full.steps().getFirst()));
        return runner(Map.of("consentExpiry", "2027-01-01T00:00:00Z"))
                .withEvents(CATALOG.events(), FakeEventSource.unavailable("oracle recorder off"), sEvents, 0L)
                .run(createOnly, monolith, services);
    }

    // ---------------------------------------------------------------------------------------------------- M1
    /** INT-EV-OF-CONSENT-EXPIRED accepted one Expired in any LP-09 step; it is now pinned to D13's read after expiry and its key. */
    @Test
    void m1_consentExpiredIsAcceptedOnlyOnD13sReadAfterExpiryForD13sConsent() {
        Difference once = added("$events.consentExpired", "1");
        assertThat(classify("LP-09-S01", "bulk.file.upload", "upload", once).verdict()).isEqualTo(Verdict.ADDITIVE);
        assertThat(classify("LP-09-D05", "bulk.file.upload", "no-currency", once).verdict()).isEqualTo(Verdict.ADDITIVE);
        assertThat(classify("LP-09-D13", "bulk.file.upload.expired-consent", "retry-after-expiry", once).verdict()).isEqualTo(Verdict.ADDITIVE);
        Classified read = classify("LP-09-D13", "of.consent.get", "read-expired", once);
        assertThat(read.verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(read.ruleId()).isEqualTo("INT-EV-OF-CONSENT-EXPIRED");
        assertThat(classify("LP-09-D13", "of.consent.get", "read-expired", added("$events.consentExpired[0].key", "\"${bulkConsentId}\"")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(classify("LP-09-D13", "of.consent.get", "read-expired", added("$events.consentExpired[0].key", "\"C-OTHER\"")).verdict())
                .as("another consent's expiry in D13's window").isEqualTo(Verdict.REGRESSION);
        // the deterministic step: D13 reads the consent after its expiry (the service expires it on read) before the retry
        List<Step> d13 = shipped("bulkpayments", "LP-09-D13").steps();
        assertThat(d13).extracting(Step::id).containsExactly("consent", "psu-authorizes", "upload", "read-expired", "retry-after-expiry");
        Step readExpired = d13.get(3);
        assertThat(readExpired.operation()).isEqualTo("of.consent.get");
        assertThat(readExpired.pauseMs()).as("waits past the 30 s expiry").isGreaterThanOrEqualTo(31000L);
        assertThat(d13.get(4).pauseMs()).as("the retry no longer waits on its own").isZero();
    }

    // ---------------------------------------------------------------------------------------------------- M2
    /**
     * INT-EV-BULK-FILE-REJECTED accepted one Rejected per listed step, so a file rejected in two windows passed; the
     * scenario now expects exactly one Rejected over all its windows, and a processor that writes none fails too.
     */
    @Test
    void m2_oneRejectedPerFileNotPerStep() {
        assertThat(rejectedInPolls(2).verdict()).as("two Rejected for one file").isEqualTo(Verdict.REGRESSION);
        assertThat(rejectedInPolls(0).verdict()).as("no Rejected for a FullRejection file").isEqualTo(Verdict.REGRESSION);
        ScenarioResult one = rejectedInPolls(1);
        assertThat(one.verdict()).as(one.note() + " " + one.steps()).isEqualTo(Verdict.INTENTIONAL);
    }

    private static ScenarioResult rejectedInPolls(int rejectedWrites) {
        FakeEventSource sEvents = new FakeEventSource("outbox");
        int[] polls = {0};
        // from the upload on, as a run plays it: the upload captures the file id the Rejected is keyed by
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
                        sEvents.record("outbox", "Payments.BulkFile.Rejected.v1", "BulkFile", "F-1", "{\"aggregateId\":\"F-1\"}");
                    }
                    return Exchange.of(200, FakeTarget.json("{\"Data\":{\"Status\":\"Rejected\"}}"));
                })
                .on("bulk.file.report", 200, "{\"Data\":{\"Status\":\"Rejected\"}}");
        Scenario full = shipped("bulkpayments", "LP-09-D08");
        Scenario polling = full.withSteps(full.steps().stream().filter(s -> !s.operation().startsWith("of.consent")
                && !s.operation().startsWith("bulk.psu")).toList());
        assertThat(polling.steps()).extracting(Step::id).containsExactly("upload", "first-poll", "second-poll", "report");
        return runner(Map.of("bulkConsentId", "C-1"))
                .withEvents(CATALOG.events(), FakeEventSource.unavailable("oracle recorder off"), sEvents, 0L)
                .run(polling, monolith, services);
    }

    // ---------------------------------------------------------------------------------------------------- M3
    /** The watermark was taken after {@code pauseMs}, so what a scheduled processor wrote during the pause was in no window. */
    @Test
    void m3_anEventWrittenDuringAStepsPauseIsInThatStepsWindow() {
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith").on("bulk.file.status", 200, "{\"status\":\"PROCESSING\"}");
        FakeTarget services = new FakeTarget("services").on("bulk.file.status", 200, "{\"status\":\"PROCESSING\"}");
        Step poll = new Step("first-poll", "bulk.file.status", "of_tpp_client", Map.of(), null, Map.of(),
                CompareMode.STATUS_AND_BODY, List.of(), null, null, null, null, 3000L, null, List.of());
        ScenarioResult r = new ScenarioRunner(CATALOG.classifier(), List.of(), List.of(), List.of(), Map.of())
                .withPause(ms -> {
                    if (ms == 3000L) {
                        sEvents.record("outbox", "Payments.BulkFile.Rejected.v1", "BulkFile", "F-1", "{\"aggregateId\":\"F-1\"}");
                        sEvents.record("outbox", "Payments.BulkFile.Rejected.v1", "BulkFile", "F-1", "{\"aggregateId\":\"F-1\"}");
                    }
                })
                .withEvents(CATALOG.events(), FakeEventSource.unavailable("off"), sEvents, 0L)
                .run(new Scenario("LP-09-S01", "bulkpayments", "poll", Set.of(), List.of(poll), "LP-09"), monolith, services);

        assertThat(r.steps().getFirst().differences()).extracting(c -> c.difference().path() + "=" + c.difference().serviceValue())
                .contains("$events.bulkFileRejected=2");
        assertThat(r.verdict().failsGate()).isTrue();
    }

    /** What is written after the last step's window (here by its read-back, as a consent expiring on read) is compared under {@code ~end}. */
    @Test
    void m3_eventsAfterTheLastStepAreComparedInTheScenarioEndWindow() {
        FakeEventSource sEvents = new FakeEventSource("outbox");
        String body = "{\"consentId\":\"%s\",\"status\":\"AWAITING_AUTHORISATION\"}";
        FakeTarget monolith = new FakeTarget("monolith").on("of.consent.create", 201, body.formatted("C-M"))
                .on("of.consent.get", 200, body.formatted("C-M"));
        FakeTarget services = new FakeTarget("services")
                .on("of.consent.create", c -> {
                    sEvents.record("outbox", "OpenFinance.Consent.Created.v1", "Consent", "C-S", "{\"aggregateId\":\"C-S\"}");
                    return Exchange.of(201, FakeTarget.json(body.formatted("C-S")));
                })
                .on("of.consent.get", c -> {
                    sEvents.record("outbox", "OpenFinance.Consent.Expired.v1", "Consent", "C-S", "{\"aggregateId\":\"C-S\"}");
                    return Exchange.of(200, FakeTarget.json(body.formatted("C-S")));
                });
        Scenario full = shipped("bulkpayments", "LP-09-S01");
        Scenario consentOnly = full.withSteps(List.of(full.steps().getFirst()));
        assertThat(consentOnly.steps().getFirst().operation()).isEqualTo("of.consent.create");

        ScenarioResult r = runner(Map.of("consentExpiry", "2027-01-01T00:00:00Z")).withReadBack(CATALOG.readBack())
                .withEvents(CATALOG.events(), FakeEventSource.unavailable("off"), sEvents, 0L)
                .run(consentOnly, monolith, services);

        assertThat(r.steps()).extracting(StepResult::stepId).containsExactly("consent", "consent~state", "~end");
        assertThat(r.steps().getLast().differences()).extracting(c -> c.difference().path() + "=" + c.difference().serviceValue() + " " + c.verdict())
                .contains("$events.consentExpired=1 ADDITIVE");
        assertThat(r.verdict().failsGate()).isTrue();
    }

    // ---------------------------------------------------------------------------------------------------- M4
    /** state.yaml's ignore for the collection amount applied to both sides; it is the monolith that echoes the amount as sent. */
    @Test
    void m4_theServicesStoredCollectionAmountIsComparedWithItsOwnAnswer() {
        // LP-08-D09 sends "25": the monolith echoes it as sent and stores it at the currency scale (left out on the
        // monolith only); a service that stores another amount than it answered is caught
        String answered = "{\"Data\":{\"PaymentId\":\"%s\",\"ConsentId\":\"MAN-1\",\"Status\":\"AcceptedSettlementInProcess\","
                + "\"InstructedAmount\":{\"Amount\":\"25\",\"Currency\":\"AED\"}},\"Meta\":{\"IdempotencyReplay\":false}}";
        String stored = "{\"Data\":{\"PaymentId\":\"%s\",\"ConsentId\":\"MAN-1\",\"Status\":\"AcceptedSettlementInProcess\","
                + "\"InstructedAmount\":{\"Amount\":\"%s\",\"Currency\":\"AED\"}}}";
        FakeTarget monolith = new FakeTarget("monolith")
                .on("vrp.payment.create", 201, answered.formatted("PAY-M"))
                .on("vrp.payment.get", 200, stored.formatted("PAY-M", "25.00"));
        FakeTarget wrongAmount = new FakeTarget("services")
                .on("vrp.payment.create", 201, answered.formatted("PAY-S"))
                .on("vrp.payment.get", 200, stored.formatted("PAY-S", "0.25"));
        FakeTarget rightAmount = new FakeTarget("services")
                .on("vrp.payment.create", 201, answered.formatted("PAY-S"))
                .on("vrp.payment.get", 200, stored.formatted("PAY-S", "25"));
        Scenario sc = new Scenario("LP-08-D09", "recurringmandates", "collect", Set.of(),
                List.of(step("collect", "vrp.payment.create", "of_tpp_client", Map.of("paymentId", "$.Data.PaymentId"))), "LP-08");

        ScenarioResult wrong = runner(Map.of()).withReadBack(CATALOG.readBack()).run(sc, monolith, wrongAmount);
        ScenarioResult right = runner(Map.of()).withReadBack(CATALOG.readBack()).run(sc, monolith, rightAmount);

        assertThat(wrong.verdict()).as("stored 0.25 after answering 25: " + wrong.steps()).isEqualTo(Verdict.REGRESSION);
        assertThat(wrong.steps()).filteredOn(s -> s.stepId().equals("collect~state")).singleElement().satisfies(s ->
                assertThat(s.differences()).extracting(c -> c.difference().path()).containsExactly("$state.Data.InstructedAmount.Amount"));
        assertThat(right.verdict()).as(right.note() + " " + right.steps()).isEqualTo(Verdict.MATCH);
        assertThat(right.coverage().state().status()).isEqualTo(Coverage.Status.COMPARED);
    }

    // ---------------------------------------------------------------------------------------------------- M5
    /** The counterparty leg was accepted by count: a Debited on the customer's account for 1.00 passed as the clearing leg for 1000.00. */
    @Test
    void m5_anUnbalancedCounterpartyLegIsNotAcceptedByItsCountAlone() {
        ScenarioResult wrong = creditPosting("ACC-S", "1.00");
        ScenarioResult right = creditPosting("CLR-S", "1000.00");

        List<Classified> wrongLeg = wrong.steps().stream().filter(s -> s.stepId().equals("credit-1000")).findFirst().orElseThrow().differences();
        // an unpinned leaf of a service-only event is a REGRESSION since the round-12 re-check (RM1), not an additive extra
        assertThat(wrongLeg).extracting(c -> c.difference().path() + " " + c.verdict())
                .contains("$events.accountDebited[0].key REGRESSION", "$events.accountDebited[0].amount REGRESSION");
        assertThat(wrong.verdict().failsGate()).isTrue();
        List<Classified> rightLeg = right.steps().stream().filter(s -> s.stepId().equals("credit-1000")).findFirst().orElseThrow().differences();
        assertThat(rightLeg).extracting(c -> c.difference().path() + " " + c.verdict() + " " + c.ruleId()).containsExactlyInAnyOrder(
                "$events.accountDebited INTENTIONAL INT-EV-ACC-COUNTERPARTY-DEBIT",
                "$events.accountDebited[0].key INTENTIONAL INT-EV-ACC-COUNTERPARTY-DEBIT",
                "$events.accountDebited[0].amount INTENTIONAL INT-EV-ACC-COUNTERPARTY-DEBIT",
                "$events.accountDebited[0].currency INTENTIONAL INT-EV-ACC-COUNTERPARTY-DEBIT");
        assertThat(right.verdict()).as(right.note() + " " + right.steps()).isEqualTo(Verdict.INTENTIONAL);
    }

    private static ScenarioResult creditPosting(String debitedAccount, String debitedAmount) {
        FakeEventSource mEvents = new FakeEventSource("oracle");
        FakeEventSource sEvents = new FakeEventSource("outbox");
        FakeTarget monolith = new FakeTarget("monolith")
                .on("account.open", c -> Exchange.of(201, FakeTarget.json("{\"accountId\":\"" + (monolithOpens(c)) + "\"}")))
                .on("journal.post", c -> {
                    mEvents.record("registered", "MoneyDepositedEvent", "Account", "ACC-M",
                            "{\"accountId\":\"ACC-M\",\"amount\":{\"amount\":1000.00,\"currency\":\"AED\"}}");
                    return Exchange.of(201, FakeTarget.json("{\"journalEntryId\":\"JE-M\",\"status\":\"POSTED\"}"));
                });
        FakeTarget services = new FakeTarget("services")
                .on("account.open", c -> {
                    String id = serviceOpens(c);
                    if (id.equals("CLR-S")) {
                        // the ledger's Opened for the clearing counterparty (INT-EV-ACC-COUNTERPARTY-OPENED)
                        sEvents.record("outbox", "CoreBanking.Account.Opened.v1", "Account", id,
                                "{\"aggregateId\":\"CLR-S\",\"data\":{\"holderId\":null,\"accountType\":\"INTERNAL\",\"currency\":\"AED\"}}");
                    }
                    return Exchange.of(201, FakeTarget.json("{\"accountId\":\"" + id + "\"}"));
                })
                .on("journal.post", c -> {
                    sEvents.record("outbox", "CoreBanking.Account.Credited.v1", "Account", "ACC-S",
                            "{\"aggregateId\":\"ACC-S\",\"data\":{\"amount\":{\"amount\":\"1000.00\",\"currency\":\"AED\"}}}");
                    sEvents.record("outbox", "CoreBanking.Account.Debited.v1", "Account", debitedAccount,
                            "{\"aggregateId\":\"" + debitedAccount + "\",\"data\":{\"amount\":{\"amount\":\"" + debitedAmount + "\",\"currency\":\"AED\"}}}");
                    return Exchange.of(201, FakeTarget.json("{\"journalEntryId\":\"JE-S\",\"status\":\"POSTED\"}"));
                });
        Scenario full = shipped("accounts", "AC-01-S02");
        Scenario upToCredit = full.withSteps(full.steps().stream().filter(s -> List.of("open", "open-clearing", "credit-1000").contains(s.id())).toList());
        return runner(Map.of())
                .withEvents(CATALOG.events(), mEvents, sEvents, 0L)
                .run(upToCredit, monolith, services);
    }

    private static String monolithOpens(FakeTarget.Call c) {
        return c.body().path("accountType").asText().equals("INTERNAL") ? "CLR-M" : "ACC-M";
    }

    private static String serviceOpens(FakeTarget.Call c) {
        return c.body().path("accountType").asText().equals("INTERNAL") ? "CLR-S" : "ACC-S";
    }

    // ---------------------------------------------------------------------------------------------------- M6
    /** The approved reservation rule accepted a reservation on any loan step; it is narrowed to the steps it was evidenced on. */
    @Test
    void m6_theReservationRuleAcceptsOnlyTheDisburseAndPayoffStepsItWasEvidencedOn() {
        Difference reserved = added("$events.creditReserved", "1");
        Difference released = added("$events.creditReleased", "1");
        assertThat(classify("LN-06", "loan.create", "create", reserved).verdict()).isEqualTo(Verdict.ADDITIVE);
        assertThat(classify("LN-06", "loan.disburse", "disburse", released).verdict()).as("a release on disburse").isEqualTo(Verdict.ADDITIVE);
        assertThat(classify("LN-06", "loan.disburse", "disburse", reserved).ruleId()).isEqualTo("INT-EV-LOAN-CUSTOMER-RESERVATION");
        assertThat(classify("LN-11", "loan.pay", "payoff", released).ruleId()).isEqualTo("INT-EV-LOAN-CUSTOMER-RESERVATION");
        assertThat(classify("LN-11", "loan.pay", "payoff", reserved).verdict()).as("a reservation on payoff").isEqualTo(Verdict.ADDITIVE);
        assertThat(classify("LN-18", "loan.create", "next-loan", reserved).verdict()).as("LN-18 was never evidenced").isEqualTo(Verdict.ADDITIVE);
        IntentionalDifference rule = CATALOG.classifier().rule("INT-EV-LOAN-CUSTOMER-RESERVATION");
        assertThat(rule.approval().state()).isEqualTo(IntentionalDifference.Approval.State.APPROVED);
        assertThat(rule.description()).containsIgnoringCase("narrowed on 2026-10-17");
        assertThat(rule.match().stepValues()).containsOnlyKeys("LN-06/disburse", "LN-10/disburse", "LN-11/disburse", "LN-12/disburse",
                "LN-14/disburse", "LN-11/payoff");
    }

    // ---------------------------------------------------------------------------------------------------- m1
    /** A read-back on the monolith only would hide the services' stored state: refused by the record and the loader. */
    @Test
    void m1_aReadBackThatSkipsTheServicesSideIsRefused(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        assertThatThrownBy(() -> new ReadBackTable.ReadBack("loan.get", "banker", Map.of(), Set.of("monolith"), List.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("services");
        Path yaml = dir.resolve("state.yaml");
        Files.writeString(yaml, "readBack:\n  loan.create: {read: loan.get, actor: banker, sides: [monolith]}\n");
        assertThatThrownBy(() -> ReadBackTable.load(yaml)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("loan.create").hasMessageContaining("services");
    }

    // ---------------------------------------------------------------------------------------------------- m3
    /** OF-CON-01/authorize is refused 403 on the services (INT-OF-CONSENT-CUSTOMER-AUTHORIZES-403), so no Authorized is written there. */
    @Test
    void m3_theAuthorizedRuleDoesNotNameTheRefusedTppAuthorizeAndTheMappingNamesTheRightAggregate() throws Exception {
        IntentionalDifference rule = CATALOG.classifier().rule("INT-EV-OF-CONSENT-AUTHORIZED");
        assertThat(rule.match().steps()).doesNotContain("OF-CON-01/authorize");
        assertThat(rule.match().scenarios()).doesNotContain("OF-CON-01");
        assertThat(classify("OF-CON-01", "of.consent.authorize", "authorize", added("$events.consentAuthorized", "1")).verdict())
                .isEqualTo(Verdict.ADDITIVE);
        String mapping = Files.readString(CATALOG_DIR.resolve("events.yaml"));
        assertThat(mapping).contains("com.enterprise.openfinance.domain.model.consent")
                .doesNotContain("lives in com.enterprise.openfinance.application.consent");
    }

    // ---------------------------------------------------------------------------------------------------- m4
    /** The schedule-balance rules were rejected and removed; the tag that selected them is gone from the scenarios too. */
    @Test
    void m4_theRejectedScheduleBalanceTagIsGone() throws Exception {
        assertThat(ScenarioCatalog.load(CATALOG_DIR.resolve("scenarios"))).noneMatch(s -> s.tags().contains("schedule-balance"));
        assertThat(Files.readString(CATALOG_DIR.resolve("intentional-differences.yaml"))).doesNotContain("\"schedule-balance\"");
    }

    // ---------------------------------------------------------------------------------------------------- m5
    /** The dispatch-only workflow says it runs from the default branch; the job now checks it, and the pins note their re-pin. */
    @Test
    void m5_theEphemeralWorkflowRunsOnlyFromTheDefaultBranch() throws Exception {
        Path workflow = Path.of("../../.github/workflows/parity-ephemeral.yml");
        assertThat(workflow).isRegularFile();
        String text = Files.readString(workflow);
        assertThat(text).contains("github.ref == format('refs/heads/{0}', github.event.repository.default_branch)");
        assertThat(text).containsIgnoringCase("re-pin");
    }

    /**
     * Round 13 should-fix: the job holds id-token: write, so the runner is never a dispatch input (a free-text label
     * could send it to another runner); it is the CI_RUNNER_ENV variable, and the job runs only when that is fbx-ci-env.
     */
    @Test
    void m5b_theEphemeralWorkflowTakesNoRunnerInputAndRunsOnlyOnTheFbxCiEnvRunner() throws Exception {
        Path workflow = Path.of("../../.github/workflows/parity-ephemeral.yml");
        String text = Files.readString(workflow);
        assertThat(text).doesNotContain("inputs.runner");
        assertThat(text).doesNotContainPattern("(?m)^\\s+runner:\\s*$");
        assertThat(text).contains("runner: ${{ vars.CI_RUNNER_ENV }}");
        assertThat(text).containsPattern("(?s)if: >-\\s*\\n\\s*github\\.ref == format\\('refs/heads/\\{0\\}', github\\.event\\.repository\\.default_branch\\)"
                + "\\s*\\n\\s*&& vars\\.CI_RUNNER_ENV == 'fbx-ci-env'");
    }

    // ---------------------------------------------------------------------------------------------------- m6
    /** The test double for a recorder that is off answered a watermark; the real source throws, and so must the fake. */
    @Test
    void m6_theRecorderOffFakeThrowsOnWatermarkLikeTheRealSource() {
        FakeEventSource off = FakeEventSource.unavailable("oracle recorder off");
        assertThat(off.unavailable()).hasValue("oracle recorder off");
        assertThatThrownBy(off::watermark).isInstanceOf(IllegalStateException.class).hasMessageContaining("oracle recorder off");
    }
}
