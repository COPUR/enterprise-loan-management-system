package com.bank.parity.run;

import com.bank.parity.classify.Classified;
import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.DifferenceContext;
import com.bank.parity.classify.Verdict;
import com.bank.parity.compare.CompareMode;
import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.compare.ResponseComparator;
import com.bank.parity.events.EventComparator;
import com.bank.parity.events.EventMapping;
import com.bank.parity.events.EventSource;
import com.bank.parity.events.NeutralEvent;
import com.bank.parity.events.Origin;
import com.bank.parity.events.RecordedEvent;
import com.bank.parity.events.Watermark;
import com.bank.parity.json.JsonNormalizer;
import com.bank.parity.json.JsonPaths;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.Step;
import com.bank.parity.scenario.Templates;
import com.bank.parity.state.ReadBackTable;
import com.bank.parity.target.Exchange;
import com.bank.parity.target.RequestExtras;
import com.bank.parity.target.Target;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Plays a scenario step by step against the oracle (monolith) and the candidate (services). Each target
 * keeps its own variables, so generated ids flow independently and are compared symbolically.
 *
 * <p>With {@link #withEvents} the runner also takes each side's event watermark before the first step (before its
 * {@code pauseMs}, so what a scheduled processor writes while the harness waits is in that step's window), reads
 * the window after each step (polling until two reads agree or the settle time passes) and starts the next step's
 * window exactly where that settled read ended (not at a fresh watermark: an event committed between the read and
 * the next window is in the next window, never in none), maps both windows through events.yaml and classifies the
 * differences on the step (ADR-029 section 2.3). After the last step the settled scenario-end window is compared the same way under the step id
 * {@code ~end}, where the scenario's own {@code expectServiceEvents} (a count over every window) is checked; a
 * step's {@code expectServiceEvents} is checked against its window. With {@link #withReadBack} a step whose two
 * statuses are 2xx and whose operation has a read-back entry is followed by a {@code <stepId>~state} step: each
 * side's read is compared with that side's own command response on the paths both bodies share; a mismatch is
 * {@link DifferenceKind#STATE_NOT_PERSISTED}, a REGRESSION on the services side and ORACLE_MISMATCH on the
 * monolith side. What was and was not compared is reported as the result's {@link Coverage}.
 */
public final class ScenarioRunner {

    private final DifferenceClassifier classifier;
    private final List<String> globalIgnores;
    private final List<String> globalMasks;
    private final List<String> unordered;
    private final Map<String, String> runVariables;
    private final ResponseComparator comparator = new ResponseComparator();
    private final EventComparator eventComparator = new EventComparator();
    private static final String HEADER_CAPTURE = "header:";
    /** The events basis of a scenario whose monolith recorded nothing (ParityReport folds it beside a real basis). */
    static final String MONOLITH_EMITS_NONE = "monolith emits none";
    /** The pseudo step the settled scenario-end event window is reported under (review round 12, M3). */
    public static final String END_STEP = "~end";
    static final String END_OPERATION = "(scenario end window)";
    private static final long POLL_MS = 100L;
    private final java.util.function.LongConsumer pause;
    private final boolean uniformChecks;
    private final java.util.function.Supplier<java.time.Instant> now;
    private final Events events;
    private final ReadBackTable readBack;

    /** The event comparison of a run: both sides' sources and how long a step waits for them to settle. */
    private record Events(EventMapping mapping, EventSource monolith, EventSource services, long settleMs) {
    }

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
                java.time.Instant::now, null, null);
    }

    private ScenarioRunner(DifferenceClassifier classifier, List<String> globalIgnores, List<String> globalMasks,
                           List<String> unordered, Map<String, String> runVariables,
                           java.util.function.LongConsumer pause, boolean uniformChecks,
                           java.util.function.Supplier<java.time.Instant> now, Events events, ReadBackTable readBack) {
        this.pause = pause;
        this.now = now;
        this.uniformChecks = uniformChecks;
        this.classifier = classifier;
        this.unordered = List.copyOf(unordered);
        this.globalIgnores = List.copyOf(globalIgnores);
        this.globalMasks = List.copyOf(globalMasks);
        this.runVariables = Map.copyOf(runVariables);
        this.events = events;
        this.readBack = readBack;
    }

    /** The same runner, waiting through {@code pause} instead of sleeping (tests). */
    ScenarioRunner withPause(java.util.function.LongConsumer pause) {
        return new ScenarioRunner(classifier, globalIgnores, globalMasks, unordered, runVariables, pause, uniformChecks, now,
                events, readBack);
    }

    /** The same runner, reading each scenario's start from {@code now} (tests). */
    ScenarioRunner withClock(java.util.function.Supplier<java.time.Instant> now) {
        return new ScenarioRunner(classifier, globalIgnores, globalMasks, unordered, runVariables, pause, uniformChecks, now,
                events, readBack);
    }

    /**
     * The same runner without the checks that belong to a real services side: only for the oracles' self-parity
     * runs, where the "service" side is a copy of the monolith. Off are the {@code sameAs} checks (the monolith
     * never promised one answer for unknown and other-TPP ids), the {@code expectServiceEvents} expectations (the
     * copy writes the monolith's events, and events.yaml's self-parity mapping has no service-only name), and the
     * services-side read-back ignores: the monolith's own apply to both copies. Package-private: reachable from
     * the test fixture {@code SelfParity} only, never from the CLI (round-12 re-check, r5).
     */
    ScenarioRunner withoutUniformChecks() {
        return new ScenarioRunner(classifier, globalIgnores, globalMasks, unordered, runVariables, pause, false, now,
                events, readBack);
    }

    /**
     * The same runner comparing domain events per step (ADR-029 section 2.3) for the contexts {@code mapping}
     * lists, from the monolith's and the services' recordings.
     *
     * @param settleMs how long a step keeps polling for late events after two reads disagree
     */
    public ScenarioRunner withEvents(EventMapping mapping, EventSource monolith, EventSource services, long settleMs) {
        if (settleMs < 0) {
            throw new IllegalArgumentException("settleMs must not be negative");
        }
        return new ScenarioRunner(classifier, globalIgnores, globalMasks, unordered, runVariables, pause, uniformChecks, now,
                new Events(Objects.requireNonNull(mapping), Objects.requireNonNull(monolith), Objects.requireNonNull(services),
                        settleMs), readBack);
    }

    /** The same runner reading each side's stored state back after a 2xx money-moving command (section 3). */
    public ScenarioRunner withReadBack(ReadBackTable table) {
        return new ScenarioRunner(classifier, globalIgnores, globalMasks, unordered, runVariables, pause, uniformChecks, now,
                events, table);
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
        return new Execution(scenario, monolith, services).run();
    }

    /** One scenario's run: the per-side variables, the steps so far and what the coverage facets have seen. */
    private final class Execution {

        private final Scenario scenario;
        private final Target monolith;
        private final Target services;
        private final Map<String, JsonNode> mVars;
        private final Map<String, JsonNode> sVars;
        private final Map<String, String> mCaptured = new LinkedHashMap<>();
        private final Map<String, String> sCaptured = new LinkedHashMap<>();
        private final List<StepResult> steps = new ArrayList<>();
        private final Map<String, String> serviceAnswers = new LinkedHashMap<>();
        private Verdict verdict = Verdict.MATCH;
        // events facet: a null reason means the windows are being compared
        private final String eventsReason;
        private final Set<String> observedBases = new LinkedHashSet<>();
        // state facet (review M1): writes seen, writes the table has no read-back for, read-backs played
        private boolean anyWrite;
        private final Set<String> writesWithoutReadBack = new LinkedHashSet<>();
        private boolean anyReadBackPlayed;
        private final List<String> stateProblems = new ArrayList<>();
        /** Operations read back on one side only, as "operation: side side only", each once (round 12) */
        private final Set<String> oneSided = new LinkedHashSet<>();
        // the last normalised read-back per side and read (operation plus rendered path), for replay steps
        private final Map<String, JsonNode> mLastReadBack = new HashMap<>();
        private final Map<String, JsonNode> sLastReadBack = new HashMap<>();

        // the monolith's recording for this scenario's context: the oracle recorder, or nothing at all for a context
        // events.yaml declares monolithEmitsNone (the open-finance oracle has no event class to record)
        private final EventSource monolithEvents;
        // where the next window starts on each side: taken before the first step's pause, then where each settled
        // read ended, so the windows chain without a gap a pause, a read-back or the read itself could fall into
        private Watermark mMark;
        private Watermark sMark;
        /** What the services side wrote over every window so far, per neutral name (the scenario's expectation). */
        private final Map<String, Integer> serviceTotals = new LinkedHashMap<>();

        Execution(Scenario scenario, Target monolith, Target services) {
            this.scenario = scenario;
            this.monolith = monolith;
            this.services = services;
            java.time.Instant start = now.get();
            this.mVars = seed(scenario, start);
            this.sVars = seed(scenario, start);
            this.eventsReason = eventsReason(scenario);
            this.monolithEvents = events == null ? null
                    : events.mapping().monolithEmitsNone(scenario.context()) ? EventSource.empty(MONOLITH_EMITS_NONE) : events.monolith();
        }

        ScenarioResult run() {
            if (scenario.steps().isEmpty()) {
                // nothing played is nothing compared: never a MATCH (review B1)
                return finish(Verdict.NOT_RUNNABLE, "no step to play: the scenario compared nothing");
            }
            if (eventsReason == null) {
                String unknown = uniformChecks ? unknownExpectedEvents() : null;
                if (unknown != null) {
                    return finish(Verdict.ERROR, unknown);
                }
                String markError = takeMarks(scenario.steps().getFirst().id());
                if (markError != null) {
                    return finish(Verdict.ERROR, markError);
                }
            }
            for (Step step : scenario.steps()) {
                if (step.pauseMs() > 0) {
                    pause.accept(step.pauseMs());
                }
                mVars.put("stepId", JsonNodeFactory.instance.textNode(step.id()));
                sVars.put("stepId", JsonNodeFactory.instance.textNode(step.id()));
                noteWrite(step);
                Exchange m;
                Exchange s;
                try {
                    m = play(monolith, step, mVars);
                } catch (IllegalArgumentException e) {
                    return finish(Verdict.ORACLE_MISMATCH.worst(verdict),
                            step.id() + ": monolith side cannot render step: " + e.getMessage());
                }
                if (!m.runnable()) {
                    return finish(verdict.worst(Verdict.NOT_RUNNABLE), step.id() + ": " + m.notRunnableReason());
                }
                if (m.transportError() != null) {
                    return finish(Verdict.ERROR, step.id() + ": monolith " + m.transportError());
                }
                try {
                    s = play(services, step, sVars);
                } catch (IllegalArgumentException e) {
                    return finish(Verdict.REGRESSION.worst(verdict),
                            step.id() + ": services side cannot render step: " + e.getMessage());
                }
                if (!s.runnable()) {
                    steps.add(new StepResult(step.id(), step.operation(), m.status(), 0, List.of(), Verdict.NOT_RUNNABLE));
                    return finish(verdict.worst(Verdict.NOT_RUNNABLE), step.id() + ": " + s.notRunnableReason());
                }
                if (s.transportError() != null) {
                    return finish(Verdict.ERROR, step.id() + ": services " + s.transportError());
                }
                if (step.expectStatus() != null && step.expectStatus() != m.status()) {
                    steps.add(new StepResult(step.id(), step.operation(), m.status(), s.status(), List.of(), Verdict.ORACLE_MISMATCH));
                    return finish(Verdict.ORACLE_MISMATCH, step.id() + ": catalog expected " + step.expectStatus()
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
                if (eventsReason == null) {
                    EventMapping.Mapped mWindow;
                    EventMapping.Mapped sWindow;
                    try {
                        EventSource.Window mRead = settle(monolithEvents, mMark);
                        EventSource.Window sRead = settle(events.services(), sMark);
                        mWindow = events.mapping().map(Origin.MONOLITH, mRead.events());
                        sWindow = events.mapping().map(Origin.SERVICE, sRead.events());
                        // the next window starts where these settled reads ended (round-12 re-check, r2)
                        mMark = mRead.end();
                        sMark = sRead.end();
                    } catch (RuntimeException e) {
                        return finish(Verdict.ERROR, step.id() + ": events window: " + e.getMessage());
                    }
                    mWindow.events().forEach(e -> observedBases.add(e.basis()));
                    if (!step.expectEvents().isEmpty()) {
                        List<String> expected = new ArrayList<>(step.expectEvents());
                        List<String> actual = new ArrayList<>(mWindow.events().stream().map(NeutralEvent::name).toList());
                        expected.sort(null);
                        actual.sort(null);
                        if (!expected.equals(actual)) {
                            steps.add(new StepResult(step.id(), step.operation(), m.status(), s.status(), List.of(), Verdict.ORACLE_MISMATCH));
                            return finish(Verdict.ORACLE_MISMATCH, step.id() + ": catalog expected events " + step.expectEvents()
                                    + " from the monolith but got " + actual
                                    + (mWindow.unmappedTypes().isEmpty() ? "" : " and unmapped " + mWindow.unmappedTypes()));
                        }
                    }
                    // what the services side must have written in this window, whatever the monolith did (review
                    // round 12, B1): the only check where the monolith emits none, and no rule can accept a miss
                    Map<String, Integer> written = countByName(sWindow);
                    if (uniformChecks) {
                        differences.addAll(expectationDifferences(step.expectServiceEvents(), written));
                    }
                    written.forEach((name, n) -> serviceTotals.merge(name, n, Integer::sum));
                    // an event may cite the id its side answered at a masked path (no capture needed): the HTTP
                    // comparator never flags such an id, so neither does the event key or an id-valued field
                    differences.addAll(eventComparator.compare(mWindow, sWindow,
                            new JsonNormalizer(List.of(), List.of(), List.of(), eventVars(mCaptured, m.body()))::normalize,
                            new JsonNormalizer(List.of(), List.of(), List.of(), eventVars(sCaptured, s.body()))::normalize));
                }
                DifferenceContext ctx = new DifferenceContext(scenario.id(), scenario.tags(), step.operation(), step.id(), sBody);
                for (Difference d : differences) {
                    classified.add(classifier.classify(ctx, d));
                }
                acceptTheRefusingServicesSilence(classified, m.status(), s.status());
                for (Classified c : classified) {
                    stepVerdict = stepVerdict.worst(c.verdict());
                }
                // a derived migrated field that agreed is still recorded under its rule (section 1.2): never silent
                for (Map.Entry<String, String> derived : scenario.derived().entrySet()) {
                    Optional<JsonNode> value = JsonPaths.read(sBody, derived.getKey());
                    // a read that does not answer the path (customer.credit has no status) records nothing for it
                    if (value.isPresent() && differences.stream().noneMatch(d -> d.path().equals(derived.getKey()))) {
                        classified.add(new Classified(new Difference(derived.getKey(), DifferenceKind.DERIVED,
                                "derived by " + derived.getValue(), value.get().toString()), Verdict.INTENTIONAL, derived.getValue()));
                        stepVerdict = stepVerdict.worst(Verdict.INTENTIONAL);
                    }
                }
                steps.add(new StepResult(step.id(), step.operation(), m.status(), s.status(), classified, stepVerdict));
                verdict = verdict.worst(stepVerdict);

                if (mFail != null) {
                    return finish(verdict.worst(Verdict.ORACLE_MISMATCH), step.id() + ": monolith response has no " + mFail);
                }
                if (sFail != null) {
                    return finish(verdict.worst(Verdict.REGRESSION), step.id() + ": services response has no " + sFail);
                }
                String stateError = readBack(step, m, s, ignores, ctx);
                if (stateError != null) {
                    return finish(Verdict.ERROR, stateError);
                }
            }
            if (eventsReason == null) {
                String endError = endWindow();
                if (endError != null) {
                    return finish(Verdict.ERROR, endError);
                }
            }
            return finish(verdict, null);
        }

        /** @return the first expected service event name events.yaml does not map, as an error note; null when all do */
        private String unknownExpectedEvents() {
            Set<String> known = events.mapping().events().keySet();
            for (Step step : scenario.steps()) {
                for (String name : step.expectServiceEvents().keySet()) {
                    if (!known.contains(name)) {
                        return step.id() + ": expectServiceEvents names " + name + ", which events.yaml does not map";
                    }
                }
            }
            for (String name : scenario.expectServiceEvents().keySet()) {
                if (!known.contains(name)) {
                    return "scenario expectServiceEvents names " + name + ", which events.yaml does not map";
                }
            }
            return null;
        }

        /** Takes both sides' watermarks for the window that starts now. @return an ERROR note, or null */
        private String takeMarks(String stepId) {
            try {
                mMark = monolithEvents.watermark();
                sMark = events.services().watermark();
                return null;
            } catch (RuntimeException e) {
                return stepId + ": events watermark: " + e.getMessage();
            }
        }

        private static Map<String, Integer> countByName(EventMapping.Mapped window) {
            Map<String, Integer> out = new LinkedHashMap<>();
            window.events().forEach(e -> out.merge(e.name(), 1, Integer::sum));
            return out;
        }

        private static List<Difference> expectationDifferences(Map<String, Integer> expected, Map<String, Integer> written) {
            List<Difference> out = new ArrayList<>();
            expected.forEach((name, count) -> {
                int actual = written.getOrDefault(name, 0);
                if (actual != count) {
                    out.add(new Difference("$events." + name, DifferenceKind.SERVICE_EVENT_EXPECTED,
                            String.valueOf(count), String.valueOf(actual)));
                }
            });
            return out;
        }

        /**
         * The settled window after the last step, compared like a step's under {@link #END_STEP} (a rule may name
         * {@code SCENARIO/~end} in its steps or stepValues), where the scenario's own expectation is checked against
         * the totals over every window. Reported only when it has something to say.
         *
         * @return an ERROR note when a source could not be read; null otherwise
         */
        private String endWindow() {
            EventMapping.Mapped mWindow;
            EventMapping.Mapped sWindow;
            try {
                mWindow = events.mapping().map(Origin.MONOLITH, settle(monolithEvents, mMark).events());
                sWindow = events.mapping().map(Origin.SERVICE, settle(events.services(), sMark).events());
            } catch (RuntimeException e) {
                return END_STEP + ": events window: " + e.getMessage();
            }
            mWindow.events().forEach(e -> observedBases.add(e.basis()));
            Map<String, Integer> written = countByName(sWindow);
            written.forEach((name, n) -> serviceTotals.merge(name, n, Integer::sum));
            List<Difference> differences = new ArrayList<>(uniformChecks
                    ? expectationDifferences(scenario.expectServiceEvents(), serviceTotals) : List.of());
            differences.addAll(eventComparator.compare(mWindow, sWindow,
                    new JsonNormalizer(List.of(), List.of(), List.of(), eventVars(mCaptured, null))::normalize,
                    new JsonNormalizer(List.of(), List.of(), List.of(), eventVars(sCaptured, null))::normalize));
            if (differences.isEmpty()) {
                return null;
            }
            DifferenceContext ctx = new DifferenceContext(scenario.id(), scenario.tags(), null, END_STEP, null);
            List<Classified> classified = new ArrayList<>();
            Verdict stepVerdict = Verdict.MATCH;
            for (Difference d : differences) {
                Classified c = classifier.classify(ctx, d);
                classified.add(c);
                stepVerdict = stepVerdict.worst(c.verdict());
            }
            steps.add(new StepResult(END_STEP, END_OPERATION, 0, 0, classified, stepVerdict));
            verdict = verdict.worst(stepVerdict);
            return null;
        }

        /**
         * A step one rule accepts with the service refusing (non-2xx) where the monolith answered 2xx: the refusing
         * service emitted nothing, so every {@code $events.<name>} count difference whose service count is 0 is
         * classified under that same rule, and --cutover still gates on its approval. Nothing else is: an extra event
         * on the refusing side, a field difference, an unmapped type, and every count difference when both or
         * neither side refused. When the monolith refused and the service accepted, what the service emitted is
         * the service's own behaviour (re-check N1): it stays ADDITIVE until a count-pinned event rule accepts it,
         * which is the "exactly once" check a status rule could not make.
         */
        private void acceptTheRefusingServicesSilence(List<Classified> classified, int mStatus, int sStatus) {
            boolean mRefused = mStatus / 100 != 2;
            boolean sRefused = sStatus / 100 != 2;
            if (mRefused || !sRefused) {
                return;
            }
            Optional<Classified> statusRule = classified.stream()
                    .filter(c -> c.difference().kind() == DifferenceKind.STATUS && c.verdict() == Verdict.INTENTIONAL && c.ruleId() != null)
                    .findFirst();
            if (statusRule.isEmpty()) {
                return;
            }
            for (int i = 0; i < classified.size(); i++) {
                Difference d = classified.get(i).difference();
                if (classified.get(i).verdict() != Verdict.INTENTIONAL && d.kind() == DifferenceKind.MISSING_IN_SERVICE
                        && isEventCountPath(d.path())) {
                    classified.set(i, new Classified(d, Verdict.INTENTIONAL, statusRule.get().ruleId()));
                }
            }
        }

        /** {@code $events.<name>}: the per-name count difference, not a field, an index or an unmapped type. */
        private static boolean isEventCountPath(String path) {
            String prefix = "$events.";
            if (!path.startsWith(prefix) || path.startsWith(prefix + "unmapped.")) {
                return false;
            }
            String name = path.substring(prefix.length());
            return !name.isEmpty() && name.indexOf('[') < 0 && name.indexOf('.') < 0;
        }

        /** A step that moves state counts toward the facet; one the table has no read-back for is named (review M1). */
        private void noteWrite(Step step) {
            if (readBack != null && readBack.writes(step.operation())) {
                anyWrite = true;
                if (readBack.forOperation(step.operation()).isEmpty()) {
                    writesWithoutReadBack.add(step.operation());
                }
            }
        }

        /** @return an ERROR note when a read-back could not reach a target; null otherwise */
        private String readBack(Step step, Exchange m, Exchange s, List<String> ignores, DifferenceContext ctx) {
            if (readBack == null) {
                return null;
            }
            Optional<ReadBackTable.ReadBack> entry = readBack.forOperation(step.operation());
            if (entry.isEmpty()) {
                return null;
            }
            boolean mAccepted = m.status() / 100 == 2;
            boolean sAccepted = s.status() / 100 == 2;
            if (!mAccepted && !sAccepted) {
                // a write both sides refused moved nothing on either: not read back, said so in the facet
                return null;
            }
            // a write only one side accepted (a status rule explains the other's refusal) is read back on the side
            // that accepted and compared with its own answer (re-check N2); the refusing side is left alone. A side
            // the entry does not name (sides: [services] for a read the monolith has no counterpart for) is never
            // read, and the facet's basis names the operation (round 12, AC-01 journal.get)
            ReadBackTable.ReadBack rb = entry.get();
            // readSide adds the entry's own ignores to the scenario's on each side it plays
            SideRead mRead = mAccepted && rb.reads(ReadBackTable.MONOLITH)
                    ? readSide(monolith, "monolith", step, rb, m, mVars, mCaptured, ignores) : null;
            SideRead sRead = sAccepted && rb.reads(ReadBackTable.SERVICES)
                    ? readSide(services, "services", step, rb, s, sVars, sCaptured, ignores) : null;
            if (mRead == null && sRead == null) {
                // the only side the entry reads refused the write: nothing was read anywhere
                return null;
            }
            if (mRead != null && mRead.transportError() != null) {
                return step.id() + "~state: monolith " + mRead.transportError();
            }
            if (sRead != null && sRead.transportError() != null) {
                return step.id() + "~state: services " + sRead.transportError();
            }
            if (mRead != null && mRead.problem() != null) {
                stateProblems.add(mRead.problem());
            }
            if (sRead != null && sRead.problem() != null) {
                stateProblems.add(sRead.problem());
            }
            if ((mRead != null && mRead.problem() != null) || (sRead != null && sRead.problem() != null)) {
                return null;
            }
            anyReadBackPlayed = true;
            if (!rb.bothSides()) {
                oneSided.add(step.operation() + ": " + String.join(", ", rb.sides()) + " side only");
            }
            List<Difference> mDiffs = mRead == null ? List.of() : replayAware(step, mRead, mLastReadBack);
            List<Difference> sDiffs = sRead == null ? List.of() : replayAware(step, sRead, sLastReadBack);
            List<Classified> classified = new ArrayList<>();
            Verdict stepVerdict = Verdict.MATCH;
            for (Difference d : mDiffs) {
                classified.add(new Classified(d, Verdict.ORACLE_MISMATCH, null));
                stepVerdict = stepVerdict.worst(Verdict.ORACLE_MISMATCH);
            }
            for (Difference d : sDiffs) {
                Classified c = classifier.classify(ctx, d);
                classified.add(c);
                stepVerdict = stepVerdict.worst(c.verdict());
            }
            // a side that refused the write shows its refusal here: nothing was read on it
            steps.add(new StepResult(step.id() + "~state", entry.get().read(), mRead == null ? m.status() : mRead.status(),
                    sRead == null ? s.status() : sRead.status(), classified, stepVerdict));
            verdict = verdict.worst(stepVerdict);
            return null;
        }

        /**
         * A step with {@code sameAs} is an idempotent replay held to its original's answer, which is the position the
         * original left behind, not the current one. Its read-back therefore agrees with its own answer only on a
         * side that applied the command again (the monolith); on a side that treated it as a replay the stored state
         * must be exactly what that side's last read-back of the same read showed: the replay moved nothing. A
         * read-back that agrees with neither is STATE_NOT_PERSISTED. Every read-back is remembered for the next.
         */
        private List<Difference> replayAware(Step step, SideRead read, Map<String, JsonNode> lastReadBack) {
            JsonNode previous = read.stored() == null ? null : lastReadBack.put(read.key(), read.stored());
            if (step.sameAs() == null || read.differences().isEmpty() || previous == null || read.stored() == null) {
                return read.differences();
            }
            return previous.equals(read.stored()) ? List.of() : read.differences();
        }

        private SideRead readSide(Target target, String side, Step step, ReadBackTable.ReadBack rb, Exchange command,
                                  Map<String, JsonNode> vars, Map<String, String> captured, List<String> ignores) {
            Map<String, JsonNode> readVars = new HashMap<>(vars);
            Map<String, String> params = new LinkedHashMap<>();
            captured.keySet().forEach(name -> params.put(name, "${" + name + "}"));
            for (Map.Entry<String, String> key : rb.key().entrySet()) {
                Optional<JsonNode> value = JsonPaths.read(command.body(), key.getValue());
                if (value.isEmpty() || value.get().isNull()) {
                    return SideRead.problem(step.id() + ": no " + key.getValue() + " in the " + side + " response to "
                            + step.operation() + ", so " + rb.read() + " cannot be read back");
                }
                readVars.put(key.getKey(), value.get());
                params.put(key.getKey(), "${" + key.getKey() + "}");
            }
            // the read repeats the write's own headers: the caller identity and consent context the write carried
            // (x-fapi-financial-id naming another TPP, X-Consent-ID) decide what that side lets the reader see
            String actor = step.readBackActor() != null ? step.readBackActor() : rb.actorFor(step.actor());
            // the entry's own ignores: what the answer carries but the store does not, on both sides or on this one
            List<String> stateIgnores = new ArrayList<>(ignores);
            stateIgnores.addAll(rb.ignoreOn(uniformChecks ? side : ReadBackTable.MONOLITH));
            Step read = new Step(step.id() + "~state", rb.read(), actor, params, null, Map.of(),
                    CompareMode.STATUS_AND_BODY, step.ignore(), null, step.headers(), null, null);
            Map<String, String> rendered = new LinkedHashMap<>();
            params.forEach((k, v) -> rendered.put(k, Templates.renderText(v, readVars)));
            String key = rb.read() + " " + rendered;
            Exchange ex;
            try {
                ex = play(target, read, readVars);
            } catch (IllegalArgumentException e) {
                return SideRead.problem(step.id() + ": " + side + " cannot render read-back " + rb.read() + ": " + e.getMessage());
            }
            if (!ex.runnable()) {
                return SideRead.problem(step.id() + ": " + side + " read-back: " + ex.notRunnableReason());
            }
            if (ex.transportError() != null) {
                return SideRead.transport(ex.transportError());
            }
            List<Difference> diffs = new ArrayList<>();
            if (ex.status() / 100 != 2) {
                diffs.add(new Difference("$state.status", DifferenceKind.STATE_NOT_PERSISTED,
                        String.valueOf(command.status()), String.valueOf(ex.status())));
                return new SideRead(ex.status(), diffs, null, null, key, null);
            }
            JsonNormalizer normalizer = new JsonNormalizer(stateIgnores, globalMasks, unordered, captured);
            JsonNode answered = normalizer.normalize(command.body());
            JsonNode stored = normalizer.normalize(ex.body());
            if (comparableLeaves(command.body(), ex.body(), stateIgnores, captured) == 0) {
                // nothing in common beyond the ids the read was looked up by is nothing compared (review m4, re-check N4)
                return SideRead.problem(step.id() + ": the " + side + " read-back " + rb.read() + " shares no path (masked and"
                        + " captured ids aside) with the " + step.operation() + " response, so nothing was compared");
            }
            for (Difference d : comparator.sharedPaths(answered, stored)) {
                diffs.add(new Difference("$state" + d.path().substring(1), DifferenceKind.STATE_NOT_PERSISTED,
                        d.monolithValue(), d.serviceValue()));
            }
            return new SideRead(ex.status(), diffs, null, null, key, stored);
        }

        /**
         * The leaves a command's answer and its read-back have in common that a comparison can tell apart: masked
         * paths (generated ids, timestamps) are dropped before counting and a leaf holding a captured id does not
         * count, since both are the keys the read was looked up by, not stored state (re-check N4).
         */
        private int comparableLeaves(JsonNode answered, JsonNode stored, List<String> ignores, Map<String, String> captured) {
            List<String> withoutMasks = new ArrayList<>(ignores);
            withoutMasks.addAll(globalMasks);
            JsonNormalizer unmasked = new JsonNormalizer(withoutMasks, List.of(), unordered, Map.of());
            java.util.Set<String> ids = new java.util.HashSet<>(captured.values());
            return comparator.sharedLeaves(unmasked.normalize(answered), unmasked.normalize(stored),
                    leaf -> !(leaf.isTextual() && ids.contains(leaf.asText())));
        }

        /**
         * The side's captured ids plus what its response answered at the masked paths (ignore.yaml mask). A
         * captured name wins (review B2): an answered value a capture already holds is not added again under its
         * {@code answered:} name, so the two sides' keys compare as {@code ${loanId}}, and a side that answers and
         * emits for another aggregate than the one it captured shows as {@code ${answered:$.loanId}} against it.
         */
        private Map<String, String> eventVars(Map<String, String> captured, JsonNode body) {
            Map<String, String> vars = new LinkedHashMap<>(captured);
            new JsonNormalizer(List.of(), globalMasks, List.of(), Map.of()).answeredAtMaskedPaths(body)
                    .forEach((name, value) -> {
                        if (!captured.containsValue(value)) {
                            vars.putIfAbsent(name, value);
                        }
                    });
            return vars;
        }

        private ScenarioResult finish(Verdict verdict, String note) {
            return new ScenarioResult(scenario.id(), scenario.context(), scenario.title(), scenario.alignmentRow(),
                    verdict, steps, note, new Coverage(eventsFacet(note), stateFacet(note)), null);
        }

        /** @param note the early-termination note, or null when every step was played */
        private Coverage.Facet eventsFacet(String note) {
            if (eventsReason != null) {
                return Coverage.Facet.notCompared(eventsReason);
            }
            if (steps.isEmpty()) {
                return Coverage.Facet.notCompared("no step was played");
            }
            if (note != null) {
                // the steps after the stop were never played, so their windows were never read (review m10)
                return Coverage.Facet.notCompared("scenario stopped early at " + note);
            }
            if (!observedBases.isEmpty()) {
                return Coverage.Facet.compared(String.join(", ", observedBases));
            }
            // neither side can have recorded anything (the context's monolith emits none and every called service
            // declares no outbox): compared, against nothing on both sides, and the basis says so
            Optional<String> silentServices = events.mapping().monolithEmitsNone(scenario.context())
                    ? events.services().silentByDeclaration() : Optional.empty();
            return Coverage.Facet.compared(silentServices.map(why -> "none: " + MONOLITH_EMITS_NONE + ", " + why)
                    .orElse(MONOLITH_EMITS_NONE));
        }

        /**
         * Review M1: "not applicable" only for a scenario that issued no write at all; a write the table has no
         * read-back for, a read-back that could not be played or that shared nothing, and an early stop are all
         * NOT_COMPARED with the reason; every write refused on both sides is "not applicable" with that said.
         */
        private Coverage.Facet stateFacet(String note) {
            if (readBack == null) {
                return Coverage.Facet.notCompared("no state.yaml read-back table");
            }
            if (steps.isEmpty()) {
                return Coverage.Facet.notCompared("no step was played");
            }
            if (!anyWrite) {
                return Coverage.Facet.notApplicable("read-only scenario");
            }
            if (!writesWithoutReadBack.isEmpty()) {
                return Coverage.Facet.notCompared("no read-back for " + String.join(", ", writesWithoutReadBack));
            }
            if (!stateProblems.isEmpty()) {
                return Coverage.Facet.notCompared(String.join("; ", stateProblems));
            }
            if (note != null) {
                return Coverage.Facet.notCompared("scenario stopped early at " + note);
            }
            if (!anyReadBackPlayed) {
                return Coverage.Facet.notApplicable("every money-moving command was refused (unchanged state after a refusal is not read back)");
            }
            // an operation read on one side only is still compared on that side, and the basis says which
            return Coverage.Facet.compared(Coverage.STATE_BASIS
                    + (oneSided.isEmpty() ? "" : " (" + String.join("; ", oneSided) + ")"));
        }
    }

    /**
     * A side's read-back: its status and the state differences, or why it could not be played.
     *
     * @param key    the read and its rendered path, under which {@code stored} is remembered for a later replay
     * @param stored the normalised body the read answered; null when the read was not 2xx or not played
     */
    private record SideRead(int status, List<Difference> differences, String problem, String transportError, String key,
                            JsonNode stored) {
        static SideRead problem(String problem) {
            return new SideRead(0, List.of(), problem, null, null, null);
        }

        static SideRead transport(String error) {
            return new SideRead(0, List.of(), null, error, null, null);
        }
    }

    private String eventsReason(Scenario scenario) {
        if (events == null) {
            return "no event source configured for this run";
        }
        if (!events.mapping().compares(scenario.context())) {
            return "context " + scenario.context() + " is not in events.yaml compareIn";
        }
        List<String> reasons = new ArrayList<>();
        if (!events.mapping().monolithEmitsNone(scenario.context())) {
            events.monolith().unavailable().ifPresent(reasons::add);
        }
        events.services().unavailable().ifPresent(reasons::add);
        return reasons.isEmpty() ? null : String.join("; ", reasons);
    }

    /**
     * Reads the window after {@code mark} until two consecutive reads agree, or the settle time passes; the window
     * returned says where its last read ended, which is where the next window starts.
     */
    private EventSource.Window settle(EventSource source, Watermark mark) {
        EventSource.Window last = source.read(mark);
        long waited = 0;
        while (waited < events.settleMs()) {
            long wait = Math.min(POLL_MS, events.settleMs() - waited);
            pause.accept(wait);
            waited += wait;
            EventSource.Window next = source.read(mark);
            if (next.events().equals(last.events())) {
                return next;
            }
            last = next;
        }
        return last;
    }

    private Map<String, JsonNode> seed(Scenario scenario, java.time.Instant start) {
        Map<String, JsonNode> vars = new HashMap<>();
        runVariables.forEach((k, v) -> vars.put(k, JsonNodeFactory.instance.textNode(v)));
        vars.put("scenarioId", JsonNodeFactory.instance.textNode(scenario.id()));
        // a consent that expires during this scenario (LP-09-D13), timed from its own start, not the run's; a whole
        // second, since a service stores it at microseconds and answers what it was sent (live run 2026-10-17)
        vars.putIfAbsent("consentExpirySoon", JsonNodeFactory.instance.textNode(
                start.plusSeconds(30).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()));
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

    private static String compact(JsonNode body) {
        if (body == null) {
            return "";
        }
        String text = body.toString();
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }
}
