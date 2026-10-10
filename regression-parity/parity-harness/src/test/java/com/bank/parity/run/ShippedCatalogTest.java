package com.bank.parity.run;

import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.DifferenceContext;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.scenario.Step;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** The catalog the suite ships: it loads under the strict registry rules and every rule points at real scenarios. */
class ShippedCatalogTest {

    private static final Path CATALOG = Path.of("../catalog");

    @Test
    void theShippedCatalogLoadsAndEveryRuleNamesExistingScenariosAndSteps() {
        ParityRun.Catalog catalog = ParityRun.Catalog.load(CATALOG);
        List<Scenario> scenarios = ScenarioCatalog.load(CATALOG.resolve("scenarios"));
        Set<String> scenarioIds = new HashSet<>();
        Set<String> stepIds = new HashSet<>();
        for (Scenario s : scenarios) {
            scenarioIds.add(s.id());
            for (Step st : s.steps()) {
                stepIds.add(s.id() + "/" + st.id());
            }
        }

        List<String> dangling = new ArrayList<>();
        for (IntentionalDifference rule : catalog.classifier().rules()) {
            if (rule.match() == null) {
                continue;
            }
            if (rule.match().scenarios() != null) {
                rule.match().scenarios().stream().filter(id -> !scenarioIds.contains(id))
                        .forEach(id -> dangling.add(rule.id() + " scenario " + id));
            }
            if (rule.match().steps() != null) {
                rule.match().steps().stream().filter(id -> !stepIds.contains(id))
                        .forEach(id -> dangling.add(rule.id() + " step " + id));
            }
            rule.match().stepValues().keySet().stream().filter(id -> !stepIds.contains(id))
                    .forEach(id -> dangling.add(rule.id() + " stepValues " + id));
        }

        assertThat(scenarios).isNotEmpty();
        assertThat(catalog.classifier().rules()).isNotEmpty();
        assertThat(dangling).isEmpty();
    }

    /** Differences an earlier, wider registry accepted; each must stay a regression under the shipped rules. */
    @Test
    void theShippedRegistryKeepsKnownRegressionsAndAcceptsOnlyPinnedAnswers() {
        DifferenceClassifier classifier = ParityRun.Catalog.load(CATALOG).classifier();
        Map<String, Scenario> scenarios = ScenarioCatalog.load(CATALOG.resolve("scenarios")).stream()
                .collect(Collectors.toMap(Scenario::id, Function.identity()));
        record Probe(String scenario, String step, String operation, Difference diff, Verdict expected,
                     String serviceBody) {
            Probe(String scenario, String step, String operation, Difference diff, Verdict expected) {
                this(scenario, step, operation, diff, expected, null);
            }
        }
        List<Probe> probes = List.of(
                new Probe("PM-07", "at-threshold", "payment.create",
                        new Difference("status", DifferenceKind.STATUS, "201", "500"), Verdict.REGRESSION),
                new Probe("LN-08", "approve-again", "loan.approve",
                        new Difference("status", DifferenceKind.STATUS, "500", "403"), Verdict.REGRESSION),
                new Probe("RK-12", "assess", "risk.assess",
                        new Difference("$.decision", DifferenceKind.VALUE, "\"ALLOW\"", "\"BLOCK\""), Verdict.REGRESSION),
                new Probe("RK-12", "assess", "risk.assess",
                        new Difference("$.decision", DifferenceKind.VALUE, "\"ALLOW\"", "\"REVIEW\""), Verdict.INTENTIONAL),
                // risk 7776da9 (rsk-policy-v3): only the v3 rule set name, and the suspicious-pattern BLOCK only
                // strictly above the monolith's 10000 round-amount and 5000 mobile limits
                new Probe("RK-01", "assess", "risk.assess",
                        new Difference("$.ruleSetVersion", DifferenceKind.ADDED_IN_SERVICE, null, "\"rsk-policy-v3\""), Verdict.INTENTIONAL),
                new Probe("RK-01", "assess", "risk.assess",
                        new Difference("$.ruleSetVersion", DifferenceKind.ADDED_IN_SERVICE, null, "\"rsk-policy-v2\""), Verdict.ADDITIVE),
                new Probe("RK-13", "round-12000", "risk.assess",
                        new Difference("$.decision", DifferenceKind.VALUE, "\"ALLOW\"", "\"BLOCK\""), Verdict.INTENTIONAL),
                new Probe("RK-13", "round-12000", "risk.assess",
                        new Difference("$.reasons[1]", DifferenceKind.ADDED_IN_SERVICE, null, "\"SUSPICIOUS_ROUND_AMOUNT\""), Verdict.INTENTIONAL),
                new Probe("RK-13", "round-12000", "risk.assess",
                        new Difference("$.reasons[1]", DifferenceKind.ADDED_IN_SERVICE, null, "\"SUSPICIOUS_MOBILE_AMOUNT\""), Verdict.ADDITIVE),
                new Probe("RK-13", "round-10000", "risk.assess",
                        new Difference("$.decision", DifferenceKind.VALUE, "\"ALLOW\"", "\"BLOCK\""), Verdict.REGRESSION),
                new Probe("RK-13", "mobile-5000.01", "risk.assess",
                        new Difference("$.reasons[0]", DifferenceKind.ADDED_IN_SERVICE, null, "\"SUSPICIOUS_MOBILE_AMOUNT\""), Verdict.INTENTIONAL),
                new Probe("RK-13", "mobile-5000", "risk.assess",
                        new Difference("$.decision", DifferenceKind.VALUE, "\"ALLOW\"", "\"BLOCK\""), Verdict.REGRESSION),
                new Probe("RK-14", "missing-payment-type", "risk.assess",
                        new Difference("status", DifferenceKind.STATUS, "201", "400"), Verdict.INTENTIONAL),
                new Probe("RK-06", "different-payment-type", "risk.assess",
                        new Difference("status", DifferenceKind.STATUS, "201", "409"), Verdict.INTENTIONAL),
                new Probe("LN-01", "create", "loan.create",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10000", "32073.3"), Verdict.REGRESSION),
                new Probe("LN-01", "create", "loan.create",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10000", "10691.13"), Verdict.REGRESSION),
                new Probe("LN-01", "create", "loan.create",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10000", "10691.12"), Verdict.INTENTIONAL),
                new Probe("OF-ATM-01", "all", "of.atm.list",
                        new Difference("$.Links.Self", DifferenceKind.VALUE, "\"/open-finance/v1/atms\"",
                                "\"http://evil.example/x\""), Verdict.REGRESSION),
                new Probe("OF-CON-04", "expiry-beyond-90-days", "of.consent.create",
                        new Difference("status", DifferenceKind.STATUS, "201", "400"), Verdict.INTENTIONAL),
                new Probe("LN-01", "create", "loan.create",
                        new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"AED\""), Verdict.ADDITIVE),
                new Probe("LN-01", "create", "loan.create",
                        new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"USD\""), Verdict.INTENTIONAL),
                new Probe("CU-07", "reserve-4000", "customer.reserveCredit",
                        new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"USD\""), Verdict.ADDITIVE),
                new Probe("CU-07", "reserve-4000", "customer.reserveCredit",
                        new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"AED\""), Verdict.INTENTIONAL),
                new Probe("CU-02", "reserve-usd", "customer.reserveCredit",
                        new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"AED\""), Verdict.ADDITIVE),
                new Probe("LP-10-D04", "other-reads", "rtp.status",
                        new Difference("status", DifferenceKind.STATUS, "400", "403"), Verdict.REGRESSION),
                new Probe("LP-10-D04", "other-reads", "rtp.status",
                        new Difference("status", DifferenceKind.STATUS, "400", "404"), Verdict.INTENTIONAL),
                // a consent id the body only references gets the uniform 403 (ruling on ADR-025 item 5, 7401e04)
                new Probe("LP-08-D02", "unknown-consent", "vrp.mandate.create",
                        new Difference("status", DifferenceKind.STATUS, "201", "403"), Verdict.INTENTIONAL),
                new Probe("LP-08-D02", "other-tpps-consent", "vrp.mandate.create",
                        new Difference("status", DifferenceKind.STATUS, "201", "404"), Verdict.REGRESSION),
                new Probe("LP-08-D02", "not-authorised-consent", "vrp.mandate.create",
                        new Difference("status", DifferenceKind.STATUS, "201", "403"), Verdict.INTENTIONAL),
                // LP-08 path ids get the uniform 404, body ids the uniform 403 (ADR-025 item 5, ruling 7401e04)
                new Probe("LP-08-D10", "other-tpp-reads-mandate", "vrp.mandate.get",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.INTENTIONAL),
                new Probe("LP-08-U02", "unknown-mandate-collect", "vrp.payment.create",
                        new Difference("status", DifferenceKind.STATUS, "404", "403"), Verdict.INTENTIONAL,
                        "{\"code\":\"FORBIDDEN\",\"message\":\"Consent not found or not authorised\"}"),
                new Probe("LP-08-U02", "unknown-mandate-collect", "vrp.payment.create",
                        new Difference("status", DifferenceKind.STATUS, "404", "403"), Verdict.REGRESSION,
                        "{\"code\":\"FORBIDDEN\",\"message\":\"Mandate belongs to TPP-001\"}"),
                new Probe("LP-08-U02", "other-tpp-collects", "vrp.payment.create",
                        new Difference("$.message", DifferenceKind.VALUE, "\"Consent participant mismatch\"",
                                "\"Consent not found or not authorised\""), Verdict.INTENTIONAL),
                new Probe("LP-08-U02", "other-tpp-collects", "vrp.payment.create",
                        new Difference("$.message", DifferenceKind.VALUE, "\"Consent participant mismatch\"",
                                "\"Mandate belongs to TPP-001\""), Verdict.REGRESSION),
                // CU-09: a release naming no reservation is refused (customer a6ebe01); only on that step, only
                // with the ruled code
                new Probe("CU-09", "release-more", "customer.releaseCredit",
                        new Difference("status", DifferenceKind.STATUS, "200", "422"), Verdict.INTENTIONAL,
                        "{\"code\":\"RESERVATION_NOT_FOUND\",\"message\":\"m\"}"),
                new Probe("CU-09", "release-more", "customer.releaseCredit",
                        new Difference("status", DifferenceKind.STATUS, "200", "422"), Verdict.REGRESSION,
                        "{\"code\":\"RELEASE_EXCEEDS_RESERVATION\"}"),
                new Probe("CU-09", "release-more", "customer.releaseCredit",
                        new Difference("status", DifferenceKind.STATUS, "200", "422"), Verdict.REGRESSION),
                new Probe("CU-09", "release-beyond-held", "customer.releaseCredit",
                        new Difference("status", DifferenceKind.STATUS, "200", "422"), Verdict.INTENTIONAL,
                        "{\"code\":\"RELEASE_EXCEEDS_RESERVATION\"}"),
                new Probe("CU-09", "release-emptied", "customer.releaseCredit",
                        new Difference("status", DifferenceKind.STATUS, "200", "422"), Verdict.INTENTIONAL,
                        "{\"code\":\"RESERVATION_NOT_FOUND\"}"),
                new Probe("CU-09", "release-emptied", "customer.releaseCredit",
                        new Difference("status", DifferenceKind.STATUS, "200", "422"), Verdict.REGRESSION,
                        "{\"code\":\"RELEASE_EXCEEDS_RESERVATION\"}"),
                // CU-14 (customer V12, 75f6ffa): a replay (same x-idempotency-key, same instruction) answers with the
                // position the original call left behind and moves nothing; the monolith applies it again. Only
                // the V12 figures, step by step, at the currency's scale
                new Probe("CU-14", "replay-release", "customer.releaseCredit",
                        new Difference("$.usedCredit", DifferenceKind.VALUE, "4000.00", "3000.00"), Verdict.INTENTIONAL),
                new Probe("CU-14", "replay-release", "customer.releaseCredit",
                        new Difference("$.availableCredit", DifferenceKind.VALUE, "6000.00", "7000.00"), Verdict.INTENTIONAL),
                new Probe("CU-14", "replay-reserve", "customer.reserveCredit",
                        new Difference("$.usedCredit", DifferenceKind.VALUE, "8000.00", "4000.00"), Verdict.INTENTIONAL),
                new Probe("CU-14", "replay-reserve", "customer.reserveCredit",
                        new Difference("$.availableCredit", DifferenceKind.VALUE, "2000.00", "6000.00"), Verdict.INTENTIONAL),
                new Probe("CU-14", "replay-reserve", "customer.reserveCredit",
                        new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"AED\""), Verdict.INTENTIONAL),
                new Probe("CU-14", "get", "customer.get",
                        new Difference("$.usedCredit", DifferenceKind.VALUE, "8000.00", "5000.00"), Verdict.INTENTIONAL),
                new Probe("CU-14", "get", "customer.get",
                        new Difference("$.availableCredit", DifferenceKind.VALUE, "2000.00", "5000.00"), Verdict.INTENTIONAL),
                // before V12 a replay answered with the current position (5000 used after reserve-other)
                new Probe("CU-14", "replay-release", "customer.releaseCredit",
                        new Difference("$.usedCredit", DifferenceKind.VALUE, "4000.00", "5000.00"), Verdict.REGRESSION),
                new Probe("CU-14", "replay-reserve", "customer.reserveCredit",
                        new Difference("$.usedCredit", DifferenceKind.VALUE, "8000.00", "5000.00"), Verdict.REGRESSION),
                // the journal columns are NUMERIC(19,4); a replay must still answer at the currency's scale
                new Probe("CU-14", "replay-reserve", "customer.reserveCredit",
                        new Difference("$.usedCredit", DifferenceKind.VALUE, "8000.00", "4000.0000"), Verdict.REGRESSION),
                // the first movements are compared plainly, and a replay that differs from its original is never accepted
                new Probe("CU-14", "reserve", "customer.reserveCredit",
                        new Difference("$.usedCredit", DifferenceKind.VALUE, "4000.00", "5000.00"), Verdict.REGRESSION),
                new Probe("CU-14", "replay-reserve", "customer.reserveCredit",
                        new Difference("sameAs:reserve", DifferenceKind.NOT_UNIFORM, "200 {}", "200 {}"), Verdict.REGRESSION),
                // LP-09-D09: a Stopped file's status counts nothing accepted (bulk f0be409), and only that
                new Probe("LP-09-D09", "first-poll", "bulk.file.status",
                        new Difference("$.Data.AcceptedCount", DifferenceKind.VALUE, "25", "0"), Verdict.INTENTIONAL),
                new Probe("LP-09-D09", "first-poll", "bulk.file.status",
                        new Difference("$.Data.RejectedCount", DifferenceKind.VALUE, "0", "25"), Verdict.INTENTIONAL),
                new Probe("LP-09-D09", "first-poll", "bulk.file.status",
                        new Difference("$.Data.AcceptedCount", DifferenceKind.VALUE, "25", "3"), Verdict.REGRESSION),
                // LP-09-D09: a retry of a Stopped file gets the one fixed 403 body, and no other
                new Probe("LP-09-D09", "retry-stopped-upload", "bulk.file.upload",
                        new Difference("status", DifferenceKind.STATUS, "202", "403"), Verdict.INTENTIONAL,
                        "{\"code\":\"FORBIDDEN\",\"message\":\"Consent not usable for this request\"}"),
                new Probe("LP-09-D09", "retry-stopped-upload", "bulk.file.upload",
                        new Difference("status", DifferenceKind.STATUS, "202", "403"), Verdict.REGRESSION,
                        "{\"message\":\"File FP-1 is Stopped\"}"),
                new Probe("LP-09-D09", "retry-stopped-upload", "bulk.file.upload",
                        new Difference("status", DifferenceKind.STATUS, "202", "403"), Verdict.REGRESSION),
                // PM-16: the monolith refuses above 50000 too (compliance due diligence), so only a refusal is accepted
                new Probe("PM-16", "review-band", "payment.create",
                        new Difference("status", DifferenceKind.STATUS, "500", "422"), Verdict.INTENTIONAL,
                        "{\"code\":\"PAYMENT_REJECTED\",\"message\":\"The payment was rejected\"}"),
                new Probe("PM-16", "review-band", "payment.create",
                        new Difference("status", DifferenceKind.STATUS, "500", "422"), Verdict.REGRESSION,
                        "{\"code\":\"INSUFFICIENT_FUNDS\"}"),
                new Probe("PM-16", "review-band", "payment.create",
                        new Difference("status", DifferenceKind.STATUS, "500", "201"), Verdict.REGRESSION),
                new Probe("PM-16", "above-100000", "payment.create",
                        new Difference("status", DifferenceKind.STATUS, "500", "422"), Verdict.INTENTIONAL,
                        "{\"code\":\"PAYMENT_REJECTED\",\"message\":\"The payment was rejected\"}"),
                new Probe("PM-16", "above-100000", "payment.create",
                        new Difference("status", DifferenceKind.STATUS, "500", "422"), Verdict.REGRESSION),
                new Probe("PM-16", "above-100000", "payment.create",
                        new Difference("status", DifferenceKind.STATUS, "500", "201"), Verdict.REGRESSION),
                new Probe("CU-09", "reserve", "customer.reserveCredit",
                        new Difference("status", DifferenceKind.STATUS, "200", "422"), Verdict.REGRESSION),
                // LP-09: the same for bulk uploads; the one fixed 403 body, and no other message
                new Probe("LP-09-D03", "unknown-consent", "bulk.file.upload.consent-as-sent",
                        new Difference("$.message", DifferenceKind.VALUE, "\"Consent not found\"",
                                "\"Consent not usable for this request\""), Verdict.INTENTIONAL),
                new Probe("LP-09-D03", "unknown-consent", "bulk.file.upload.consent-as-sent",
                        new Difference("$.message", DifferenceKind.VALUE, "\"Consent not found\"",
                                "\"Consent not found\" "), Verdict.REGRESSION),
                new Probe("LP-09-D03", "other-tpps-consent", "bulk.file.upload",
                        new Difference("$.message", DifferenceKind.VALUE, "\"Consent participant mismatch\"",
                                "\"Consent not usable for this request\""), Verdict.INTENTIONAL),
                new Probe("LP-09-D03", "consent-without-initiatebulkpayments", "bulk.file.upload.read-only-consent",
                        new Difference("$.message", DifferenceKind.VALUE, "\"Required scope missing: bulk-payment\"",
                                "\"Consent not usable for this request\""), Verdict.INTENTIONAL),
                new Probe("LP-09-D03", "consent-without-initiatebulkpayments", "bulk.file.upload.read-only-consent",
                        new Difference("$.message", DifferenceKind.VALUE, "\"Required scope missing: bulk-payment\"",
                                "\"Consent not found\""), Verdict.REGRESSION),
                // a file's status is only ever Validated, Rejected or Stopped where the mapping says so
                new Probe("LP-09-D06", "third-poll", "bulk.file.status",
                        new Difference("$.Data.Status", DifferenceKind.VALUE, "\"Completed\"", "\"Validated\""),
                        Verdict.INTENTIONAL),
                new Probe("LP-09-D06", "third-poll", "bulk.file.status",
                        new Difference("$.Data.Status", DifferenceKind.VALUE, "\"Completed\"", "\"Processing\""),
                        Verdict.REGRESSION),
                new Probe("LP-09-U01", "no-interaction-id", "bulk.file.status",
                        new Difference("status", DifferenceKind.STATUS, "500", "400"), Verdict.INTENTIONAL),
                new Probe("LP-09-U01", "no-interaction-id", "bulk.file.status",
                        new Difference("status", DifferenceKind.STATUS, "500", "422"), Verdict.REGRESSION),
                new Probe("LP-09-D14", "other-tpp-status", "bulk.file.status",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.INTENTIONAL),
                // the expired-consent replay is refused with the uniform 403 body, and only that (bulk 21bae65)
                new Probe("LP-09-D13", "retry-after-expiry", "bulk.file.upload",
                        new Difference("status", DifferenceKind.STATUS, "403", "202"), Verdict.REGRESSION),
                new Probe("LP-09-D13", "retry-after-expiry", "bulk.file.upload.expired-consent",
                        new Difference("$.message", DifferenceKind.VALUE, "\"Consent expired\"",
                                "\"Consent not usable for this request\""), Verdict.INTENTIONAL),
                new Probe("LP-09-D13", "retry-after-expiry", "bulk.file.upload.expired-consent",
                        new Difference("$.message", DifferenceKind.VALUE, "\"Consent expired\"",
                                "\"Consent revoked\""), Verdict.REGRESSION),
                // retail, metadata and corporate: one 404 "Account not found" for a path account id, and only that
                new Probe("OF-AIS-04", "account-not-in-consent", "of.ais.account",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.INTENTIONAL,
                        "{\"code\":\"NOT_FOUND\",\"message\":\"Account not found\"}"),
                new Probe("OF-AIS-05", "unknown-account", "of.ais.balances",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.REGRESSION,
                        "{\"code\":\"NOT_FOUND\",\"message\":\"Account ACC-999 not found\"}"),
                new Probe("OF-AIS-04", "scope-missing", "of.ais.transactions",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.REGRESSION,
                        "{\"code\":\"NOT_FOUND\",\"message\":\"Account not found\"}"),
                new Probe("OF-META-05", "unknown-account", "of.meta.parties",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.INTENTIONAL,
                        "{\"code\":\"NOT_FOUND\",\"message\":\"Account not found\"}"),
                new Probe("OF-BFD-05", "account-not-in-consent", "of.bfd.balances",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.INTENTIONAL,
                        "{\"code\":\"NOT_FOUND\",\"message\":\"Account not found\"}"),
                new Probe("OF-BFD-05", "account-not-in-consent", "of.bfd.balances",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.REGRESSION),
                // the unknown-account steps beside each outside-consent step: same pinned 404, held to it by sameAs
                new Probe("OF-AIS-04", "unknown-account", "of.ais.account",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.INTENTIONAL,
                        "{\"code\":\"NOT_FOUND\",\"message\":\"Account not found\"}"),
                new Probe("OF-META-04", "unknown-account", "of.meta.account",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.INTENTIONAL,
                        "{\"code\":\"NOT_FOUND\",\"message\":\"Account not found\"}"),
                new Probe("OF-BFD-05", "unknown-account", "of.bfd.balances",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.INTENTIONAL,
                        "{\"code\":\"NOT_FOUND\",\"message\":\"Account not found\"}"),
                new Probe("OF-BFD-05", "unknown-account", "of.bfd.balances",
                        new Difference("status", DifferenceKind.STATUS, "403", "404"), Verdict.REGRESSION,
                        "{\"code\":\"NOT_FOUND\",\"message\":\"Account ACC-M-999 not found\"}"),
                new Probe("OF-CON-01", "create", "of.consent.create",
                        new Difference("status", DifferenceKind.STATUS, "201", "400"), Verdict.REGRESSION));

        List<String> wrong = new ArrayList<>();
        for (Probe p : probes) {
            Scenario scenario = scenarios.get(p.scenario());
            assertThat(scenario).as(p.scenario()).isNotNull();
            Verdict actual = classifier.classify(
                    new DifferenceContext(p.scenario(), scenario.tags(), p.operation(), p.step(), json(p.serviceBody())),
                    p.diff()).verdict();
            if (actual != p.expected()) {
                wrong.add(p.scenario() + "/" + p.step() + " " + p.diff() + ": " + actual + ", expected " + p.expected());
            }
        }
        assertThat(wrong).isEmpty();
    }

    /**
     * CU-14 replays only if each replay step sends its original's idempotency key and reference (the services route
     * derives both from the step id when the step sets none), and the service must repeat the original's answer
     * (sameAs), so a service that applies the movement again, as the monolith does, cannot pass as MATCH.
     */
    @Test
    void cu14ReplaysSendTheOriginalKeyAndReferenceAndMustRepeatItsAnswer() {
        Scenario cu14 = ScenarioCatalog.load(CATALOG.resolve("scenarios")).stream()
                .filter(s -> s.id().equals("CU-14")).findFirst().orElse(null);
        assertThat(cu14).as("CU-14").isNotNull();
        Map<String, Step> steps = cu14.steps().stream().collect(Collectors.toMap(Step::id, Function.identity()));
        Map<String, String> replayOf = Map.of("replay-release", "release", "replay-reserve", "reserve", "get", "get-before");
        replayOf.forEach((replay, original) -> {
            assertThat(steps).containsKeys(replay, original);
            assertThat(steps.get(replay).sameAs()).as(replay + " sameAs").isEqualTo(original);
            assertThat(steps.get(replay).operation()).as(replay + " operation").isEqualTo(steps.get(original).operation());
        });
        for (String replay : List.of("replay-release", "replay-reserve")) {
            Step r = steps.get(replay);
            Step o = steps.get(replayOf.get(replay));
            assertThat(r.headers()).as(replay + " idempotency key")
                    .containsEntry("x-idempotency-key", "${runId}-${scenarioId}-" + o.id());
            assertThat(r.body()).as(replay + " same instruction").isEqualTo(o.body());
            assertThat(r.body().path("reference").asText()).as(replay + " reference").isEqualTo("CU-14-reserve");
        }
    }

    /**
     * Governance ruling 2026-10-08: in Keycloak mode NOT_RUNNABLE is not a pass. Every shipped actor therefore needs
     * a way to a realm token whose identity is the one the scenarios assume: scenario-created subjects are linked to a
     * realm user, open-finance TPPs authenticate as their own realm client (azp = clientId) with private_key_jwt.
     */
    @Test
    void everyShippedActorHasAWayToARealmTokenInKeycloakMode() {
        com.bank.parity.auth.ActorRegistry actors = ParityRun.Catalog.load(CATALOG).actors();
        for (com.bank.parity.auth.Actor actor : actors.all().values()) {
            if (actor.anonymous()) {
                continue;
            }
            if (actor.subjectVariable() != null) {
                assertThat(actor.keycloak()).as(actor.name() + " keycloak binding").isNotNull();
                assertThat(actor.keycloak().linkCustomerId()).as(actor.name() + " links its scenario subject").isTrue();
            }
            if (actor.dpop()) {
                assertThat(actor.keycloak()).as(actor.name() + " keycloak binding").isNotNull();
                assertThat(actor.keycloak().privateKeyJwt()).as(actor.name() + " uses private_key_jwt").isTrue();
            }
        }
    }

    private static com.fasterxml.jackson.databind.JsonNode json(String body) {
        try {
            return body == null ? null : new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }
}
