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
import com.bank.parity.state.ReadBackTable;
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
    void theShippedCatalogLoadsAndEveryRuleNamesExistingScenariosAndSteps() throws java.io.IOException {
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
        java.util.function.Predicate<String> expandedMigratedStep = migratedStepNamer(scenarios);

        List<String> dangling = new ArrayList<>();
        for (IntentionalDifference rule : catalog.classifier().rules()) {
            if (rule.match() == null) {
                continue;
            }
            if (rule.match().scenarios() != null) {
                rule.match().scenarios().stream().filter(id -> !scenarioIds.contains(id))
                        .forEach(id -> dangling.add(rule.id() + " scenario " + id));
            }
            // SCENARIO/~end is the settled scenario-end window every played scenario reports (ScenarioRunner.END_STEP)
            java.util.function.Predicate<String> unknown = id -> !stepIds.contains(id)
                    && !(id.endsWith("/" + ScenarioRunner.END_STEP) && scenarioIds.contains(id.substring(0, id.indexOf('/'))))
                    && !expandedMigratedStep.test(id);
            if (rule.match().steps() != null) {
                rule.match().steps().stream().filter(unknown)
                        .forEach(id -> dangling.add(rule.id() + " step " + id));
            }
            rule.match().stepValues().keySet().stream().filter(unknown)
                    .forEach(id -> dangling.add(rule.id() + " stepValues " + id));
            rule.match().monolithStepValues().keySet().stream().filter(unknown)
                    .forEach(id -> dangling.add(rule.id() + " monolithStepValues " + id));
        }

        assertThat(scenarios).isNotEmpty();
        assertThat(catalog.classifier().rules()).isNotEmpty();
        assertThat(dangling).isEmpty();
    }

    /**
     * OF-CON-04 tests the consent service's 365-day cap from both sides: 200 days ahead is accepted and writes one
     * Created, 367 days ahead and 2099 are refused and write none. The services-side counts are what catch a service
     * with no cap at all (its 201 would MATCH the monolith's); no rule can accept a missed count.
     */
    @Test
    void theConsentCapStepsSitEitherSideOfThreeHundredSixtyFiveDaysAndPinTheServiceEvents() throws java.io.IOException {
        Scenario con04 = ScenarioCatalog.load(CATALOG.resolve("scenarios")).stream().filter(s -> s.id().equals("OF-CON-04"))
                .findFirst().orElseThrow();
        Map<String, Step> steps = con04.steps().stream().collect(Collectors.toMap(Step::id, Function.identity()));

        assertThat(steps.get("expiry-within-365-days").body().path("expiresAt").asText()).isEqualTo("${consentExpiryLong}");
        assertThat(steps.get("expiry-within-365-days").expectServiceEvents()).containsExactly(Map.entry("consentCreated", 1));
        assertThat(steps.get("expiry-367-days").body().path("expiresAt").asText()).isEqualTo("${consentExpiryBeyondCap}");
        assertThat(steps.get("expiry-367-days").expectServiceEvents()).containsExactly(Map.entry("consentCreated", 0));
        assertThat(steps.get("expiry-beyond-365-days").body().path("expiresAt").asText()).isEqualTo("2099-12-31T00:00:00Z");
        assertThat(steps.get("expiry-beyond-365-days").expectServiceEvents()).containsExactly(Map.entry("consentCreated", 0));
        // the accepted step captures the consent id; a refusal has none and would stop the scenario before the cap steps
        assertThat(con04.steps().getLast().id()).isEqualTo("expiry-within-365-days");
        for (String id : List.of("expiry-within-365-days", "expiry-367-days", "expiry-beyond-365-days")) {
            assertThat(steps.get(id).expectStatus()).as(id + " monolith").isEqualTo(201);
        }
    }

    /**
     * A migrated scenario loads with no steps: MigratedScenarioExpander writes one per (read, sampled key) as
     * {@code <operation suffix>@<key>}, so a rule may name such a step only for a read the scenario declares and a key
     * of that read's key table in the lane's deterministic seed (a key outside the seed is never played, so never
     * checked). The key table is the projection's {@code SELECT <alias>.id ... AS key ... FROM <table> <alias>}; its keys
     * are the first column of the seed's {@code INSERT INTO <table> (id, ...) VALUES} rows.
     */
    static java.util.function.Predicate<String> migratedStepNamer(List<Scenario> scenarios) throws java.io.IOException {
        String seed = java.nio.file.Files.readString(CATALOG.resolve("migrated/seed/monolith-data.sql"));
        Map<String, Set<String>> keysByStepPrefix = new java.util.HashMap<>();
        for (Scenario s : scenarios) {
            if (!s.isMigrated()) {
                continue;
            }
            for (var read : s.migrated().reads()) {
                String sql = java.nio.file.Files.readString(CATALOG.resolve(read.projection()));
                java.util.regex.Matcher alias = java.util.regex.Pattern
                        .compile("(?i)\\bSELECT\\s+(\\w+)\\.id(?:::text)?\\s+AS\\s+key\\b").matcher(sql);
                assertThat(alias.find()).as(read.projection() + " selects <alias>.id AS key").isTrue();
                java.util.regex.Matcher from = java.util.regex.Pattern
                        .compile("(?i)\\bFROM\\s+(\\w+)\\s+" + alias.group(1) + "\\b").matcher(sql);
                assertThat(from.find()).as(read.projection() + " reads FROM <table> " + alias.group(1)).isTrue();
                Set<String> keys = seedKeys(seed, from.group(1));
                assertThat(keys).as("seed keys of " + from.group(1)).isNotEmpty();
                String suffix = read.operation().substring(read.operation().lastIndexOf('.') + 1);
                keysByStepPrefix.computeIfAbsent(s.id() + "/" + suffix, k -> new HashSet<>()).addAll(keys);
            }
        }
        return id -> {
            int at = id.indexOf('@');
            return at > 0 && keysByStepPrefix.getOrDefault(id.substring(0, at), Set.of()).contains(id.substring(at + 1));
        };
    }

    /** The first column of each row of the seed's {@code INSERT INTO <table> (id, ...) VALUES (...), ...;} statements. */
    private static Set<String> seedKeys(String seed, String table) {
        Set<String> keys = new HashSet<>();
        java.util.regex.Matcher insert = java.util.regex.Pattern
                .compile("(?is)INSERT\\s+INTO\\s+" + table + "\\s*\\(\\s*id\\s*,[^)]*\\)\\s*VALUES(.*?);").matcher(seed);
        while (insert.find()) {
            java.util.regex.Matcher row = java.util.regex.Pattern.compile("(?m)^\\s*\\(\\s*'?([^,']+)'?\\s*,").matcher(insert.group(1));
            while (row.find()) {
                keys.add(row.group(1).trim());
            }
        }
        return keys;
    }

    /** A migrated step id names a key of the read's own key table in the seed, never any other quoted literal. */
    @Test
    void aMigratedStepIdNamesOnlyAKeyOfItsReadsKeyTable() throws java.io.IOException {
        java.util.function.Predicate<String> namer = migratedStepNamer(ScenarioCatalog.load(CATALOG.resolve("scenarios")));

        assertThat(namer).accepts("LN-M01/get@bbbbbbbb-0000-4000-8000-0000000000b1", "LN-M01/get@ffffffff-0000-4000-8000-0000000000f2",
                "CU-M01/get@1", "CU-M01/credit@6");
        // a customer name, a loan id under the customer scenario, a customer id under the loan scenario, a key not seeded
        assertThat(namer).rejects("LN-M01/get@Ada", "CU-M01/get@bbbbbbbb-0000-4000-8000-0000000000b1", "LN-M01/get@1",
                "CU-M01/get@7", "LN-M01/get@bbbbbbbb-0000-4000-8000-0000000000b9", "LN-M01/credit@bbbbbbbb-0000-4000-8000-0000000000b1");
    }

    /**
     * Sections 1.4, 2.2 and 3: the catalog ships the event mapping, the outbox table per service, the read-back
     * table (every read routed on both sides, every actor known) and the migrated reads (every projection file
     * exists, binds exactly one parameter and is routed on the services side).
     */
    @Test
    void theShippedCatalogComparesEventsReadsStateBackAndProjectsMigratedRows() throws java.io.IOException {
        ParityRun.Catalog catalog = ParityRun.Catalog.load(CATALOG);

        assertThat(catalog.events()).as("events.yaml").isNotNull();
        assertThat(catalog.events().compareIn()).containsExactlyInAnyOrder("loan", "customer", "payment", "risk", "compliance", "accounts",
                "openfinance", "recurringmandates", "bulkpayments", "requesttopay");
        // the open-finance oracle's capabilities have no event class: their service events are compared against nothing;
        // accounts is not among them (the oracle records the AmanahFi Account's registered events, basis registered)
        assertThat(catalog.events().monolithEmitsNoneIn()).containsExactlyInAnyOrder("openfinance", "recurringmandates", "bulkpayments", "requesttopay");
        catalog.events().events().values().stream().filter(spec -> spec.name().startsWith("consent") || spec.name().startsWith("mandate")
                || spec.name().startsWith("bulkFile") || spec.name().startsWith("payRequest") || spec.name().startsWith("payee"))
                .forEach(spec -> assertThat(spec.monolith()).as(spec.name() + " has no monolith side").isNull());
        assertThat(catalog.events().events()).containsKeys("consentCreated", "consentAuthorized", "consentRevoked", "consentExpired",
                "payeeVerificationCompleted", "mandateCreated", "mandateRevoked", "mandatePaymentAccepted", "bulkFileAccepted",
                "bulkFileRejected", "payRequestCreated", "payRequestAccepted", "payRequestRejected");
        assertThat(catalog.events().events()).containsKeys("loanCreated", "loanDisbursed", "loanPaymentMade", "creditReserved",
                "creditReleased", "paymentCreated", "paymentCompleted", "riskAssessed", "complianceScreened",
                "accountOpened", "accountFrozen", "accountUnfrozen", "accountClosed", "accountDebited", "accountCredited");
        assertThat(catalog.events().events().get("riskAssessed").monolith()).as("the monolith emits no risk event").isNull();
        assertThat(catalog.events().events().get("complianceScreened").monolith()).isNull();
        // AC-01: the AmanahFi Account aggregate registers plain event objects nobody in the monolith publishes (basis
        // registered, recorded by the oracle's accounts adapter); it has no close transition, so Closed is service-only
        for (String name : List.of("accountOpened", "accountFrozen", "accountUnfrozen", "accountDebited", "accountCredited")) {
            assertThat(catalog.events().events().get(name).monolith().basis()).as(name).isEqualTo("registered");
        }
        assertThat(catalog.events().events().get("accountClosed").monolith()).as("the monolith has no close").isNull();
        assertThat(catalog.events().events().get("accountCredited").service().type()).isEqualTo("CoreBanking.Account.Credited.v1");
        assertThat(catalog.events().events().get("accountCredited").fields().get("amount").as()).isEqualTo("decimal");

        assertThat(catalog.stores()).as("stores.yaml").isNotNull();
        assertThat(catalog.stores().outboxes()).containsOnlyKeys("svc-ln-loan-lifecycle", "svc-cus-profile-kyc",
                "svc-pay-initiation-settlement", "svc-rsk-decisioning", "svc-cmp-evidence", "svc-acc-accounts-ledger", "svc-of-consent-authorization",
                "svc-of-payee-verification", "svc-pay-recurring-mandates", "svc-pay-bulk-orchestration", "svc-pay-request-to-pay");
        assertThat(catalog.stores().outbox("svc-pay-recurring-mandates").orElseThrow().table()).isEqualTo("sc_pay_recurring_mandates.mandate_outbox_event");
        // the mandates and bulk services read the PSU's consent on the consent service, whose read can expire it
        assertThat(catalog.stores().outbox("svc-pay-recurring-mandates").orElseThrow().fanOut()).containsExactly("svc-of-consent-authorization");
        assertThat(catalog.stores().outbox("svc-pay-bulk-orchestration").orElseThrow().fanOut()).containsExactly("svc-of-consent-authorization");
        // services with no outbox at all: declared, so their rows compare an empty window instead of lacking a source
        assertThat(catalog.stores().withoutOutbox()).containsExactlyInAnyOrder("svc-of-atm-directory", "svc-of-open-products-catalog",
                "svc-of-personal-financial-data", "svc-of-business-financial-data", "svc-of-banking-metadata");
        // every service a scenario of a compared context calls is either an outbox or declared none, so a run of
        // that context never reads an unknown side silently
        ScenarioCatalog.load(CATALOG.resolve("scenarios")).stream().filter(sc -> catalog.events().compares(sc.context()))
                .flatMap(sc -> sc.steps().stream()).map(st -> catalog.serviceRoutes().route(st.operation()))
                .filter(java.util.Optional::isPresent).map(r -> r.get().service()).distinct().forEach(id ->
                        assertThat(catalog.stores().outbox(id).isPresent() || catalog.stores().declaresNone(id)).as(id + " in stores.yaml").isTrue());
        assertThat(catalog.stores().outbox("svc-ln-loan-lifecycle").orElseThrow().table()).isEqualTo("sc_ln_loan_lifecycle.outbox_event");
        // the ledger's outbox (V2__create_outbox.sql): created_seq is the watermark; it calls no other service
        assertThat(catalog.stores().outbox("svc-acc-accounts-ledger").orElseThrow().table()).isEqualTo("sc_acc_accounts_ledger.outbox_event");
        assertThat(catalog.stores().outbox("svc-acc-accounts-ledger").orElseThrow().seq()).isEqualTo("created_seq");
        assertThat(catalog.stores().outbox("svc-acc-accounts-ledger").orElseThrow().fanOut()).isEmpty();
        assertThat(catalog.stores().monolithReadTables()).contains("loans", "loan_installments", "customers");
        // review M2: the loan service reserves credit on the customer service; the payment service asks risk and
        // compliance (CustomerProfileHttpAdapter, RiskDecisioningHttpAdapter, ComplianceEvidenceHttpAdapter)
        assertThat(catalog.stores().outbox("svc-ln-loan-lifecycle").orElseThrow().fanOut()).containsExactly("svc-cus-profile-kyc");
        assertThat(catalog.stores().outbox("svc-pay-initiation-settlement").orElseThrow().fanOut())
                .containsExactlyInAnyOrder("svc-rsk-decisioning", "svc-cmp-evidence");
        assertThat(catalog.stores().outbox("svc-cus-profile-kyc").orElseThrow().fanOut()).isEmpty();

        assertThat(catalog.readBack()).as("state.yaml").isNotNull();
        assertThat(catalog.readBack().all()).containsKeys("loan.create", "loan.approve", "loan.reject", "loan.disburse", "loan.pay",
                "loan.cancel", "customer.create", "customer.updateCreditLimit", "customer.reserveCredit", "customer.releaseCredit",
                "payment.create", "payment.confirm", "payment.fail", "payment.cancel", "payment.refund", "risk.assess",
                "compliance.screen", "account.open", "account.freeze", "account.unfreeze", "account.close", "journal.post",
                "of.consent.create", "of.consent.authorize", "of.consent.revoke", "vrp.psu.authorize",
                "vrp.psu.revoke", "bulk.psu.authorize", "bulk.psu.revoke", "vrp.mandate.create", "vrp.payment.create", "rtp.create");
        catalog.readBack().all().forEach((operation, rb) -> {
            if (rb.reads("monolith")) {
                assertThat(catalog.monolithRoutes().route(rb.read())).as(operation + " read on the monolith").isPresent();
            }
            if (rb.reads("services")) {
                assertThat(catalog.serviceRoutes().route(rb.read())).as(operation + " read on the services").isPresent();
            }
            rb.fixedActor().ifPresent(actor -> assertThat(catalog.actors().all()).as(operation + " read-back actor").containsKey(actor));
            assertThat(catalog.readBack().writes(operation)).as(operation + " is a write").isTrue();
        });
        // the TPP writes are read back as whoever wrote (${step.actor}); the PSU's first-party authorise and withdraw
        // are read through the TPP path as the consent's TPP, and the one step whose consent belongs to TPP-002 says so
        assertThat(catalog.readBack().forOperation("of.consent.create").orElseThrow().fixedActor()).isEmpty();
        assertThat(catalog.readBack().forOperation("vrp.psu.authorize").orElseThrow().fixedActor()).contains("of_tpp_client");
        // what the answer carries but the store does not: the journal's replay flag and the collection's response
        // metadata on both sides; the echoed amount on the monolith only (the services' stored amount is compared)
        assertThat(catalog.readBack().all().entrySet().stream().filter(e -> !e.getValue().ignoreOn("monolith").isEmpty() || !e.getValue().ignoreOn("services").isEmpty())
                .map(e -> e.getKey() + "=" + e.getValue().ignoreOn("monolith") + "/" + e.getValue().ignoreOn("services")).toList())
                .containsExactly("journal.post=[$.replay]/[$.replay]",
                        "vrp.payment.create=[$.Meta.IdempotencyReplay, $.Data.InstructedAmount.Amount]/[$.Meta.IdempotencyReplay]");
        List<Scenario> shipped = ScenarioCatalog.load(CATALOG.resolve("scenarios"));
        List<String> readBackActors = shipped.stream().flatMap(sc -> sc.steps().stream().filter(st -> st.readBackActor() != null)
                .map(st -> sc.id() + "/" + st.id() + "=" + st.readBackActor())).toList();
        assertThat(readBackActors).containsExactly("LP-08-D02/psu-authorizes-other-tpp=of_tpp_other");
        shipped.stream().flatMap(s -> s.steps().stream()).filter(st -> st.readBackActor() != null)
                .forEach(st -> assertThat(catalog.actors().all()).containsKey(st.readBackActor()));
        // review M1: every write the catalog routes either has a read-back or is listed here as "not compared", each
        // for a reason state.yaml states: of.cop.confirm has no GET; the bulk uploads cannot be read back because the
        // monolith's status GET advances the file on every poll; vrp.mandate.revoke answers 204 with no body; rtp.accept
        // and rtp.reject because the monolith's cached status read contradicts its own decision
        List<String> writesWithoutReadBack = catalog.serviceRoutes().all().keySet().stream()
                .filter(catalog.readBack()::writes).filter(op -> catalog.readBack().forOperation(op).isEmpty()).sorted().toList();
        assertThat(writesWithoutReadBack).containsExactly(
                "bulk.file.upload", "bulk.file.upload.bearer", "bulk.file.upload.consent-as-sent", "bulk.file.upload.expired-consent",
                "bulk.file.upload.read-only-consent", "of.cop.confirm", "rtp.accept", "rtp.reject", "vrp.mandate.revoke");
        // AC-01: account writes are read back on both sides (the oracle reads the clearing counterparty it registered
        // back too); the journal entry's GET exists on the ledger only (the monolith has no journal), so journal.post is
        // read back on the services side only, replay (a fact about the call, not the entry) left out
        ReadBackTable.ReadBack journal = catalog.readBack().forOperation("journal.post").orElseThrow();
        assertThat(journal.read()).isEqualTo("journal.get");
        assertThat(journal.sides()).containsExactly("services");
        assertThat(journal.key()).containsEntry("journalEntryId", "$.journalEntryId");
        assertThat(journal.ignore()).containsExactly("$.replay");
        assertThat(catalog.monolithRoutes().route("journal.get")).as("the monolith has no journal to read").isEmpty();
        for (String op : List.of("account.open", "account.freeze", "account.unfreeze", "account.close")) {
            ReadBackTable.ReadBack rb = catalog.readBack().forOperation(op).orElseThrow();
            assertThat(rb.read()).as(op).isEqualTo("account.get");
            assertThat(rb.bothSides()).as(op).isTrue();
        }

        List<Scenario> migrated = ScenarioCatalog.load(CATALOG.resolve("scenarios")).stream().filter(Scenario::isMigrated).toList();
        assertThat(migrated).extracting(Scenario::id).containsExactlyInAnyOrder("LN-M01", "CU-M01");
        assertThat(migrated).extracting(Scenario::alignmentRow).containsExactlyInAnyOrder("LP-02", "CR-02");
        for (Scenario s : migrated) {
            assertThat(s.context()).isIn("loan", "customer");
            for (com.bank.parity.scenario.MigratedSpec.Read read : s.migrated().reads()) {
                Path projection = CATALOG.resolve(read.projection());
                assertThat(projection).as(s.id() + " projection").isRegularFile();
                assertThat(java.nio.file.Files.readString(projection).chars().filter(c -> c == '?').count())
                        .as(read.projection() + " binds the currency once").isEqualTo(1L);
                assertThat(catalog.serviceRoutes().route(read.operation())).as(read.operation()).isPresent();
            }
            s.migrated().derived().forEach((path, rule) -> {
                assertThat(catalog.classifier().rule(rule)).as(rule).isNotNull();
                // review m3: a derivation is documented by a match-less rule, never by a rule that also accepts differences
                assertThat(catalog.classifier().rule(rule).match()).as(s.id() + " " + path + " cites " + rule).isNull();
            });
        }
        // review M3: the dates loan-get.sql derives from create_date are declared, never compared as legacy fields
        Scenario loans = migrated.stream().filter(s -> s.id().equals("LN-M01")).findFirst().orElseThrow();
        assertThat(loans.migrated().derived()).containsEntry("$.approvalDate", "INT-LP02-DATES")
                .containsEntry("$.disbursementDate", "INT-LP02-DATES").containsEntry("$.maturityDate", "INT-LP02-DATES")
                .containsEntry("$.currency", "INT-LP02-CURRENCY");
        assertThat(catalog.classifier().rule("INT-LP02-DATES").owner()).isEqualTo("lending squad");
        // owner's round-11 answer 2026-10-17 19:14Z: the dates rule is approved; the currency rule waits on the legacy currency
        assertThat(catalog.classifier().rule("INT-LP02-DATES").approval().state()).isEqualTo(IntentionalDifference.Approval.State.APPROVED);
        assertThat(catalog.classifier().rule("INT-LP02-CURRENCY").approval().state()).isEqualTo(IntentionalDifference.Approval.State.PROPOSED);
        assertThat(CATALOG.resolve("migrated/seed/monolith-data.sql")).isRegularFile();
        // the credit position is a service-only read: the legacy rows answer it through the projection
        assertThat(catalog.serviceRoutes().route("customer.credit")).isPresent();
        assertThat(catalog.monolithRoutes().route("customer.credit")).isEmpty();

        // a monolith-silent event passes only through a pinned, proposed rule: exactly once, never twice
        DifferenceClassifier classifier = catalog.classifier();
        DifferenceContext risk = new DifferenceContext("RK-01", Set.of("happy-path"), "risk.assess", "assess");
        assertThat(classifier.classify(risk, new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        assertThat(classifier.classify(risk, new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "2")).verdict())
                .isEqualTo(Verdict.ADDITIVE);
        DifferenceContext compliance = new DifferenceContext("CP-01", Set.of("happy-path"), "compliance.screen", "screen");
        assertThat(classifier.classify(compliance, new Difference("$events.complianceScreened", DifferenceKind.ADDED_IN_SERVICE, null, "1")).verdict())
                .isEqualTo(Verdict.INTENTIONAL);
        // a read-only migrated scenario must keep the outboxes empty: nothing accepts an event there
        DifferenceContext migratedRead = new DifferenceContext("LN-M01", Set.of("migrated", "money"), "loan.get", "get@x");
        assertThat(classifier.classify(migratedRead, new Difference("$events.loanCreated", DifferenceKind.ADDED_IN_SERVICE, null, "1")).verdict())
                .isEqualTo(Verdict.ADDITIVE);
    }

    /**
     * Review round 12, B1: a count-pinned ADDED_IN_SERVICE event rule accepts one event where the monolith may emit
     * none, so the step it covers must also expect that event from the services side ({@code expectServiceEvents}
     * with the pinned count), or a service that writes nothing would pass; a rule cannot exist without the
     * expectation, and an expectation names only events the mapping knows. A rule whose event lands in whichever
     * window its tick falls (the bulk processor's Rejected) ties to the scenario's own expectation instead.
     */
    @Test
    void everyCountPinnedServiceEventRuleStepExpectsThatEventFromTheServicesSide() {
        ParityRun.Catalog catalog = ParityRun.Catalog.load(CATALOG);
        Map<String, Scenario> scenarios = ScenarioCatalog.load(CATALOG.resolve("scenarios")).stream()
                .collect(Collectors.toMap(Scenario::id, Function.identity()));
        java.util.regex.Pattern count = java.util.regex.Pattern.compile("\\$events\\.([A-Za-z]+)");
        List<String> problems = new ArrayList<>();
        int tied = 0;
        for (IntentionalDifference rule : catalog.classifier().rules()) {
            IntentionalDifference.Match m = rule.match();
            if (m == null || !m.kinds().contains(DifferenceKind.ADDED_IN_SERVICE)) {
                continue;
            }
            List<String> names = m.paths().stream().map(count::matcher).filter(java.util.regex.Matcher::matches).map(x -> x.group(1)).toList();
            if (names.isEmpty()) {
                continue;
            }
            java.util.Set<String> keys = new java.util.LinkedHashSet<>(m.steps());
            keys.addAll(m.stepValues().keySet());
            if (keys.isEmpty()) {
                problems.add(rule.id() + ": a count-pinned event rule must name its steps (steps or stepValues)");
                continue;
            }
            for (String key : keys) {
                String scenarioId = key.substring(0, key.indexOf('/'));
                String stepId = key.substring(key.indexOf('/') + 1);
                Scenario scenario = scenarios.get(scenarioId);
                if (scenario == null) {
                    problems.add(rule.id() + ": " + key + " names no shipped scenario");
                    continue;
                }
                Step step = scenario.steps().stream().filter(st -> st.id().equals(stepId)).findFirst().orElse(null);
                for (String name : names) {
                    String path = "$events." + name;
                    List<String> pins = m.stepValues().getOrDefault(key, Map.of()).getOrDefault(path, m.serviceValues().get(path));
                    if (pins == null) {
                        continue; // this step's entry pins another of the rule's events
                    }
                    if (pins.size() != 1) {
                        problems.add(rule.id() + ": " + key + " pins " + path + " to more than one count " + pins);
                        continue;
                    }
                    Integer expected = Integer.valueOf(pins.getFirst());
                    if (scenario.expectServiceEvents().containsKey(name)) {
                        if (stepId.equals(ScenarioRunner.END_STEP) || step != null) {
                            tied++;
                            continue; // the scenario expects the event over all its windows; the rule says in which
                        }
                    }
                    if (step == null) {
                        problems.add(rule.id() + ": " + key + " names no step of " + scenarioId);
                    } else if (!expected.equals(step.expectServiceEvents().get(name))) {
                        problems.add(rule.id() + ": " + key + " accepts " + expected + " " + name + " but the step expects "
                                + step.expectServiceEvents().get(name));
                    } else {
                        tied++;
                    }
                }
            }
        }
        assertThat(problems).isEmpty();
        assertThat(tied).isGreaterThan(200);
        // every expectation names an event the mapping knows, in a context the mapping compares
        for (Scenario sc : scenarios.values()) {
            java.util.Set<String> expected = new java.util.LinkedHashSet<>(sc.expectServiceEvents().keySet());
            sc.steps().forEach(st -> expected.addAll(st.expectServiceEvents().keySet()));
            if (!expected.isEmpty()) {
                assertThat(catalog.events().compares(sc.context())).as(sc.id() + " context compared").isTrue();
                assertThat(catalog.events().events().keySet()).as(sc.id() + " expects").containsAll(expected);
            }
        }
        // the two timing-dependent events: one Rejected per file over the scenario, one Expired on D13's read
        assertThat(scenarios.get("LP-09-D08").expectServiceEvents()).containsExactly(Map.entry("bulkFileRejected", 1));
        assertThat(scenarios.get("LP-09-D09").expectServiceEvents()).containsExactly(Map.entry("bulkFileRejected", 1));
        assertThat(catalog.classifier().rule("INT-EV-BULK-FILE-REJECTED").match().steps()).contains("LP-09-D08/~end", "LP-09-D09/~end");
        assertThat(scenarios.get("LP-09-D13").steps().stream().filter(st -> st.id().equals("read-expired")).findFirst().orElseThrow()
                .expectServiceEvents()).containsExactly(Map.entry("consentExpired", 1));
    }

    /**
     * Round-12 re-check, RM1: a rule accepts a service-only event's key and field leaves only where it pins them, so
     * every rule accepting an ADDED_IN_SERVICE event count pins {@code $events.<name>[*].key} (in serviceValues or
     * in each stepValues entry that pins the count) to the scenario's captured id, a fixed id or a shape; an approved
     * rule records the narrowing in its description, with its approval unchanged.
     */
    @Test
    void everyServiceOnlyEventRulePinsTheEventsKey() {
        ParityRun.Catalog catalog = ParityRun.Catalog.load(CATALOG);
        java.util.regex.Pattern count = java.util.regex.Pattern.compile("\\$events\\.([A-Za-z]+)");
        List<String> problems = new ArrayList<>();
        int pinned = 0;
        for (IntentionalDifference rule : catalog.classifier().rules()) {
            IntentionalDifference.Match m = rule.match();
            if (m == null || !m.kinds().contains(DifferenceKind.ADDED_IN_SERVICE)) {
                continue;
            }
            List<String> names = m.paths().stream().map(count::matcher).filter(java.util.regex.Matcher::matches).map(x -> x.group(1)).toList();
            if (names.isEmpty()) {
                continue;
            }
            for (String name : names) {
                String path = "$events." + name;
                String key = path + "[*].key";
                if (!m.paths().contains(key)) {
                    problems.add(rule.id() + ": paths do not list " + key);
                }
                if (m.stepValues().isEmpty()) {
                    if (m.serviceValues().containsKey(path) && !m.serviceValues().containsKey(key)) {
                        problems.add(rule.id() + ": serviceValues pin " + path + " but not " + key);
                    }
                } else {
                    // under stepValues a step accepts the count its entry (or serviceValues) pins: that step must pin the key too
                    for (Map.Entry<String, Map<String, List<String>>> step : m.stepValues().entrySet()) {
                        boolean countHere = step.getValue().containsKey(path) || m.serviceValues().containsKey(path);
                        if (countHere && !step.getValue().containsKey(key) && !m.serviceValues().containsKey(key)) {
                            problems.add(rule.id() + ": " + step.getKey() + " accepts " + path + " but pins no " + key);
                        }
                    }
                }
                List<String> pins = new ArrayList<>(m.serviceValues().getOrDefault(key, List.of()));
                m.stepValues().values().forEach(v -> pins.addAll(v.getOrDefault(key, List.of())));
                if (pins.isEmpty()) {
                    problems.add(rule.id() + ": " + key + " is not pinned");
                } else {
                    pinned++;
                }
            }
            if (rule.approved()) {
                assertThat(rule.description()).as(rule.id())
                        .containsIgnoringCase("narrowed on 2026-10-17 after review: key and fields pinned; no widening");
                assertThat(rule.approval().approvedBy()).as(rule.id()).isEqualTo("COPUR");
                assertThat(rule.approval().approvedOn()).as(rule.id()).isEqualTo("2026-10-17");
            }
        }
        assertThat(problems).isEmpty();
        assertThat(pinned).isGreaterThanOrEqualTo(20);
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
        // consent 942336d (open-finance decision 4): fullBalancesGranted, false, on exactly the OF-01 answers the
        // 2026-10-17 run showed it on (INT-OF-CONSENT-FULL-BALANCES-GRANT-FLAG, proposed); true is another grant path
        Difference flagFalse = new Difference("$.fullBalancesGranted", DifferenceKind.ADDED_IN_SERVICE, null, "false");
        Difference flagTrue = new Difference("$.fullBalancesGranted", DifferenceKind.ADDED_IN_SERVICE, null, "true");
        List<Probe> probes = List.of(
                new Probe("OF-CON-01", "create", "of.consent.create", flagFalse, Verdict.INTENTIONAL),
                new Probe("OF-CON-01", "get-pending", "of.consent.get", flagFalse, Verdict.INTENTIONAL),
                new Probe("OF-CON-01", "get-authorized", "of.consent.get", flagFalse, Verdict.INTENTIONAL),
                new Probe("OF-CON-02", "create", "of.consent.create", flagFalse, Verdict.INTENTIONAL),
                new Probe("OF-CON-02", "revoke", "of.consent.revoke", flagFalse, Verdict.INTENTIONAL),
                new Probe("OF-CON-03", "create", "of.consent.create", flagFalse, Verdict.INTENTIONAL),
                new Probe("OF-CON-03", "list", "of.consent.list",
                        new Difference("$[0].fullBalancesGranted", DifferenceKind.ADDED_IN_SERVICE, null, "false"), Verdict.INTENTIONAL),
                new Probe("OF-CON-05", "create", "of.consent.create", flagFalse, Verdict.INTENTIONAL),
                new Probe("OF-CON-08", "create", "of.consent.create", flagFalse, Verdict.INTENTIONAL),
                new Probe("OF-CON-01", "create", "of.consent.create", flagTrue, Verdict.ADDITIVE),
                new Probe("OF-CON-01", "authorize", "of.consent.authorize", flagFalse, Verdict.ADDITIVE),
                new Probe("OF-CON-08", "other-tpp-reads", "of.consent.get", flagFalse, Verdict.ADDITIVE),
                new Probe("OF-CON-03", "list", "of.consent.list",
                        new Difference("$[1].fullBalancesGranted", DifferenceKind.ADDED_IN_SERVICE, null, "false"), Verdict.ADDITIVE),
                new Probe("OF-CON-04", "create", "of.consent.create", flagFalse, Verdict.ADDITIVE),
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
                // owner's decision 2026-10-17 19:14Z: the schedule-balance rules are rejected, so the service's
                // amortised balance is a regression against the monolith's principal-only balance, and so are LN-11's
                // DISBURSED status after a principal payoff and the payment it then accepts (monolith 500)
                new Probe("LN-01", "create", "loan.create",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10000", "10691.12"), Verdict.REGRESSION),
                new Probe("LN-11", "payoff", "loan.pay",
                        new Difference("$.status", DifferenceKind.VALUE, "\"FULLY_PAID\"", "\"DISBURSED\""), Verdict.REGRESSION),
                new Probe("LN-11", "pay-after-payoff", "loan.pay",
                        new Difference("status", DifferenceKind.STATUS, "500", "200"), Verdict.REGRESSION),
                // INT-VRP-COLLECTION-AMOUNT-AT-SCALE (proposed, mandates afb17b5): the service answers a whole
                // collection at the currency scale it stores ("25.00"); the monolith echoes the request ("25") but
                // stores and reads back "25.00". The rule holds both sides (amountAtScale 2: equal figures, the
                // service's at AED scale), so a different monolith figure, a different service figure, the wrong
                // scale and any other step stay regressions (round-13 DevSecOps finding on a service-only pin)
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"25\"", "\"25.00\""), Verdict.INTENTIONAL),
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"26\"", "\"25.00\""), Verdict.REGRESSION),
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"250\"", "\"25.00\""), Verdict.REGRESSION),
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"25\"", "\"25.01\""), Verdict.REGRESSION),
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"25\"", "\"250\""), Verdict.REGRESSION),
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"25\"", "\"25.0\""), Verdict.REGRESSION),
                new Probe("LP-08-S03", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"25\"", "\"25.00\""), Verdict.REGRESSION),
                // round-13 DevSecOps should-fix: a sign or trailing text on either side is not the figure; a leading
                // plus is refused outright (no side writes an amount that way). Through the shipped registry these
                // six probes exercise only the rule's serviceValues pin, and they were REGRESSION before 250363e
                // (correction to that commit's message, which counted them among its red probes); the two-sided
                // amountAtScale parser check lives in DifferenceClassifierTest
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"-25\"", "\"25.00\""), Verdict.REGRESSION),
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"+25\"", "\"25.00\""), Verdict.REGRESSION),
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"25abc\"", "\"25.00\""), Verdict.REGRESSION),
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"25\"", "\"-25.00\""), Verdict.REGRESSION),
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"25\"", "\"+25.00\""), Verdict.REGRESSION),
                new Probe("LP-08-S04", "collect", "vrp.payment.create",
                        new Difference("$.Data.InstructedAmount.Amount", DifferenceKind.VALUE, "\"25\"", "\"25.00abc\""), Verdict.REGRESSION),
                // INT-OF-BFD-ENTITLEMENT-FROM-SCOPES (pending_decision, expires 2026-11-08): the monolith masks the
                // RESTRICTED consent's balances to "****" and answers X-OF-Entitlement RESTRICTED (monolith
                // CorporateBalancesResponse and CorporateTreasuryController, which the open-finance oracle serves);
                // the rule pins that monolith side per step, so an unmasked or differently masked monolith figure and
                // another entitlement stay regressions
                new Probe("OF-BFD-02", "balances-restricted", "of.bfd.balances",
                        new Difference("$.Data.Balance[0].Amount.Amount", DifferenceKind.VALUE, "\"****\"", "\"15000.00\""), Verdict.INTENTIONAL),
                new Probe("OF-BFD-02", "balances-restricted", "of.bfd.balances",
                        new Difference("$.Data.Balance[1].Amount.Amount", DifferenceKind.VALUE, "\"****\"", "\"14250.35\""), Verdict.INTENTIONAL),
                new Probe("OF-BFD-02", "balances-restricted", "of.bfd.balances",
                        new Difference("$headers.X-OF-Entitlement", DifferenceKind.VALUE, "RESTRICTED", "FULL"), Verdict.INTENTIONAL),
                new Probe("OF-BFD-02", "balances-restricted", "of.bfd.balances",
                        new Difference("$.Data.Balance[0].Amount.Amount", DifferenceKind.VALUE, "\"14250.35\"", "\"15000.00\""), Verdict.REGRESSION),
                new Probe("OF-BFD-02", "balances-restricted", "of.bfd.balances",
                        new Difference("$.Data.Balance[0].Amount.Amount", DifferenceKind.VALUE, "\"***\"", "\"15000.00\""), Verdict.REGRESSION),
                new Probe("OF-BFD-02", "balances-restricted", "of.bfd.balances",
                        new Difference("$headers.X-OF-Entitlement", DifferenceKind.VALUE, "PARTIAL", "FULL"), Verdict.REGRESSION),
                new Probe("OF-BFD-02", "balances-restricted", "of.bfd.balances",
                        new Difference("$.Data.Balance[0].Amount.Amount", DifferenceKind.VALUE, "\"****\"", "\"15000.01\""), Verdict.REGRESSION),
                // INT-BULK-REPORT-AMOUNT-MINOR-UNITS (approved COPUR 2026-10-17, narrowed 2026-10-18): the report
                // item amount at the currency's minor units, held on both sides per step. The 2026-10-17 LP-09 run
                // showed the monolith's "1500.00" against the service's "1500" (JPY) and "1.23" against "1.234"
                // (KWD); monolithStepValues pins those monolith figures, so a different monolith figure on the same
                // step, or one step's pair on the other step, stays a regression (round-13 DevSecOps finding: a
                // stepValues pin alone never reads the monolith side)
                new Probe("LP-09-D10", "report-jpy", "bulk.file.report",
                        new Difference("$.Data.Items[0].Amount", DifferenceKind.VALUE, "\"1500.00\"", "\"1500\""), Verdict.INTENTIONAL),
                new Probe("LP-09-D10", "report-jpy", "bulk.file.report",
                        new Difference("$.Data.Items[0].Amount", DifferenceKind.VALUE, "\"1499.00\"", "\"1500\""), Verdict.REGRESSION),
                new Probe("LP-09-D10", "report-jpy", "bulk.file.report",
                        new Difference("$.Data.Items[0].Amount", DifferenceKind.VALUE, "\"15000.00\"", "\"1500\""), Verdict.REGRESSION),
                new Probe("LP-09-D10", "report-kwd", "bulk.file.report",
                        new Difference("$.Data.Items[0].Amount", DifferenceKind.VALUE, "\"1.23\"", "\"1.234\""), Verdict.INTENTIONAL),
                new Probe("LP-09-D10", "report-kwd", "bulk.file.report",
                        new Difference("$.Data.Items[0].Amount", DifferenceKind.VALUE, "\"1.24\"", "\"1.234\""), Verdict.REGRESSION),
                new Probe("LP-09-D10", "report-kwd", "bulk.file.report",
                        new Difference("$.Data.Items[0].Amount", DifferenceKind.VALUE, "\"12.30\"", "\"1.234\""), Verdict.REGRESSION),
                new Probe("LP-09-D10", "report-jpy", "bulk.file.report",
                        new Difference("$.Data.Items[0].Amount", DifferenceKind.VALUE, "\"1.23\"", "\"1.234\""), Verdict.REGRESSION),
                // INT-LN-MIGRATED-PRINCIPAL-ONLY (proposed, Lending option (a), user card pending): on LN-M01's five
                // open flat-rate loans the legacy rows carry principal plus interest on the unpaid installments and
                // the principal-only backfill answers the unpaid principal; both sides are pinned per loan step to
                // the figures the 2026-10-18 LP-02 run showed. A different figure on either side, one loan's pair on
                // another loan's step, any balance difference on the fully paid a1 and e1 (0.00 on both sides in
                // that run) and any other field stay regressions
                new Probe("LN-M01", "get@bbbbbbbb-0000-4000-8000-0000000000b1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10800.00", "9000.00"), Verdict.INTENTIONAL),
                new Probe("LN-M01", "get@cccccccc-0000-4000-8000-0000000000c1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "32400.00", "21600.00"), Verdict.INTENTIONAL),
                new Probe("LN-M01", "get@dddddddd-0000-4000-8000-0000000000d1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "11999.97", "10000.00"), Verdict.INTENTIONAL),
                new Probe("LN-M01", "get@ffffffff-0000-4000-8000-0000000000f1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "13200.00", "12000.00"), Verdict.INTENTIONAL),
                new Probe("LN-M01", "get@ffffffff-0000-4000-8000-0000000000f2", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "13200.00", "12000.00"), Verdict.INTENTIONAL),
                // a wrong monolith figure (one installment short), a wrong service figure (one cent over)
                new Probe("LN-M01", "get@bbbbbbbb-0000-4000-8000-0000000000b1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "9600.00", "9000.00"), Verdict.REGRESSION),
                new Probe("LN-M01", "get@bbbbbbbb-0000-4000-8000-0000000000b1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10800.00", "9000.01"), Verdict.REGRESSION),
                // swapped loans: b1's monolith figure with c1's service figure, on either loan's step
                new Probe("LN-M01", "get@bbbbbbbb-0000-4000-8000-0000000000b1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10800.00", "21600.00"), Verdict.REGRESSION),
                new Probe("LN-M01", "get@cccccccc-0000-4000-8000-0000000000c1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "10800.00", "21600.00"), Verdict.REGRESSION),
                // the fully paid loans are not listed: any balance difference there is a regression
                new Probe("LN-M01", "get@aaaaaaaa-0000-4000-8000-0000000000a1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "6600.00", "0.00"), Verdict.REGRESSION),
                new Probe("LN-M01", "get@aaaaaaaa-0000-4000-8000-0000000000a1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "0.00", "6000.00"), Verdict.REGRESSION),
                new Probe("LN-M01", "get@eeeeeeee-0000-4000-8000-0000000000e1", "loan.get",
                        new Difference("$.outstandingBalance", DifferenceKind.VALUE, "3300.00", "0.00"), Verdict.REGRESSION),
                // the other legacy money stays compared exactly on a listed step
                new Probe("LN-M01", "get@bbbbbbbb-0000-4000-8000-0000000000b1", "loan.get",
                        new Difference("$.principalAmount", DifferenceKind.VALUE, "12000.00", "9000.00"), Verdict.REGRESSION),
                new Probe("LN-M01", "get@bbbbbbbb-0000-4000-8000-0000000000b1", "loan.get",
                        new Difference("$.monthlyPayment", DifferenceKind.VALUE, "1200.00", "1000.00"), Verdict.REGRESSION),
                // INT-LN-PAYOFF-REFUSAL-STATUS (proposed, loan 7429afa): on a fully paid loan the service refuses a
                // further payment with 409 INVALID_LOAN_STATE where the monolith crashes with 500; any other code,
                // and an accepted payment (500 -> 200 above), stay regressions
                new Probe("LN-11", "pay-after-payoff", "loan.pay",
                        new Difference("status", DifferenceKind.STATUS, "500", "409"), Verdict.INTENTIONAL,
                        "{\"code\":\"INVALID_LOAN_STATE\",\"message\":\"Loan is fully paid\"}"),
                new Probe("LN-11", "pay-after-payoff", "loan.pay",
                        new Difference("status", DifferenceKind.STATUS, "500", "409"), Verdict.REGRESSION,
                        "{\"code\":\"LOAN_NOT_FOUND\",\"message\":\"Loan is fully paid\"}"),
                new Probe("OF-ATM-01", "all", "of.atm.list",
                        new Difference("$.Links.Self", DifferenceKind.VALUE, "\"/open-finance/v1/atms\"",
                                "\"http://evil.example/x\""), Verdict.REGRESSION),
                new Probe("OF-CON-04", "expiry-beyond-365-days", "of.consent.create",
                        new Difference("status", DifferenceKind.STATUS, "201", "400"), Verdict.INTENTIONAL),
                new Probe("OF-CON-04", "expiry-367-days", "of.consent.create",
                        new Difference("status", DifferenceKind.STATUS, "201", "400"), Verdict.INTENTIONAL),
                // the earlier 90-day cap refusing 200 days ahead is no longer intentional
                new Probe("OF-CON-04", "expiry-within-365-days", "of.consent.create",
                        new Difference("status", DifferenceKind.STATUS, "201", "400"), Verdict.REGRESSION),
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
                // an unknown consent id: one 404 with the consent service's fixed NOT_FOUND body, and only that
                new Probe("OF-CON-06", "get", "of.consent.get",
                        new Difference("$", DifferenceKind.TYPE, "null",
                                "{\"code\":\"NOT_FOUND\",\"message\":\"consent not found\"}"), Verdict.INTENTIONAL),
                new Probe("OF-CON-06", "revoke", "of.consent.revoke",
                        new Difference("$", DifferenceKind.TYPE, "null",
                                "{\"code\":\"NOT_FOUND\",\"message\":\"consent not found\"}"), Verdict.INTENTIONAL),
                new Probe("OF-CON-06", "get", "of.consent.get",
                        new Difference("$", DifferenceKind.TYPE, "null",
                                "{\"code\":\"NOT_FOUND\",\"message\":\"consent CONSENT-DOES-NOT-EXIST not found\"}"),
                        Verdict.REGRESSION),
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
                // live core run 2026-10-17 (LP-01) saw the schedule balance in loanPaymentMade too and no loanFullyPaid
                // on LN-11's payoff; the owner rejected the schedule-balance rules on 2026-10-17 19:14Z, so the event
                // figures are regressions like the response (the service must keep the principal-only balance)
                new Probe("LN-10", "pay", "loan.pay",
                        new Difference("$events.loanPaymentMade[0].previousBalance", DifferenceKind.VALUE, "\"10000.00\"", "\"10691.12\""), Verdict.REGRESSION),
                new Probe("LN-10", "pay", "loan.pay",
                        new Difference("$events.loanPaymentMade[0].newBalance", DifferenceKind.VALUE, "\"9554.54\"", "\"10245.66\""), Verdict.REGRESSION),
                new Probe("LN-10", "pay", "loan.pay",
                        new Difference("$events.loanPaymentMade[0].newBalance", DifferenceKind.VALUE, "\"9554.54\"", "\"10245.67\""), Verdict.REGRESSION),
                new Probe("LN-11", "payoff", "loan.pay",
                        new Difference("$events.loanPaymentMade[0].previousBalance", DifferenceKind.VALUE, "\"10000.00\"", "\"10691.12\""), Verdict.REGRESSION),
                new Probe("LN-11", "payoff", "loan.pay",
                        new Difference("$events.loanPaymentMade[0].newBalance", DifferenceKind.VALUE, "\"0.00\"", "\"691.12\""), Verdict.REGRESSION),
                new Probe("LN-11", "payoff", "loan.pay",
                        new Difference("$events.loanPaymentMade[0].newBalance", DifferenceKind.VALUE, "\"0.00\"", "\"691.13\""), Verdict.REGRESSION),
                new Probe("LN-11", "payoff", "loan.pay",
                        new Difference("$events.loanPaymentMade[0].paymentAmount", DifferenceKind.VALUE, "\"10000.00\"", "\"10691.12\""), Verdict.REGRESSION),
                new Probe("LN-11", "payoff", "loan.pay",
                        new Difference("$events.loanFullyPaid", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.REGRESSION),
                new Probe("LN-10", "pay", "loan.pay",
                        new Difference("$events.loanFullyPaid", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.REGRESSION),
                new Probe("LN-11", "payoff", "loan.pay",
                        new Difference("$events.loanPaymentMade", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.REGRESSION),
                // live core run 2026-10-17 (CR-01): a replayed credit movement moves nothing on the service, so it
                // emits no creditReleased / creditReserved while the monolith, applying it again, does; only on the replays
                new Probe("CU-14", "replay-release", "customer.releaseCredit",
                        new Difference("$events.creditReleased", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.INTENTIONAL),
                new Probe("CU-14", "replay-reserve", "customer.reserveCredit",
                        new Difference("$events.creditReserved", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.INTENTIONAL),
                new Probe("CU-14", "replay-release", "customer.releaseCredit",
                        new Difference("$events.creditReserved", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.REGRESSION),
                new Probe("CU-14", "release", "customer.releaseCredit",
                        new Difference("$events.creditReleased", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.REGRESSION),
                new Probe("CU-14", "reserve", "customer.reserveCredit",
                        new Difference("$events.creditReserved", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.REGRESSION),
                // live core run 2026-10-17 (LP-05): a payment fans out to risk and compliance, whose outboxes hold one
                // assessment and one screening per created payment; PM-06 and PM-16 are refused by both sides after
                // the risk call (one assessment, no screening); nothing on a validation refusal (PM-03)
                new Probe("PM-01", "create", "payment.create",
                        new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.INTENTIONAL),
                new Probe("PM-01", "create", "payment.create",
                        new Difference("$events.complianceScreened", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.INTENTIONAL),
                new Probe("PM-01", "create", "payment.create",
                        new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "2"), Verdict.ADDITIVE),
                new Probe("PM-10", "create-2", "payment.create",
                        new Difference("$events.complianceScreened", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.INTENTIONAL),
                new Probe("PM-06", "round-amount", "payment.create",
                        new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.INTENTIONAL),
                new Probe("PM-06", "round-amount", "payment.create",
                        new Difference("$events.complianceScreened", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                new Probe("PM-16", "above-100000", "payment.create",
                        new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.INTENTIONAL),
                new Probe("PM-03", "zero-amount", "payment.create",
                        new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                // re-check N3: the rules' own text says these steps are refused before the risk call; an assessment or a
                // screening there would be a side effect of an unauthorised create, never accepted
                new Probe("PM-12", "officer-creates", "payment.create",
                        new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                new Probe("PM-12", "officer-creates", "payment.create",
                        new Difference("$events.complianceScreened", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                new Probe("PM-13", "pays-for-someone-else", "payment.create",
                        new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                new Probe("PM-13", "pays-for-someone-else", "payment.create",
                        new Difference("$events.complianceScreened", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                new Probe("PM-05", "over-balance", "payment.create",
                        new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                new Probe("RK-05", "first", "risk.assess",
                        new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.INTENTIONAL),
                new Probe("CP-05", "not-pep-large", "compliance.screen",
                        new Difference("$events.complianceScreened", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.INTENTIONAL),
                // re-check N1: where the monolith refused and the service accepted, the service's events are its own
                // behaviour, accepted only with the count pinned to exactly one on exactly that step (live run 2026-10-17)
                new Probe("LN-18", "next-loan", "loan.create",
                        new Difference("$events.loanCreated", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.INTENTIONAL),
                new Probe("LN-18", "next-loan", "loan.create",
                        new Difference("$events.loanCreated", DifferenceKind.ADDED_IN_SERVICE, null, "2"), Verdict.ADDITIVE),
                new Probe("LN-18", "next-loan", "loan.create",
                        new Difference("$events.loanDisbursed", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                new Probe("LN-18", "create", "loan.create",
                        new Difference("$events.loanCreated", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                new Probe("CU-13", "service-reserves", "customer.reserveCredit",
                        new Difference("$events.creditReserved", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.INTENTIONAL),
                new Probe("CU-13", "service-reserves", "customer.reserveCredit",
                        new Difference("$events.creditReserved", DifferenceKind.ADDED_IN_SERVICE, null, "2"), Verdict.ADDITIVE),
                new Probe("CU-13", "service-reserves", "customer.reserveCredit",
                        new Difference("$events.creditReleased", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                // no rule accepts the payment after a principal payoff any more (owner's decision 2026-10-17 19:14Z): the
                // step fails on its status (500 -> 200, probed above); the event it adds is unaccepted, so ADDITIVE
                new Probe("LN-11", "pay-after-payoff", "loan.pay",
                        new Difference("$events.loanPaymentMade", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
                new Probe("LN-11", "pay-after-payoff", "loan.pay",
                        new Difference("$events.loanPaymentMade", DifferenceKind.ADDED_IN_SERVICE, null, "2"), Verdict.ADDITIVE),
                new Probe("LN-11", "payoff", "loan.pay",
                        new Difference("$events.loanPaymentMade", DifferenceKind.ADDED_IN_SERVICE, null, "1"), Verdict.ADDITIVE),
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
     * The repository owner's round-11 answer ("accept all recommendations", 2026-10-17 19:14Z): thirteen rules are approved
     * by COPUR on 2026-10-17, the five loan schedule-balance rules are rejected and gone (the loan service keeps the
     * monolith's principal-only balance), and the rules the answer did not reach keep their state.
     */
    @Test
    void theShippedRegistryCarriesTheOwnersRoundElevenDecision() {
        DifferenceClassifier classifier = ParityRun.Catalog.load(CATALOG).classifier();
        List<String> approvedInRoundEleven = List.of(
                "INT-EV-LOAN-DISBURSE-GUARD-CREATED", "INT-LP02-STATUS", "INT-LP02-RATE-BASIS", "INT-LP02-ANNUAL-RATE",
                "INT-LP02-DATES", "INT-EV-LOAN-CUSTOMER-RESERVATION", "INT-EV-SERVICE-CREDIT-CALLS",
                "INT-EV-CUS-CREDIT-REPLAY-SILENT", "INT-EV-CUS-CREDIT-REPLAY-SILENT-RESERVE", "INT-EV-RISK-ASSESSED",
                "INT-EV-CMP-SCREENED", "INT-CR02-STEP3A", "INT-OF-CONSENT-UNKNOWN-UNIFORM-404-BODY");
        assertThat(approvedInRoundEleven).hasSize(13);
        for (String id : approvedInRoundEleven) {
            IntentionalDifference rule = classifier.rule(id);
            assertThat(rule).as(id).isNotNull();
            assertThat(rule.approval().state()).as(id).isEqualTo(IntentionalDifference.Approval.State.APPROVED);
            assertThat(rule.approval().approvedBy()).as(id).isEqualTo("COPUR");
            assertThat(rule.approval().approvedOn()).as(id).isEqualTo("2026-10-17");
            assertThat(rule.expires()).as(id + " carries no expiry once approved").isNull();
        }
        List<String> rejected = List.of("INT-LOAN-SCHEDULE-BALANCE", "INT-LOAN-PRINCIPAL-PAYOFF",
                "INT-EV-LOAN-SCHEDULE-BALANCE", "INT-EV-LOAN-PRINCIPAL-PAYOFF", "INT-EV-LOAN-PRINCIPAL-PAYOFF-PAYMENT");
        for (String id : rejected) {
            assertThat(classifier.rule(id)).as(id + " was rejected and removed").isNull();
        }
        // untouched by the answer: the explicit-grant decision stays pending, the currency rules stay proposed
        IntentionalDifference entitlement = classifier.rule("INT-OF-BFD-ENTITLEMENT-FROM-SCOPES");
        assertThat(entitlement.approval().state()).isEqualTo(IntentionalDifference.Approval.State.PENDING_DECISION);
        assertThat(entitlement.expires()).isEqualTo("2026-11-08");
        for (String id : List.of("INT-LP02-CURRENCY", "INT-CURRENCY", "INT-CR02-KYC-MIGRATED")) {
            assertThat(classifier.rule(id).approval().state()).as(id).isEqualTo(IntentionalDifference.Approval.State.PROPOSED);
        }
        assertThat(classifier.rules().stream().filter(r -> r.approval().state() == IntentionalDifference.Approval.State.PENDING_DECISION))
                .extracting(IntentionalDifference::id).containsExactly("INT-OF-BFD-ENTITLEMENT-FROM-SCOPES");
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
