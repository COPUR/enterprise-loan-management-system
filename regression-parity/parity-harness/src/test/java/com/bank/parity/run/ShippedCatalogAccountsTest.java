package com.bank.parity.run;

import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.DifferenceContext;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.classify.Verdict;
import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Probes for the accounts ledger rules (alignment row AC-01, INT-ACC-*): each accepts only the pinned answer of
 * svc-acc-accounts-ledger, so a wrong balance, another error code or an unlisted step stays a regression. Kept
 * apart from {@link ShippedCatalogTest}'s probe list so the row can be added without editing it.
 */
class ShippedCatalogAccountsTest {

    private static final Path CATALOG = Path.of("../catalog");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    record Probe(String scenario, String step, String operation, Difference diff, Verdict expected, String serviceBody) {
        Probe(String scenario, String step, String operation, Difference diff, Verdict expected) {
            this(scenario, step, operation, diff, expected, null);
        }
    }

    private static Difference added(String path, String serviceValue) {
        return new Difference(path, DifferenceKind.ADDED_IN_SERVICE, null, serviceValue);
    }

    private static Difference status(String monolith, String service) {
        return new Difference("status", DifferenceKind.STATUS, monolith, service);
    }

    @Test
    void everyAccountsRuleIsProposedByTheCoreBankingSquadAndNamesAccountsScenarios() {
        DifferenceClassifier classifier = ParityRun.Catalog.load(CATALOG).classifier();
        List<IntentionalDifference> rules = classifier.rules().stream().filter(r -> r.id().startsWith("INT-ACC-")).toList();

        assertThat(rules).extracting(IntentionalDifference::id).containsExactlyInAnyOrder(
                "INT-ACC-VIEW-FIELDS-NOT-CARRIED", "INT-ACC-VIEW-ADDED", "INT-ACC-JOURNAL-RESPONSE",
                "INT-ACC-INSUFFICIENT-FUNDS-422", "INT-ACC-NOT-OPERATIONAL-422", "INT-ACC-INVALID-STATE-409",
                "INT-ACC-UNIFORM-404", "INT-ACC-NOT-FOUND-404", "INT-ACC-CLOSE-NOT-IN-MONOLITH", "INT-ACC-CLOSED-STATE",
                "INT-ACC-CLOSED-REFUSES-POSTINGS-422", "INT-ACC-CLOSED-REFUSES-FREEZE-409", "INT-ACC-JOURNAL-REPLAY-200",
                "INT-ACC-JOURNAL-REPLAY-POSITION", "INT-ACC-REFERENCE-REUSED-409", "INT-ACC-OPEN-REPLAY",
                "INT-ACC-OPEN-IDEMPOTENCY-KEY-400", "INT-ACC-DOUBLE-ENTRY-422", "INT-ACC-POSTING-INPUT-400",
                "INT-ACC-ERROR-400", "INT-ACC-WALLETS-NOT-CARRIED-OVER");
        // the event side of the row (round 12): every one proposed by the same squad, and none approved yet
        List<IntentionalDifference> eventRules = classifier.rules().stream().filter(r -> r.id().startsWith("INT-EV-ACC-")).toList();
        assertThat(eventRules).extracting(IntentionalDifference::id).containsExactlyInAnyOrder(
                "INT-EV-ACC-COUNTERPARTY-OPENED", "INT-EV-ACC-COUNTERPARTY-DEBIT", "INT-EV-ACC-COUNTERPARTY-CREDIT",
                "INT-EV-ACC-CLOSED", "INT-EV-ACC-OPEN-REPLAY-SILENT", "INT-EV-ACC-JOURNAL-REPLAY-SILENT",
                "INT-EV-ACC-ISLAMIC-FLAG-IN-OPENED", "INT-EV-ACC-WALLET-EVENT-NOT-CARRIED");
        for (IntentionalDifference rule : java.util.stream.Stream.concat(rules.stream(), eventRules.stream()).toList()) {
            assertThat(rule.owner()).as(rule.id()).isEqualTo("core banking squad");
            assertThat(rule.decision()).as(rule.id()).contains("ADR-030");
            assertThat(rule.approval().state()).as(rule.id()).isEqualTo(IntentionalDifference.Approval.State.PROPOSED);
            assertThat(rule.match().scenarios()).as(rule.id()).allMatch(s -> s.startsWith("AC-01-"));
        }
        for (IntentionalDifference rule : eventRules) {
            assertThat(rule.match().paths()).as(rule.id()).allMatch(p -> p.startsWith("$events."));
            assertThat(rule.match().steps()).as(rule.id() + " names its steps").isNotEmpty();
        }
        List<Scenario> accounts = ScenarioCatalog.load(CATALOG.resolve("scenarios")).stream()
                .filter(s -> "accounts".equals(s.context())).toList();
        assertThat(accounts).extracting(Scenario::alignmentRow).containsOnly("AC-01");
        assertThat(accounts).hasSize(11);
    }

    @Test
    void theAccountsRulesAcceptOnlyThePinnedLedgerAnswers() throws Exception {
        DifferenceClassifier classifier = ParityRun.Catalog.load(CATALOG).classifier();
        Map<String, Scenario> scenarios = ScenarioCatalog.load(CATALOG.resolve("scenarios")).stream()
                .collect(Collectors.toMap(Scenario::id, Function.identity()));
        List<Probe> probes = List.of(
                // balances are pinned per step at the currency's scale: 749.50 after 1000.00 - 250.50, nothing else
                new Probe("AC-01-S02", "get-after-debit", "account.get", added("$.bookedBalance", "749.50"), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "get-after-debit", "account.get", added("$.availableBalance", "749.50"), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "get-after-debit", "account.get", added("$.bookedBalance", "749.5"), Verdict.ADDITIVE),
                new Probe("AC-01-S02", "get-after-debit", "account.get", added("$.bookedBalance", "1000.00"), Verdict.ADDITIVE),
                new Probe("AC-01-S02", "get-after-debit", "account.get", added("$.category", "\"CUSTOMER\""), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "get-after-debit", "account.get", added("$.category", "\"INTERNAL\""), Verdict.ADDITIVE),
                new Probe("AC-01-S02", "get-after-debit", "account.get", added("$.openedAt", "\"2026-10-17T12:00:00Z\""), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "get-after-debit", "account.get", added("$.openedAt", "\"2026-10-17\""), Verdict.ADDITIVE),
                // a frozen account allows no postings; an active one does
                new Probe("AC-01-S04", "get-frozen", "account.get", added("$.debitAllowed", "false"), Verdict.INTENTIONAL),
                new Probe("AC-01-S04", "get-frozen", "account.get", added("$.debitAllowed", "true"), Verdict.ADDITIVE),
                new Probe("AC-01-S04", "get-after", "account.get", added("$.creditAllowed", "true"), Verdict.INTENTIONAL),
                new Probe("AC-01-S04", "get-after", "account.get", added("$.bookedBalance", "75.00"), Verdict.INTENTIONAL),
                new Probe("AC-01-S04", "get-after", "account.get", added("$.bookedBalance", "85.00"), Verdict.ADDITIVE),
                // the monolith's fields the ledger dropped are accepted only on account views
                new Probe("AC-01-S01", "get", "account.get",
                        new Difference("$.balance", DifferenceKind.MISSING_IN_SERVICE, "0.00", null), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "credit-1000", "journal.post",
                        new Difference("$.lines", DifferenceKind.MISSING_IN_SERVICE, "[]", null), Verdict.REGRESSION),
                // journal responses: masked id, instant, replay false on a first booking
                new Probe("AC-01-S02", "credit-1000", "journal.post", added("$.journalEntryId", "\"<present>\""), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "credit-1000", "journal.post", added("$.replay", "false"), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "credit-1000", "journal.post", added("$.replay", "true"), Verdict.ADDITIVE),
                // error mappings hold only with the ruled code, only on the listed steps
                new Probe("AC-01-S03", "overdraw", "journal.post", status("500", "422"), Verdict.INTENTIONAL,
                        "{\"code\":\"INSUFFICIENT_FUNDS\",\"message\":\"m\"}"),
                new Probe("AC-01-S03", "overdraw", "journal.post", status("500", "422"), Verdict.REGRESSION,
                        "{\"code\":\"ACCOUNT_NOT_OPERATIONAL\",\"message\":\"m\"}"),
                new Probe("AC-01-S03", "overdraw", "journal.post", status("500", "422"), Verdict.REGRESSION),
                new Probe("AC-01-S03", "debit-exact", "journal.post", status("500", "422"), Verdict.REGRESSION,
                        "{\"code\":\"INSUFFICIENT_FUNDS\",\"message\":\"m\"}"),
                new Probe("AC-01-S04", "credit-while-frozen", "journal.post", status("500", "422"), Verdict.INTENTIONAL,
                        "{\"code\":\"ACCOUNT_NOT_OPERATIONAL\"}"),
                new Probe("AC-01-S04", "unfreeze-again", "account.unfreeze", status("500", "409"), Verdict.INTENTIONAL,
                        "{\"code\":\"INVALID_ACCOUNT_STATE\"}"),
                new Probe("AC-01-S04", "unfreeze-again", "account.unfreeze", status("500", "409"), Verdict.REGRESSION,
                        "{\"code\":\"CONCURRENT_UPDATE\"}"),
                // the uniform 404 (ADR-025 item 5) is pinned on code and message
                new Probe("AC-01-D01", "other-reads", "account.get", status("403", "404"), Verdict.INTENTIONAL,
                        "{\"code\":\"ACCOUNT_NOT_FOUND\",\"message\":\"Account not found\"}"),
                new Probe("AC-01-D01", "other-reads", "account.get", status("403", "404"), Verdict.REGRESSION,
                        "{\"code\":\"ACCOUNT_NOT_FOUND\",\"message\":\"Account ACC-1 belongs to CUST-12345678\"}"),
                new Probe("AC-01-D01", "unknown-id", "account.get", status("500", "404"), Verdict.INTENTIONAL,
                        "{\"code\":\"ACCOUNT_NOT_FOUND\",\"message\":\"Account not found\"}"),
                new Probe("AC-01-D01", "owner-reads", "account.get", status("200", "404"), Verdict.REGRESSION,
                        "{\"code\":\"ACCOUNT_NOT_FOUND\",\"message\":\"Account not found\"}"),
                // close is new: 501 on the monolith, CLOSED and no postings on the ledger
                new Probe("AC-01-S05", "close", "account.close", status("501", "200"), Verdict.INTENTIONAL,
                        "{\"status\":\"CLOSED\",\"debitAllowed\":false,\"creditAllowed\":false}"),
                new Probe("AC-01-S05", "close", "account.close", status("501", "200"), Verdict.REGRESSION,
                        "{\"status\":\"ACTIVE\",\"debitAllowed\":true,\"creditAllowed\":true}"),
                new Probe("AC-01-S05", "get-after-close", "account.get",
                        new Difference("$.status", DifferenceKind.VALUE, "\"ACTIVE\"", "\"CLOSED\""), Verdict.INTENTIONAL),
                new Probe("AC-01-S05", "get-after-close", "account.get",
                        new Difference("$.status", DifferenceKind.VALUE, "\"ACTIVE\"", "\"FROZEN\""), Verdict.REGRESSION),
                new Probe("AC-01-S04", "get-frozen", "account.get",
                        new Difference("$.status", DifferenceKind.VALUE, "\"FROZEN\"", "\"CLOSED\""), Verdict.REGRESSION),
                new Probe("AC-01-S05", "credit-after-close", "journal.post", status("201", "422"), Verdict.INTENTIONAL,
                        "{\"code\":\"ACCOUNT_NOT_OPERATIONAL\"}"),
                new Probe("AC-01-S05", "freeze-after-close", "account.freeze", status("200", "409"), Verdict.INTENTIONAL,
                        "{\"code\":\"INVALID_ACCOUNT_STATE\"}"),
                // a replay answers the first booking; the ledger's balance after it is the single booking
                new Probe("AC-01-S06", "replay", "journal.post", status("201", "200"), Verdict.INTENTIONAL,
                        "{\"reference\":\"AC-01-S06-credit\",\"replay\":true}"),
                new Probe("AC-01-S06", "replay", "journal.post", status("201", "200"), Verdict.REGRESSION,
                        "{\"reference\":\"AC-01-S06-credit\",\"replay\":false}"),
                new Probe("AC-01-S06", "get-after-replay", "account.get", added("$.bookedBalance", "100.00"), Verdict.INTENTIONAL),
                new Probe("AC-01-S06", "get-after-replay", "account.get", added("$.bookedBalance", "200.00"), Verdict.ADDITIVE),
                new Probe("AC-01-S06", "get-final", "account.get", added("$.availableBalance", "100.00"), Verdict.INTENTIONAL),
                new Probe("AC-01-S06", "get-final", "account.get", added("$.availableBalance", "300.01"), Verdict.ADDITIVE),
                new Probe("AC-01-S06", "replay-other-lines", "journal.post", status("201", "409"), Verdict.INTENTIONAL,
                        "{\"code\":\"IDEMPOTENCY_KEY_REUSED\"}"),
                new Probe("AC-01-S06", "replay-other-lines", "journal.post", status("201", "409"), Verdict.REGRESSION,
                        "{\"code\":\"CONCURRENT_UPDATE\"}"),
                // opening again with the same key answers the first account, never another id
                new Probe("AC-01-S07", "replay-open", "account.open",
                        new Difference("$.accountId", DifferenceKind.VALUE, "\"ACC-1B2C3D4E\"", "\"${accountId}\""), Verdict.INTENTIONAL),
                new Probe("AC-01-S07", "replay-open", "account.open",
                        new Difference("$.accountId", DifferenceKind.VALUE, "\"ACC-1B2C3D4E\"", "\"ACC-5F6A7B8C\""), Verdict.REGRESSION),
                new Probe("AC-01-S07", "open", "account.open",
                        new Difference("$.accountId", DifferenceKind.VALUE, "\"ACC-1B2C3D4E\"", "\"${accountId}\""), Verdict.REGRESSION),
                new Probe("AC-01-S07", "open-without-key", "account.open", status("201", "400"), Verdict.INTENTIONAL,
                        "{\"code\":\"INVALID_REQUEST\"}"),
                // double entry and input rules
                new Probe("AC-01-D03", "single-line", "journal.post", status("201", "422"), Verdict.INTENTIONAL,
                        "{\"code\":\"UNBALANCED_ENTRY\"}"),
                new Probe("AC-01-D03", "single-line", "journal.post", status("201", "422"), Verdict.REGRESSION,
                        "{\"code\":\"INSUFFICIENT_FUNDS\"}"),
                new Probe("AC-01-D03", "three-decimals", "journal.post", status("201", "400"), Verdict.INTENTIONAL,
                        "{\"code\":\"INVALID_REQUEST\"}"),
                new Probe("AC-01-D03", "negative-amount", "journal.post", status("500", "400"), Verdict.INTENTIONAL,
                        "{\"code\":\"INVALID_REQUEST\"}"),
                new Probe("AC-01-D03", "get", "account.get", added("$.bookedBalance", "20.00"), Verdict.INTENTIONAL),
                new Probe("AC-01-D03", "get", "account.get", added("$.bookedBalance", "35.01"), Verdict.ADDITIVE),
                new Probe("AC-01-D04", "wallet-type", "account.open", status("201", "400"), Verdict.INTENTIONAL,
                        "{\"code\":\"INVALID_REQUEST\"}"),
                new Probe("AC-01-D04", "wallet-type", "account.open", status("201", "500"), Verdict.REGRESSION),
                // role checks are compared plainly: a 403 the ledger drops is a regression
                new Probe("AC-01-D02", "banker-posts", "journal.post", status("403", "201"), Verdict.REGRESSION),
                new Probe("AC-01-D02", "customer-opens", "account.open", status("403", "201"), Verdict.REGRESSION),
                // --- domain events (round 12): the ledger's extra legs are pinned to exactly one, on the named steps only
                new Probe("AC-01-S02", "open-clearing", "account.open", added("$events.accountOpened", "1"), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "open-clearing", "account.open", added("$events.accountOpened", "2"), Verdict.ADDITIVE),
                new Probe("AC-01-S02", "open", "account.open", added("$events.accountOpened", "1"), Verdict.ADDITIVE),
                new Probe("AC-01-S02", "credit-1000", "journal.post", added("$events.accountDebited", "1"), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "credit-1000", "journal.post", added("$events.accountDebited", "2"), Verdict.ADDITIVE),
                new Probe("AC-01-S02", "credit-1000", "journal.post", added("$events.accountCredited", "1"), Verdict.ADDITIVE),
                new Probe("AC-01-S02", "debit-250.50", "journal.post", added("$events.accountCredited", "1"), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "debit-250.50", "journal.post", added("$events.accountDebited", "1"), Verdict.ADDITIVE),
                new Probe("AC-01-D03", "credit-20", "journal.post", added("$events.accountDebited", "1"), Verdict.INTENTIONAL),
                // the refused postings emit nothing on the ledger: an event there is never accepted
                new Probe("AC-01-D03", "single-line", "journal.post", added("$events.accountDebited", "1"), Verdict.ADDITIVE),
                new Probe("AC-01-S03", "overdraw", "journal.post", added("$events.accountDebited", "1"), Verdict.ADDITIVE),
                // close: one Closed on the first close, none on the second
                new Probe("AC-01-S05", "close", "account.close", added("$events.accountClosed", "1"), Verdict.INTENTIONAL),
                new Probe("AC-01-S05", "close", "account.close", added("$events.accountClosed", "2"), Verdict.ADDITIVE),
                new Probe("AC-01-S05", "close-again", "account.close", added("$events.accountClosed", "1"), Verdict.ADDITIVE),
                // replays are silent on the ledger where the monolith registers the event again; first bookings are not
                new Probe("AC-01-S07", "replay-open", "account.open",
                        new Difference("$events.accountOpened", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.INTENTIONAL),
                new Probe("AC-01-S07", "open", "account.open",
                        new Difference("$events.accountOpened", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.REGRESSION),
                new Probe("AC-01-S06", "replay", "journal.post",
                        new Difference("$events.accountCredited", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.INTENTIONAL),
                new Probe("AC-01-S06", "credit-100", "journal.post",
                        new Difference("$events.accountCredited", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.REGRESSION),
                // monolith types the ledger has no counterpart for, on the one step each arises
                new Probe("AC-01-S01", "open", "account.open",
                        new Difference("$events.unmapped.AccountMarkedIslamicCompliantEvent", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.INTENTIONAL),
                new Probe("AC-01-S02", "open", "account.open",
                        new Difference("$events.unmapped.AccountMarkedIslamicCompliantEvent", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.REGRESSION),
                new Probe("AC-01-D04", "wallet-type", "account.open",
                        new Difference("$events.unmapped.CbdcWalletCreatedEvent", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.INTENTIONAL),
                // a field that differs on a paired event is never accepted: the amount must agree exactly
                new Probe("AC-01-S02", "credit-1000", "journal.post",
                        new Difference("$events.accountCredited[0].amount", DifferenceKind.VALUE, "\"1000.00\"", "\"1000.0000\""), Verdict.REGRESSION),
                new Probe("AC-01-S04", "freeze", "account.freeze",
                        new Difference("$events.accountFrozen", DifferenceKind.MISSING_IN_SERVICE, "1", null), Verdict.REGRESSION));

        for (Probe p : probes) {
            Scenario scenario = scenarios.get(p.scenario());
            assertThat(scenario).as("scenario " + p.scenario()).isNotNull();
            assertThat(scenario.steps()).as(p.scenario() + " step " + p.step()).anyMatch(s -> s.id().equals(p.step()));
            JsonNode body = p.serviceBody() == null ? null : MAPPER.readTree(p.serviceBody());
            Verdict verdict = classifier.classify(
                    new DifferenceContext(p.scenario(), Set.copyOf(scenario.tags()), p.operation(), p.step(), body), p.diff()).verdict();
            assertThat(verdict).as(p.scenario() + "/" + p.step() + " " + p.diff() + " body " + p.serviceBody()).isEqualTo(p.expected());
        }
    }
}
