package com.bank.parity.run;

import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.compare.CompareMode;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.Step;
import com.bank.parity.target.Exchange;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ScenarioRunnerTest {

    private static Step create() {
        return new Step("create", "loan.create", "banker", Map.of(),
                FakeTarget.json("{\"customerId\":\"${customerId}\",\"amount\":1000}"),
                Map.of("loanId", "$.loanId"), CompareMode.STATUS_AND_BODY, List.of(), null);
    }

    private static Step get() {
        return new Step("get", "loan.get", "banker", Map.of("loanId", "${loanId}"), null,
                Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);
    }

    private static Scenario scenario(Step... steps) {
        return new Scenario("LN-01", "loan", "create and read", Set.of("happy-path"), List.of(steps));
    }

    private final ScenarioRunner runner = new ScenarioRunner(
            new DifferenceClassifier(List.of(new IntentionalDifference("INT-CURRENCY", "currency required",
                    new IntentionalDifference.Match(List.of("loan.*"), List.of(), List.of(),
                            Set.of(DifferenceKind.ADDED_IN_SERVICE), List.of("$.currency"), null, null)))),
            List.of("$.**.createdAt"),
            Map.of("customerId", "C-1"));

    @Test
    void identicalBehaviourWithDifferentGeneratedIdsMatches() {
        FakeTarget monolith = new FakeTarget("monolith")
                .on("loan.create", 201, "{\"loanId\":\"M-1\",\"customerId\":\"C-1\",\"status\":\"PENDING\",\"createdAt\":\"t1\"}")
                .on("loan.get", c -> Exchange.of(200, FakeTarget.json(
                        "{\"loanId\":\"" + c.pathParams().get("loanId") + "\",\"status\":\"PENDING\"}")));
        FakeTarget services = new FakeTarget("services")
                .on("loan.create", 201, "{\"loanId\":\"S-77\",\"customerId\":\"C-1\",\"status\":\"PENDING\",\"createdAt\":\"t2\"}")
                .on("loan.get", c -> Exchange.of(200, FakeTarget.json(
                        "{\"loanId\":\"" + c.pathParams().get("loanId") + "\",\"status\":\"PENDING\"}")));

        ScenarioResult result = runner.run(scenario(create(), get()), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(services.calls.get(1).pathParams()).containsEntry("loanId", "S-77");
        assertThat(monolith.calls.get(1).pathParams()).containsEntry("loanId", "M-1");
        assertThat(monolith.calls.getFirst().body().get("customerId").asText()).isEqualTo("C-1");
    }

    @Test
    void valueDifferenceIsARegression() {
        FakeTarget monolith = new FakeTarget("monolith").on("loan.create", 201, "{\"loanId\":\"M-1\",\"status\":\"PENDING\"}");
        FakeTarget services = new FakeTarget("services").on("loan.create", 201, "{\"loanId\":\"S-1\",\"status\":\"APPROVED\"}");

        ScenarioResult result = runner.run(scenario(create()), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(result.steps().getFirst().differences()).singleElement()
                .satisfies(d -> assertThat(d.difference().path()).isEqualTo("$.status"));
    }

    @Test
    void intentionalDifferenceIsClassifiedWithItsRule() {
        FakeTarget monolith = new FakeTarget("monolith").on("loan.create", 201, "{\"loanId\":\"M-1\"}");
        FakeTarget services = new FakeTarget("services").on("loan.create", 201, "{\"loanId\":\"S-1\",\"currency\":\"USD\"}");

        ScenarioResult result = runner.run(scenario(create()), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(result.steps().getFirst().differences().getFirst().ruleId()).isEqualTo("INT-CURRENCY");
    }

    @Test
    void missingServiceRouteMakesTheScenarioNotRunnableAndStopsIt() {
        FakeTarget monolith = new FakeTarget("monolith")
                .on("loan.create", 201, "{\"loanId\":\"M-1\"}")
                .on("loan.get", 200, "{}");
        FakeTarget services = new FakeTarget("services").on("loan.get", 200, "{}");

        ScenarioResult result = runner.run(scenario(create(), get()), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.NOT_RUNNABLE);
        assertThat(result.steps()).hasSize(1);
        assertThat(result.note()).contains("no route for loan.create");
    }

    @Test
    void failedCaptureOnServiceSideIsARegressionAndStopsTheScenario() {
        FakeTarget monolith = new FakeTarget("monolith")
                .on("loan.create", 201, "{\"loanId\":\"M-1\"}")
                .on("loan.get", 200, "{}");
        FakeTarget services = new FakeTarget("services")
                .on("loan.create", 201, "{\"id\":\"S-1\"}")
                .on("loan.get", 200, "{}");

        ScenarioResult result = runner.run(scenario(create(), get()), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(result.note()).contains("loanId");
        assertThat(services.calls).hasSize(1);
    }

    @Test
    void oracleNotMeetingTheCatalogExpectationIsFlagged() {
        Step expecting = new Step("create", "loan.create", "banker", Map.of(), FakeTarget.json("{}"),
                Map.of(), CompareMode.STATUS_AND_BODY, List.of(), 201);
        FakeTarget monolith = new FakeTarget("monolith").on("loan.create", 500, "{}");
        FakeTarget services = new FakeTarget("services").on("loan.create", 500, "{}");

        ScenarioResult result = runner.run(scenario(expecting), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.ORACLE_MISMATCH);
        assertThat(result.note()).contains("expected 201").contains("500");
    }

    @Test
    void transportErrorOnServiceSideIsAnError() {
        FakeTarget monolith = new FakeTarget("monolith").on("loan.create", 201, "{\"loanId\":\"M\"}");
        FakeTarget services = new FakeTarget("services").on("loan.create", c -> Exchange.transportError("connection refused"));

        ScenarioResult result = runner.run(scenario(create()), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.ERROR);
        assertThat(result.note()).contains("connection refused");
    }

    @Test
    void stepLevelIgnoresAreApplied() {
        Step step = new Step("get", "loan.get", "banker", Map.of("loanId", "x"), null,
                Map.of(), CompareMode.STATUS_AND_BODY, List.of("$.updatedBy"), null);
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", 200, "{\"updatedBy\":\"a\"}");
        FakeTarget services = new FakeTarget("services").on("loan.get", 200, "{\"updatedBy\":\"b\"}");

        assertThat(runner.run(scenario(step), monolith, services).verdict()).isEqualTo(Verdict.MATCH);
    }

    @Test
    void scenarioAndStepIdsAreAvailableAsVariables() {
        Step step = new Step("reserve", "loan.get", "banker", Map.of("loanId", "${scenarioId}-${stepId}"), null,
                Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", 200, "{}");
        FakeTarget services = new FakeTarget("services").on("loan.get", 200, "{}");

        runner.run(scenario(step), monolith, services);

        assertThat(monolith.calls.getFirst().pathParams()).containsEntry("loanId", "LN-01-reserve");
    }

    @Test
    void aStepsPauseIsTakenOnceBeforeItIsPlayedOnEitherSide() {
        Step first = new Step("first", "loan.get", "banker", Map.of("loanId", "a"), null,
                Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);
        Step later = new Step("later", "loan.get", "banker", Map.of("loanId", "b"), null, Map.of(),
                CompareMode.STATUS_AND_BODY, List.of(), null, null, null, null, 2500L);
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", 200, "{}");
        FakeTarget services = new FakeTarget("services").on("loan.get", 200, "{}");
        List<String> log = new java.util.ArrayList<>();
        ScenarioRunner pausing = runner.withPause(ms -> log.add(ms + "ms after " + monolith.calls.size() + "/"
                + services.calls.size() + " calls"));

        ScenarioResult result = pausing.run(scenario(first, later), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(log).containsExactly("2500ms after 1/1 calls");
        assertThat(first.pauseMs()).isZero();
    }

    @Test
    void consentExpirySoonIsThirtySecondsAfterEachScenarioStartsWhateverRanBefore() {
        // LP-09-D13: a consent that expires during its own scenario, independent of run order and earlier scenarios
        Step step = new Step("consent", "loan.get", "banker", Map.of("loanId", "${consentExpirySoon}"), null,
                Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", 200, "{}");
        FakeTarget services = new FakeTarget("services").on("loan.get", 200, "{}");
        java.util.Iterator<java.time.Instant> starts = List.of(java.time.Instant.parse("2026-10-10T10:00:00Z"),
                java.time.Instant.parse("2026-10-10T10:07:00Z")).iterator();
        ScenarioRunner clocked = runner.withClock(starts::next);

        clocked.run(scenario(step), monolith, services);
        clocked.run(scenario(step), monolith, services);

        assertThat(monolith.calls).extracting(c -> c.pathParams().get("loanId"))
                .containsExactly("2026-10-10T10:00:30Z", "2026-10-10T10:07:30Z");
        assertThat(services.calls).extracting(c -> c.pathParams().get("loanId"))
                .containsExactly("2026-10-10T10:00:30Z", "2026-10-10T10:07:30Z");
    }

    /**
     * Live run 2026-10-17, LP-09-D13: the consent service stores expiresAt in a timestamptz(6) and answers the
     * nanoseconds it was sent, so a read-back of a nanosecond expiry disagreed with the create's own answer
     * (STATE_NOT_PERSISTED on a value only the harness had invented). The seeded expiry is a whole second.
     */
    @Test
    void consentExpirySoonIsAWholeSecondWhateverTheClockSays() {
        Step step = new Step("consent", "loan.get", "banker", Map.of("loanId", "${consentExpirySoon}"), null,
                Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", 200, "{}");
        FakeTarget services = new FakeTarget("services").on("loan.get", 200, "{}");
        ScenarioRunner clocked = runner.withClock(() -> java.time.Instant.parse("2026-10-17T19:51:45.920790572Z"));

        clocked.run(scenario(step), monolith, services);

        assertThat(monolith.calls.getFirst().pathParams()).containsEntry("loanId", "2026-10-17T19:52:15Z");
        assertThat(services.calls.getFirst().pathParams()).containsEntry("loanId", "2026-10-17T19:52:15Z");
    }

    @Test
    void anExplicitConsentExpirySoonRunVariableWins() {
        Step step = new Step("consent", "loan.get", "banker", Map.of("loanId", "${consentExpirySoon}"), null,
                Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", 200, "{}");
        FakeTarget services = new FakeTarget("services").on("loan.get", 200, "{}");
        ScenarioRunner fixed = new ScenarioRunner(new DifferenceClassifier(List.of()), List.of(),
                Map.of("consentExpirySoon", "2027-01-01T00:00:00Z"));

        fixed.run(scenario(step), monolith, services);

        assertThat(monolith.calls.getFirst().pathParams()).containsEntry("loanId", "2027-01-01T00:00:00Z");
    }

    @Test
    void aStatusRuleSeesTheServiceBodySoItCanPinTheRefusal() {
        IntentionalDifference rule = new IntentionalDifference("INT-REFUSED", "refused", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-01"), List.of(),
                        Set.of(DifferenceKind.STATUS), List.of(), "200", "422",
                        Map.of("$.code", List.of("\"REFUSED\""))));
        ScenarioRunner pinned = new ScenarioRunner(new DifferenceClassifier(List.of(rule)), List.of(), Map.of());
        Step step = new Step("release", "loan.get", "banker", Map.of("loanId", "a"), null,
                Map.of(), CompareMode.STATUS_AND_BODY, List.of(), null);
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", 200, "{}");

        assertThat(pinned.run(scenario(step), monolith,
                new FakeTarget("services").on("loan.get", 422, "{\"code\":\"REFUSED\"}")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(pinned.run(scenario(step), monolith,
                new FakeTarget("services").on("loan.get", 422, "{\"code\":\"OTHER\"}")).verdict())
                .isEqualTo(Verdict.REGRESSION);
    }

    private static Step uniformStep(String id, String loanId, String sameAs) {
        return new Step(id, "loan.get", "tpp", Map.of("loanId", loanId), null, Map.of(), CompareMode.STATUS_ONLY,
                List.of(), null, null, null, null, 0L, sameAs);
    }

    @Test
    void aStepThatMustAnswerLikeAnEarlierOneIsARegressionWhenTheServiceBodiesDiffer() {
        // ADR-025 item 5: an unknown id and another TPP's id get one fixed answer; the monolith may differ freely
        Step unknown = uniformStep("unknown", "nope", null);
        Step other = uniformStep("other-tpp", "theirs", "unknown");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", c -> "nope".equals(c.pathParams().get("loanId"))
                ? Exchange.of(404, null) : Exchange.of(404, FakeTarget.json("{\"message\":\"Consent participant mismatch\"}")));
        FakeTarget services = new FakeTarget("services").on("loan.get", c -> "nope".equals(c.pathParams().get("loanId"))
                ? Exchange.of(404, FakeTarget.json("{\"message\":\"Consent not found\"}"))
                : Exchange.of(404, FakeTarget.json("{\"message\":\"Consent belongs to TPP-001\"}")));

        ScenarioResult result = runner.run(scenario(unknown, other), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(result.steps().get(1).differences()).singleElement().satisfies(c -> {
            assertThat(c.difference().kind()).isEqualTo(DifferenceKind.NOT_UNIFORM);
            assertThat(c.difference().path()).isEqualTo("sameAs:unknown");
        });
    }

    @Test
    void aRuledStatusChangeDoesNotHideTwoAnswersThatDifferByOneField() {
        // the UNIFORM-404 rules accept 403 -> 404 with code and message pinned; an extra field on one branch
        // would still tell the caller which accounts exist, so sameAs reports it and no rule can accept it
        IntentionalDifference rule = new IntentionalDifference("INT-UNIFORM-404", "uniform", "o", "d",
                new IntentionalDifference.Approval(IntentionalDifference.Approval.State.PROPOSED, null, null),
                new IntentionalDifference.Match(List.of(), List.of(), List.of("LN-01"), List.of(),
                        Set.of(DifferenceKind.STATUS), List.of(), "403", "404",
                        Map.of("$.code", List.of("\"NOT_FOUND\""), "$.message", List.of("\"Account not found\""))));
        ScenarioRunner pinned = new ScenarioRunner(new DifferenceClassifier(List.of(rule)), List.of(), Map.of());
        Step outside = uniformStep("account-not-in-consent", "theirs", null);
        Step unknown = uniformStep("unknown-account", "nope", "account-not-in-consent");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", 403, "{\"message\":\"Forbidden\"}");
        FakeTarget services = new FakeTarget("services").on("loan.get", c -> "nope".equals(c.pathParams().get("loanId"))
                ? Exchange.of(404, FakeTarget.json("{\"code\":\"NOT_FOUND\",\"message\":\"Account not found\",\"known\":false}"))
                : Exchange.of(404, FakeTarget.json("{\"code\":\"NOT_FOUND\",\"message\":\"Account not found\"}")));

        ScenarioResult result = pinned.run(scenario(outside, unknown), monolith, services);

        assertThat(result.steps().get(0).verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(result.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(result.steps().get(1).differences())
                .anySatisfy(c -> {
                    assertThat(c.difference().kind()).isEqualTo(DifferenceKind.NOT_UNIFORM);
                    assertThat(c.difference().path()).isEqualTo("sameAs:account-not-in-consent");
                    assertThat(c.verdict()).isEqualTo(Verdict.REGRESSION);
                });
    }

    @Test
    void selfParityRunsSkipTheUniformAnswerCheck() {
        Step unknown = uniformStep("unknown", "nope", null);
        Step other = uniformStep("other-tpp", "theirs", "unknown");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", c -> "nope".equals(c.pathParams().get("loanId"))
                ? Exchange.of(404, null) : Exchange.of(404, FakeTarget.json("{\"message\":\"mismatch\"}")));
        FakeTarget copy = new FakeTarget("copy").on("loan.get", c -> "nope".equals(c.pathParams().get("loanId"))
                ? Exchange.of(404, null) : Exchange.of(404, FakeTarget.json("{\"message\":\"mismatch\"}")));

        assertThat(runner.withoutUniformChecks().run(scenario(unknown, other), monolith, copy).verdict())
                .isEqualTo(Verdict.MATCH);
    }

    @Test
    void aStepThatAnswersExactlyLikeTheNamedStepMatches() {
        Step unknown = uniformStep("unknown", "nope", null);
        Step other = uniformStep("other-tpp", "theirs", "unknown");
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", 404, null);
        FakeTarget services = new FakeTarget("services").on("loan.get", 404, "{\"message\":\"Consent not found\"}");

        assertThat(runner.run(scenario(unknown, other), monolith, services).verdict()).isEqualTo(Verdict.MATCH);
    }

    private static Step ofStep(String id, Map<String, String> headers, Map<String, String> query,
                               Map<String, String> captures, List<String> compareHeaders) {
        return new Step(id, "of.list", "tpp", Map.of(), null, captures, CompareMode.STATUS_AND_BODY, List.of(), null,
                headers, query, compareHeaders);
    }

    @Test
    void stepHeadersAndQueryAreRenderedPerTargetAndHeadersCanBeCaptured() {
        Step first = ofStep("first", Map.of("X-Consent-ID", "${customerId}-consent"), Map.of("page", "1"),
                Map.of("etag", "header:ETag"), List.of());
        Step second = ofStep("second", Map.of("If-None-Match", "${etag}"), Map.of(), Map.of(), List.of());
        FakeTarget monolith = new FakeTarget("monolith").on("of.list", c -> c.extras().headers().containsKey("If-None-Match")
                ? new Exchange(true, null, 304, null, null, Map.of())
                : new Exchange(true, null, 200, FakeTarget.json("{\"n\":1}"), null, Map.of("ETag", List.of("\"m\""))));
        FakeTarget services = new FakeTarget("services").on("of.list", c -> c.extras().headers().containsKey("If-None-Match")
                ? new Exchange(true, null, 304, null, null, Map.of())
                : new Exchange(true, null, 200, FakeTarget.json("{\"n\":1}"), null, Map.of("etag", List.of("\"s\""))));

        ScenarioResult result = runner.run(scenario(first, second), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(monolith.calls.getFirst().extras().headers()).containsEntry("X-Consent-ID", "C-1-consent");
        assertThat(monolith.calls.getFirst().extras().query()).containsEntry("page", "1");
        assertThat(monolith.calls.get(1).extras().headers()).containsEntry("If-None-Match", "\"m\"");
        assertThat(services.calls.get(1).extras().headers()).containsEntry("If-None-Match", "\"s\"");
    }

    @Test
    void missingHeaderCaptureOnTheServiceSideIsARegression() {
        Step first = ofStep("first", Map.of(), Map.of(), Map.of("etag", "header:ETag"), List.of());
        FakeTarget monolith = new FakeTarget("monolith").on("of.list", c ->
                new Exchange(true, null, 200, FakeTarget.json("{}"), null, Map.of("ETag", List.of("\"m\""))));
        FakeTarget services = new FakeTarget("services").on("of.list", 200, "{}");

        ScenarioResult result = runner.run(scenario(first), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(result.note()).contains("header:ETag");
    }

    @Test
    void listedResponseHeadersAreCompared() {
        Step step = ofStep("balances", Map.of(), Map.of(), Map.of(), List.of("X-OF-Entitlement"));
        FakeTarget monolith = new FakeTarget("monolith").on("of.list", c ->
                new Exchange(true, null, 200, FakeTarget.json("{}"), null, Map.of("X-OF-Entitlement", List.of("FULL"))));
        FakeTarget services = new FakeTarget("services").on("of.list", c ->
                new Exchange(true, null, 200, FakeTarget.json("{}"), null, Map.of("x-of-entitlement", List.of("RESTRICTED"))));

        ScenarioResult result = runner.run(scenario(step), monolith, services);

        assertThat(result.verdict()).isEqualTo(Verdict.REGRESSION);
        assertThat(result.steps().getFirst().differences())
                .extracting(c -> c.difference().path())
                .containsExactly("$headers.X-OF-Entitlement");
    }

    @Test
    void unorderedArraysCompareAsSets() {
        ScenarioRunner sets = new ScenarioRunner(new DifferenceClassifier(List.of()), List.of(), List.of(),
                List.of("$.scopes"), Map.of());
        Step step = new Step("get", "loan.get", "banker", Map.of(), null, Map.of(), CompareMode.STATUS_AND_BODY,
                List.of(), null);
        FakeTarget monolith = new FakeTarget("monolith").on("loan.get", 200, "{\"scopes\":[\"B\",\"A\"]}");
        FakeTarget services = new FakeTarget("services").on("loan.get", 200, "{\"scopes\":[\"A\",\"B\"]}");

        assertThat(sets.run(scenario(step), monolith, services).verdict()).isEqualTo(Verdict.MATCH);
    }

    /** Review B1: a scenario that plays no step compared nothing; it must never be a MATCH. */
    @Test
    void aScenarioWithoutStepsIsNotRunnableAndComparedNothing() {
        ScenarioResult result = runner.run(scenario(), new FakeTarget("monolith"), new FakeTarget("services"));

        assertThat(result.verdict()).isEqualTo(Verdict.NOT_RUNNABLE);
        assertThat(result.note()).contains("no step");
        assertThat(result.coverage().events().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(result.coverage().state().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
    }
}
