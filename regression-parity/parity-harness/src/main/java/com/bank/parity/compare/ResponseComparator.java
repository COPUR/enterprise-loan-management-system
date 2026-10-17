package com.bank.parity.compare;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Structural diff of two already-normalised responses. */
public final class ResponseComparator {

    public List<Difference> compare(int monolithStatus, JsonNode monolithBody,
                                    int serviceStatus, JsonNode serviceBody, CompareMode mode) {
        List<Difference> diffs = new ArrayList<>();
        switch (mode) {
            case NONE -> {
                return diffs;
            }
            case STATUS_CLASS -> {
                if (monolithStatus / 100 != serviceStatus / 100) {
                    diffs.add(statusDiff(monolithStatus, serviceStatus));
                }
                return diffs;
            }
            case STATUS_ONLY -> {
                if (monolithStatus != serviceStatus) {
                    diffs.add(statusDiff(monolithStatus, serviceStatus));
                }
                return diffs;
            }
            case STATUS_AND_BODY -> {
                if (monolithStatus != serviceStatus) {
                    diffs.add(statusDiff(monolithStatus, serviceStatus));
                    return diffs;
                }
                diff("$", monolithBody, serviceBody, diffs);
                return diffs;
            }
            default -> throw new IllegalStateException("unknown mode " + mode);
        }
    }

    /**
     * Differences on the paths both bodies hold (a read-back against the command response it must agree with,
     * section 3): a field only one side has is not a difference here, a value or type that differs is. Values are
     * reported as (first, second).
     */
    public List<Difference> sharedPaths(JsonNode first, JsonNode second) {
        List<Difference> diffs = new ArrayList<>();
        shared("$", first, second, diffs);
        return diffs;
    }

    /** How many leaf values both bodies hold at the same path (what {@link #sharedPaths} compared); 0 means nothing. */
    public int sharedLeaves(JsonNode first, JsonNode second) {
        return sharedLeaves(first, second, leaf -> true);
    }

    /** As {@link #sharedLeaves(JsonNode, JsonNode)}, counting only leaves of {@code first} that {@code counts}. */
    public int sharedLeaves(JsonNode first, JsonNode second, java.util.function.Predicate<JsonNode> counts) {
        if (first == null || second == null || first.isMissingNode() || second.isMissingNode()) {
            return 0;
        }
        if (first.isObject() && second.isObject()) {
            int count = 0;
            for (java.util.Iterator<String> names = first.fieldNames(); names.hasNext();) {
                String name = names.next();
                count += second.has(name) ? sharedLeaves(first.get(name), second.get(name), counts) : 0;
            }
            return count;
        }
        if (first.isArray() && second.isArray()) {
            int count = 0;
            for (int i = 0; i < Math.min(first.size(), second.size()); i++) {
                count += sharedLeaves(first.get(i), second.get(i), counts);
            }
            return count;
        }
        return counts.test(first) ? 1 : 0;
    }

    private static void shared(String path, JsonNode a, JsonNode b, List<Difference> out) {
        if (a == null || b == null || a.isMissingNode() || b.isMissingNode()) {
            return;
        }
        if (a.getNodeType() != b.getNodeType()) {
            out.add(new Difference(path, DifferenceKind.TYPE, a.toString(), b.toString()));
            return;
        }
        if (a.isObject()) {
            a.fieldNames().forEachRemaining(name -> {
                if (b.has(name)) {
                    shared(path + "." + name, a.get(name), b.get(name), out);
                }
            });
        } else if (a.isArray()) {
            for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
                shared(path + "[" + i + "]", a.get(i), b.get(i), out);
            }
        } else if (!a.equals(b) || (a.isNumber() && !a.toString().equals(b.toString()))) {
            out.add(new Difference(path, DifferenceKind.VALUE, a.toString(), b.toString()));
        }
    }

    private static Difference statusDiff(int monolith, int service) {
        return new Difference("status", DifferenceKind.STATUS, String.valueOf(monolith), String.valueOf(service));
    }

    private static void diff(String path, JsonNode m, JsonNode s, List<Difference> out) {
        boolean mAbsent = m == null || m.isMissingNode();
        boolean sAbsent = s == null || s.isMissingNode();
        if (mAbsent && sAbsent) {
            return;
        }
        if (sAbsent) {
            out.add(new Difference(path, DifferenceKind.MISSING_IN_SERVICE, m.toString(), null));
            return;
        }
        if (mAbsent) {
            out.add(new Difference(path, DifferenceKind.ADDED_IN_SERVICE, null, s.toString()));
            return;
        }
        if (m.getNodeType() != s.getNodeType()) {
            out.add(new Difference(path, DifferenceKind.TYPE, m.toString(), s.toString()));
            return;
        }
        if (m.isObject()) {
            Set<String> names = new LinkedHashSet<>();
            m.fieldNames().forEachRemaining(names::add);
            Iterator<String> sNames = s.fieldNames();
            sNames.forEachRemaining(names::add);
            for (String name : names) {
                diff(path + "." + name, m.get(name), s.get(name), out);
            }
        } else if (m.isArray()) {
            int n = Math.max(m.size(), s.size());
            for (int i = 0; i < n; i++) {
                diff(path + "[" + i + "]", m.get(i), s.get(i), out);
            }
        } else if (!m.equals(s) || (m.isNumber() && !m.toString().equals(s.toString()))) {
            // numbers compare exactly, scale included (Jackson's DecimalNode.equals ignores scale)
            out.add(new Difference(path, DifferenceKind.VALUE, m.toString(), s.toString()));
        }
    }
}
