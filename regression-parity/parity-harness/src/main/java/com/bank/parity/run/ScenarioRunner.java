package com.bank.parity.run;

import com.bank.parity.classify.Classified;
import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.DifferenceContext;
import com.bank.parity.classify.Verdict;
import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.compare.ResponseComparator;
import com.bank.parity.json.JsonNormalizer;
import com.bank.parity.json.JsonPaths;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.Step;
import com.bank.parity.scenario.Templates;
import com.bank.parity.target.Exchange;
import com.bank.parity.target.RequestExtras;
import com.bank.parity.target.Target;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Plays a scenario step by step against the oracle (monolith) and the candidate (services). Each target
 * keeps its own variables, so generated ids flow independently and are compared symbolically.
 */
public final class ScenarioRunner {

    private final DifferenceClassifier classifier;
    private final List<String> globalIgnores;
    private final List<String> globalMasks;
    private final List<String> unordered;
    private final Map<String, String> runVariables;
    private final ResponseComparator comparator = new ResponseComparator();
    private static final String HEADER_CAPTURE = "header:";
    private final java.util.function.LongConsumer pause;
    private final boolean uniformChecks;
    private final java.util.function.Supplier<java.time.Instant> now;

    /**
     * @param runVariables variables seeded into both targets (run id, currency, seed customer ids...)
     */
    public ScenarioRunner(DifferenceClassifier classifier, List<String> globalIgnores, Map<String, String> runVariables) {
        this(classifier, globalIgnores, List.of(), runVariables);
    }

    public ScenarioRunner(DifferenceClassifier classifier, List<String> globalIgnores, List<String> globalMasks,
                          Map<String, String> runVariables) {
        this(classifier, globalIgnores, globalMasks, List.of(), runVariables);
    }

    /** @param unordered array paths compared as sets (order ignored) */
    public ScenarioRunner(DifferenceClassifier classifier, List<String> globalIgnores, List<String> globalMasks,
                          List<String> unordered, Map<String, String> runVariables) {
        this(classifier, globalIgnores, globalMasks, unordered, runVariables, ScenarioRunner::sleep, true,
                java.time.Instant::now);
    }

    private ScenarioRunner(DifferenceClassifier classifier, List<String> globalIgnores, List<String> globalMasks,
                           List<String> unordered, Map<String, String> runVariables,
                           java.util.function.LongConsumer pause, boolean uniformChecks,
                           java.util.function.Supplier<java.time.Instant> now) {
        this.pause = pause;
        this.now = now;
        this.uniformChecks = uniformChecks;
        this.classifier = classifier;
        this.unordered = List.copyOf(unordered);
        this.globalIgnores = List.copyOf(globalIgnores);
        this.globalMasks = List.copyOf(globalMasks);
        this.runVariables = Map.copyOf(runVariables);
    }

    /** The same runner, waiting through {@code pause} instead of sleeping (tests). */
    ScenarioRunner withPause(java.util.function.LongConsumer pause) {
        return new ScenarioRunner(classifier, globalIgnores, globalMasks, unordered, runVariables, pause, uniformChecks, now);
    }

    /** The same runner, reading each scenario's start from {@code now} (tests). */
    ScenarioRunner withClock(java.util.function.Supplier<java.time.Instant> now) {
        return new ScenarioRunner(classifier, globalIgnores, globalMasks, unordered, runVariables, pause, uniformChecks, now);
    }

    /**
     * The same runner without {@code sameAs} checks: only for the oracles' self-parity runs, where the "service"
     * side is a copy of the monolith, which never promised one answer for unknown and other-TPP ids.
     */
    public ScenarioRunner withoutUniformChecks() {
        return new ScenarioRunner(classifier, globalIgnores, globalMasks, unordered, runVariables, pause, false, now);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted during a step pause", e);
        }
    }

    public ScenarioResult run(Scenario scenario, Target monolith, Target services) {
        java.time.Instant start = now.get();
        Map<String, JsonNode> mVars = seed(scenario, start);
        Map<String, JsonNode> sVars = seed(scenario, start);
        Map<String, String> mCaptured = new LinkedHashMap<>();
        Map<String, String> sCaptured = new LinkedHashMap<>();
        List<StepResult> steps = new ArrayList<>();
        Map<String, String> serviceAnswers = new LinkedHashMap<>();
        Verdict verdict = Verdict.MATCH;

        for (Step step : scenario.steps()) {
            if (step.pauseMs() > 0) {
                pause.accept(step.pauseMs());
            }
            mVars.put("stepId", JsonNodeFactory.instance.textNode(step.id()));
            sVars.put("stepId", JsonNodeFactory.instance.textNode(step.id()));
            Exchange m;
            Exchange s;
            try {
                m = play(monolith, step, mVars);
            } catch (IllegalArgumentException e) {
                return done(scenario, Verdict.ORACLE_MISMATCH.worst(verdict), steps,
                        step.id() + ": monolith side cannot render step: " + e.getMessage());
            }
            if (!m.runnable()) {
                return done(scenario, verdict.worst(Verdict.NOT_RUNNABLE), steps, step.id() + ": " + m.notRunnableReason());
            }
            if (m.transportError() != null) {
                return done(scenario, Verdict.ERROR, steps, step.id() + ": monolith " + m.transportError());
            }
            try {
                s = play(services, step, sVars);
            } catch (IllegalArgumentException e) {
                return done(scenario, Verdict.REGRESSION.worst(verdict), steps,
                        step.id() + ": services side cannot render step: " + e.getMessage());
            }
            if (!s.runnable()) {
                steps.add(new StepResult(step.id(), step.operation(), m.status(), 0, List.of(), Verdict.NOT_RUNNABLE));
                return done(scenario, verdict.worst(Verdict.NOT_RUNNABLE), steps, step.id() + ": " + s.notRunnableReason());
            }
            if (s.transportError() != null) {
                return done(scenario, Verdict.ERROR, steps, step.id() + ": services " + s.transportError());
            }
            if (step.expectStatus() != null && step.expectStatus() != m.status()) {
                steps.add(new StepResult(step.id(), step.operation(), m.status(), s.status(), List.of(), Verdict.ORACLE_MISMATCH));
                return done(scenario, Verdict.ORACLE_MISMATCH, steps, step.id() + ": catalog expected " + step.expectStatus()
                        + " from the monolith but got " + m.status() + " " + compact(m.body()));
            }

            String mFail = capture(step, m, mVars, mCaptured);
            String sFail = capture(step, s, sVars, sCaptured);

            List<String> ignores = new ArrayList<>(globalIgnores);
            ignores.addAll(step.ignore());
            JsonNode mBody = new JsonNormalizer(ignores, globalMasks, unordered, mCaptured).normalize(m.body());
            JsonNode sBody = new JsonNormalizer(ignores, globalMasks, unordered, sCaptured).normalize(s.body());
            List<Classified> classified = new ArrayList<>();
            Verdict stepVerdict = Verdict.MATCH;
            List<Difference> differences = new ArrayList<>(
                    comparator.compare(m.status(), mBody, s.status(), sBody, step.compare()));
            differences.addAll(headerDifferences(step, m, s));
            String serviceAnswer = s.status() + " " + (sBody == null ? "" : sBody.toString());
            serviceAnswers.put(step.id(), serviceAnswer);
            if (uniformChecks && step.sameAs() != null && !serviceAnswer.equals(serviceAnswers.get(step.sameAs()))) {
                differences.add(new Difference("sameAs:" + step.sameAs(), DifferenceKind.NOT_UNIFORM,
                        serviceAnswers.get(step.sameAs()), serviceAnswer));
            }
            for (Difference d : differences) {
                Classified c = classifier.classify(new DifferenceContext(scenario.id(), scenario.tags(), step.operation(), step.id(), sBody), d);
                classified.add(c);
                stepVerdict = stepVerdict.worst(c.verdict());
            }
            steps.add(new StepResult(step.id(), step.operation(), m.status(), s.status(), classified, stepVerdict));
            verdict = verdict.worst(stepVerdict);

            if (mFail != null) {
                return done(scenario, verdict.worst(Verdict.ORACLE_MISMATCH), steps,
                        step.id() + ": monolith response has no " + mFail);
            }
            if (sFail != null) {
                return done(scenario, verdict.worst(Verdict.REGRESSION), steps,
                        step.id() + ": services response has no " + sFail);
            }
        }
        return done(scenario, verdict, steps, null);
    }

    private Map<String, JsonNode> seed(Scenario scenario, java.time.Instant start) {
        Map<String, JsonNode> vars = new HashMap<>();
        runVariables.forEach((k, v) -> vars.put(k, JsonNodeFactory.instance.textNode(v)));
        vars.put("scenarioId", JsonNodeFactory.instance.textNode(scenario.id()));
        // a consent that expires during this scenario (LP-09-D13), timed from its own start, not the run's
        vars.putIfAbsent("consentExpirySoon", JsonNodeFactory.instance.textNode(start.plusSeconds(30).toString()));
        return vars;
    }

    private static Exchange play(Target target, Step step, Map<String, JsonNode> vars) {
        Map<String, String> params = new LinkedHashMap<>();
        step.pathParams().forEach((k, v) -> params.put(k, Templates.renderText(v, vars)));
        JsonNode body = Templates.render(step.body(), vars);
        RequestExtras extras = new RequestExtras(renderAll(step.headers(), vars), renderAll(step.query(), vars));
        return target.execute(step.operation(), step.actor(), params, body, vars, extras);
    }

    private static Map<String, String> renderAll(Map<String, String> templates, Map<String, JsonNode> vars) {
        Map<String, String> out = new LinkedHashMap<>();
        templates.forEach((k, v) -> out.put(k, Templates.renderText(v, vars)));
        return out;
    }

    /** Listed response headers, compared by value (names case-insensitive); captured ids are not substituted. */
    private static List<Difference> headerDifferences(Step step, Exchange m, Exchange s) {
        List<Difference> out = new ArrayList<>();
        for (String name : step.compareHeaders()) {
            String mv = m.header(name).orElse(null);
            String sv = s.header(name).orElse(null);
            if (Objects.equals(mv, sv)) {
                continue;
            }
            DifferenceKind kind = mv == null ? DifferenceKind.ADDED_IN_SERVICE
                    : sv == null ? DifferenceKind.MISSING_IN_SERVICE : DifferenceKind.VALUE;
            out.add(new Difference("$headers." + name, kind, mv, sv));
        }
        return out;
    }

    /** @return the first variable that could not be captured, or null */
    private static String capture(Step step, Exchange ex, Map<String, JsonNode> vars, Map<String, String> captured) {
        for (Map.Entry<String, String> c : step.captures().entrySet()) {
            Optional<JsonNode> value = c.getValue().startsWith(HEADER_CAPTURE)
                    ? ex.header(c.getValue().substring(HEADER_CAPTURE.length()).trim())
                            .map(v -> (JsonNode) JsonNodeFactory.instance.textNode(v))
                    : JsonPaths.read(ex.body(), c.getValue());
            if (value.isEmpty() || value.get().isNull()) {
                return c.getKey() + " at " + c.getValue();
            }
            vars.put(c.getKey(), value.get());
            captured.put(c.getKey(), value.get().asText());
        }
        return null;
    }

    private static ScenarioResult done(Scenario scenario, Verdict verdict, List<StepResult> steps, String note) {
        return new ScenarioResult(scenario.id(), scenario.context(), scenario.title(), scenario.alignmentRow(),
                verdict, steps, note);
    }

    private static String compact(JsonNode body) {
        if (body == null) {
            return "";
        }
        String text = body.toString();
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }
}
