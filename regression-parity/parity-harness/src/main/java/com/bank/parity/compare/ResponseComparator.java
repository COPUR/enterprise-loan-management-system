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
