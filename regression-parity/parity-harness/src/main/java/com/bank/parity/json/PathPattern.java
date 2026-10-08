package com.bank.parity.json;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Glob over concrete JSON paths such as {@code $.items[3].amount}.
 * {@code *} matches one field name, {@code [*]} any index, {@code **} any number of segments (including none).
 */
public final class PathPattern {

    private final String source;
    private final Pattern exact;
    private final Pattern withDescendants;

    private PathPattern(String source) {
        this.source = source;
        String regex = toRegex(source);
        this.exact = Pattern.compile(regex);
        this.withDescendants = Pattern.compile(regex + "(?:[.\\[].*)?");
    }

    public static PathPattern of(String glob) {
        if (glob == null || !glob.startsWith("$")) {
            throw new IllegalArgumentException("path pattern must start with '$': " + glob);
        }
        return new PathPattern(glob);
    }

    public static List<PathPattern> all(List<String> globs) {
        List<PathPattern> patterns = new ArrayList<>();
        for (String glob : globs) {
            patterns.add(of(glob));
        }
        return patterns;
    }

    public boolean matches(String path) {
        return exact.matcher(path).matches();
    }

    public boolean matchesOrIsAncestorOf(String path) {
        return withDescendants.matcher(path).matches();
    }

    @Override
    public String toString() {
        return source;
    }

    private static String toRegex(String glob) {
        StringBuilder out = new StringBuilder("\\$");
        int i = 1;
        while (i < glob.length()) {
            if (glob.startsWith(".**", i)) {
                // zero or more segments, each ".name" or "[n]"
                out.append("(?:(?:\\.[^.\\[]+)|(?:\\[\\d+\\]))*");
                i += 3;
            } else if (glob.startsWith("[*]", i)) {
                out.append("\\[\\d+\\]");
                i += 3;
            } else if (glob.startsWith(".*", i) && (i + 2 == glob.length() || glob.charAt(i + 2) == '.' || glob.charAt(i + 2) == '[')) {
                out.append("\\.[^.\\[]+");
                i += 2;
            } else {
                out.append(Pattern.quote(String.valueOf(glob.charAt(i))));
                i++;
            }
        }
        return out.toString();
    }
}
