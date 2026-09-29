package com.enterprise.openfinance.connect;

import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Expands a finite regular expression into every string it matches in full, as
 * {@code Matcher#matches} does.
 *
 * <p>Only literal word characters, groups (capturing or {@code (?:...)}), alternation, the
 * {@code ?} quantifier and the {@code ^}/{@code $} anchors are accepted. Anything else, such as
 * {@code .}, a character class or an unbounded quantifier, is rejected, because the language would
 * no longer be a finite, reviewable list of names.</p>
 */
final class FiniteRegex {

    private final String regex;
    private int position;

    private FiniteRegex(String regex) {
        this.regex = regex;
    }

    /** Every string {@code regex} matches in full. */
    static Set<String> language(String regex) {
        FiniteRegex parser = new FiniteRegex(regex);
        Set<String> words = parser.alternation();
        if (parser.position != regex.length()) {
            throw parser.unsupported();
        }
        Pattern compiled = Pattern.compile(regex);
        for (String word : words) {
            if (!compiled.matcher(word).matches()) {
                throw new IllegalArgumentException("Expanded '" + word + "' is not matched by " + regex);
            }
        }
        return words;
    }

    private Set<String> alternation() {
        Set<String> words = new TreeSet<>(sequence());
        while (next('|')) {
            words.addAll(sequence());
        }
        return words;
    }

    private Set<String> sequence() {
        Set<String> words = Set.of("");
        while (position < regex.length() && regex.charAt(position) != '|' && regex.charAt(position) != ')') {
            Set<String> atom = atom();
            if (next('?')) {
                Set<String> optional = new TreeSet<>(atom);
                optional.add("");
                atom = optional;
            }
            Set<String> concatenated = new TreeSet<>();
            for (String prefix : words) {
                for (String suffix : atom) {
                    concatenated.add(prefix + suffix);
                }
            }
            words = concatenated;
        }
        return words;
    }

    private Set<String> atom() {
        char character = regex.charAt(position);
        if (character == '(') {
            position++;
            if (regex.startsWith("?:", position)) {
                position += 2;
            }
            Set<String> group = alternation();
            if (!next(')')) {
                throw unsupported();
            }
            return group;
        }
        if (character == '^' || character == '$') {
            position++;
            return Set.of("");
        }
        if (Character.isLetterOrDigit(character) || character == '_') {
            position++;
            return Set.of(String.valueOf(character));
        }
        throw unsupported();
    }

    private boolean next(char expected) {
        if (position < regex.length() && regex.charAt(position) == expected) {
            position++;
            return true;
        }
        return false;
    }

    private IllegalArgumentException unsupported() {
        return new IllegalArgumentException(
                "Not a finite literal pattern at index " + position + ": " + regex);
    }
}
