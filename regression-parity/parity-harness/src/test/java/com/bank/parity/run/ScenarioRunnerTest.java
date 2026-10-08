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
}
