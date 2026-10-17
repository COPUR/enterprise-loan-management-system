package com.bank.parity.events;

import com.bank.parity.compare.CompareMode;
import com.bank.parity.compare.Difference;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.compare.ResponseComparator;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Compares one step's event windows (ADR-029 section 2.3). Per neutral name the counts must agree
 * ({@code $events.<name>}, value = count: ADDED_IN_SERVICE when the monolith recorded none, MISSING_IN_SERVICE
 * when the service wrote none, VALUE otherwise); equal counts are compared pairwise in sequence order through the
 * {@link ResponseComparator} at {@code $events.<name>[i].<field>}, each side normalised with its own captured
 * ids so keys compare as {@code ${loanId}}. A recorded type events.yaml does not know is a difference at
 * {@code $events.unmapped.<type>}; it is never skipped.
 */
public final class EventComparator {

    private static final String ROOT = "$events.";
    private static final String UNMAPPED = ROOT + "unmapped.";
    private final ResponseComparator comparator = new ResponseComparator();

    public List<Difference> compare(EventMapping.Mapped monolith, EventMapping.Mapped services,
                                    UnaryOperator<JsonNode> monolithNormaliser, UnaryOperator<JsonNode> serviceNormaliser) {
        List<Difference> out = new ArrayList<>();
        Map<String, List<NeutralEvent>> m = byName(monolith.events());
        Map<String, List<NeutralEvent>> s = byName(services.events());
        Set<String> names = new LinkedHashSet<>(m.keySet());
        names.addAll(s.keySet());
        for (String name : names) {
            List<NeutralEvent> mine = m.getOrDefault(name, List.of());
            List<NeutralEvent> theirs = s.getOrDefault(name, List.of());
            if (mine.size() != theirs.size()) {
                DifferenceKind kind = mine.isEmpty() ? DifferenceKind.ADDED_IN_SERVICE
                        : theirs.isEmpty() ? DifferenceKind.MISSING_IN_SERVICE : DifferenceKind.VALUE;
                out.add(new Difference(ROOT + name, kind, mine.isEmpty() ? null : String.valueOf(mine.size()),
                        theirs.isEmpty() ? null : String.valueOf(theirs.size())));
                continue;
            }
            for (int i = 0; i < mine.size(); i++) {
                JsonNode mBody = monolithNormaliser.apply(mine.get(i).asJson());
                JsonNode sBody = serviceNormaliser.apply(theirs.get(i).asJson());
                String prefix = ROOT + name + "[" + i + "]";
                for (Difference d : comparator.compare(200, mBody, 200, sBody, CompareMode.STATUS_AND_BODY)) {
                    out.add(new Difference(prefix + d.path().substring(1), d.kind(), d.monolithValue(), d.serviceValue()));
                }
            }
        }
        Map<String, Integer> mUnmapped = counts(monolith.unmappedTypes());
        Map<String, Integer> sUnmapped = counts(services.unmappedTypes());
        Set<String> types = new LinkedHashSet<>(mUnmapped.keySet());
        types.addAll(sUnmapped.keySet());
        for (String type : types) {
            Integer mc = mUnmapped.get(type);
            Integer sc = sUnmapped.get(type);
            DifferenceKind kind = mc == null ? DifferenceKind.ADDED_IN_SERVICE
                    : sc == null ? DifferenceKind.MISSING_IN_SERVICE : DifferenceKind.VALUE;
            out.add(new Difference(UNMAPPED + type, kind, mc == null ? null : String.valueOf(mc),
                    sc == null ? null : String.valueOf(sc)));
        }
        return out;
    }

    private static Map<String, List<NeutralEvent>> byName(List<NeutralEvent> events) {
        Map<String, List<NeutralEvent>> out = new LinkedHashMap<>();
        List<NeutralEvent> ordered = new ArrayList<>(events);
        ordered.sort(java.util.Comparator.comparingLong(NeutralEvent::seq));
        ordered.forEach(e -> out.computeIfAbsent(e.name(), k -> new ArrayList<>()).add(e));
        return out;
    }

    private static Map<String, Integer> counts(List<String> types) {
        Map<String, Integer> out = new LinkedHashMap<>();
        types.forEach(t -> out.merge(t, 1, Integer::sum));
        return out;
    }
}
