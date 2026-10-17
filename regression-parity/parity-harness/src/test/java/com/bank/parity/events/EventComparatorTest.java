package com.bank.parity.events;

import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.json.ExactJson;
import com.bank.parity.json.JsonNormalizer;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

/** Section 2.3 steps 2 and 3: counts per neutral name, pairwise fields in seq order, unmapped types reported. */
class EventComparatorTest {

    private static final UnaryOperator<JsonNode> PLAIN = new JsonNormalizer(List.of(), Map.of())::normalize;

    private static NeutralEvent event(String name, String key, long seq, String... fields) {
        Map<String, JsonNode> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i < fields.length; i += 2) {
            map.put(fields[i], ExactJson.parse(fields[i + 1]));
        }
        return new NeutralEvent(name, key, map, seq, "test");
    }

    private static EventMapping.Mapped window(NeutralEvent... events) {
        return new EventMapping.Mapped(List.of(events), List.of());
    }

    private final EventComparator comparator = new EventComparator();

    @Test
    void equalWindowsHaveNoDifferences() {
        EventMapping.Mapped m = window(event("loanDisbursed", "L-1", 1, "principalAmount", "\"10000.00\""));
        EventMapping.Mapped s = window(event("loanDisbursed", "L-1", 9, "principalAmount", "\"10000.00\""));

        assertThat(comparator.compare(m, s, PLAIN, PLAIN)).isEmpty();
    }

    /**
     * Review round 12, M5: a name the monolith recorded none of is reported with the count and, per service event,
     * its key and each mapped field as ADDED_IN_SERVICE leaves, so a rule can pin what the event carries. A name
     * both sides recorded in different numbers keeps the count difference only.
     */
    @Test
    void aServiceOnlyEventIsReportedLeafByLeafBesideItsCount() {
        EventMapping.Mapped m = window(event("loanDisbursed", "L-1", 1));
        EventMapping.Mapped s = window(event("loanDisbursed", "L-1", 1), event("loanDisbursed", "L-1", 2),
                event("accountDebited", "CLR-1", 3, "amount", "\"1000.00\"", "currency", "\"AED\""),
                event("accountDebited", "CLR-1", 4, "amount", "\"5.00\"", "currency", "\"AED\""));

        List<Difference> diffs = comparator.compare(m, s, PLAIN, PLAIN);

        assertThat(diffs).containsExactlyInAnyOrder(
                new Difference("$events.loanDisbursed", DifferenceKind.VALUE, "1", "2"),
                new Difference("$events.accountDebited", DifferenceKind.ADDED_IN_SERVICE, null, "2"),
                new Difference("$events.accountDebited[0].key", DifferenceKind.ADDED_IN_SERVICE, null, "\"CLR-1\""),
                new Difference("$events.accountDebited[0].amount", DifferenceKind.ADDED_IN_SERVICE, null, "\"1000.00\""),
                new Difference("$events.accountDebited[0].currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"AED\""),
                new Difference("$events.accountDebited[1].key", DifferenceKind.ADDED_IN_SERVICE, null, "\"CLR-1\""),
                new Difference("$events.accountDebited[1].amount", DifferenceKind.ADDED_IN_SERVICE, null, "\"5.00\""),
                new Difference("$events.accountDebited[1].currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"AED\""));
    }

    @Test
    void countDifferencesAreReportedPerNeutralNameWithTheCountAsValue() {
        EventMapping.Mapped m = window(event("loanDisbursed", "L-1", 1), event("creditReserved", "C-1", 2),
                event("creditReserved", "C-1", 3));
        EventMapping.Mapped s = window(event("loanDisbursed", "L-1", 1), event("creditReserved", "C-1", 2),
                event("riskAssessed", "RA-1", 3));

        List<Difference> diffs = comparator.compare(m, s, PLAIN, PLAIN);

        assertThat(diffs).containsExactlyInAnyOrder(
                new Difference("$events.creditReserved", DifferenceKind.VALUE, "2", "1"),
                new Difference("$events.riskAssessed", DifferenceKind.ADDED_IN_SERVICE, null, "1"),
                new Difference("$events.riskAssessed[0].key", DifferenceKind.ADDED_IN_SERVICE, null, "\"RA-1\""));
        assertThat(comparator.compare(m, window(), PLAIN, PLAIN)).containsExactlyInAnyOrder(
                new Difference("$events.loanDisbursed", DifferenceKind.MISSING_IN_SERVICE, "1", null),
                new Difference("$events.creditReserved", DifferenceKind.MISSING_IN_SERVICE, "2", null));
    }

    @Test
    void equalCountsComparePairwiseInSeqOrderWithEachSidesCapturedIds() {
        UnaryOperator<JsonNode> mNorm = new JsonNormalizer(List.of(), Map.of("loanId", "LOAN-M-1"))::normalize;
        UnaryOperator<JsonNode> sNorm = new JsonNormalizer(List.of(), Map.of("loanId", "LOAN-S-9"))::normalize;
        EventMapping.Mapped m = window(
                event("paymentMade", "LOAN-M-1", 5, "newBalance", "\"9554.54\""),
                event("paymentMade", "LOAN-M-1", 6, "newBalance", "\"9109.08\"", "paymentId", "\"P-1\""));
        EventMapping.Mapped s = window(
                event("paymentMade", "LOAN-S-9", 1, "newBalance", "\"9554.54\""),
                event("paymentMade", "LOAN-S-9", 2, "newBalance", "\"9100.00\""));

        List<Difference> diffs = comparator.compare(m, s, mNorm, sNorm);

        // keys compare as ${loanId}, the first pair agrees, the second differs in one field and lacks one
        assertThat(diffs).containsExactlyInAnyOrder(
                new Difference("$events.paymentMade[1].newBalance", DifferenceKind.VALUE, "\"9109.08\"", "\"9100.00\""),
                new Difference("$events.paymentMade[1].paymentId", DifferenceKind.MISSING_IN_SERVICE, "\"P-1\"", null));
        // a key that differs is a difference at the pair's key
        EventMapping.Mapped other = window(event("paymentMade", "LOAN-X", 1, "newBalance", "\"9554.54\""),
                event("paymentMade", "LOAN-S-9", 2, "newBalance", "\"9109.08\"", "paymentId", "\"P-1\""));
        assertThat(comparator.compare(m, other, mNorm, sNorm)).containsExactly(
                new Difference("$events.paymentMade[0].key", DifferenceKind.VALUE, "\"${loanId}\"", "\"LOAN-X\""));
    }

    @Test
    void typesOutsideTheMappingAreDifferencesOnTheirOwnPath() {
        EventMapping.Mapped m = new EventMapping.Mapped(List.of(), List.of("LoanApprovedEvent", "LoanApprovedEvent"));
        EventMapping.Mapped s = new EventMapping.Mapped(List.of(), List.of("Lending.Loan.Approved.v1", "Weird.v1"));
        EventMapping.Mapped both = new EventMapping.Mapped(List.of(), List.of("LoanApprovedEvent"));

        assertThat(comparator.compare(m, s, PLAIN, PLAIN)).containsExactlyInAnyOrder(
                new Difference("$events.unmapped.LoanApprovedEvent", DifferenceKind.MISSING_IN_SERVICE, "2", null),
                new Difference("$events.unmapped.Lending.Loan.Approved.v1", DifferenceKind.ADDED_IN_SERVICE, null, "1"),
                new Difference("$events.unmapped.Weird.v1", DifferenceKind.ADDED_IN_SERVICE, null, "1"));
        assertThat(comparator.compare(m, both, PLAIN, PLAIN)).containsExactly(
                new Difference("$events.unmapped.LoanApprovedEvent", DifferenceKind.VALUE, "2", "1"));
    }
}
