package com.bank.parity.cli;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Command line of the parity run. Shaped for the cicd-templates ephemeral-env workflow: base URLs and the
 * token endpoint come in as parameters, everything else has a default.
 *
 * @param monolithDb    JDBC URL of the monolith-shaped snapshot the migrated rows (LP-02, CR-02) are read from;
 *                      null when no migrated scenario can run
 * @param serviceDbs    JDBC URL of each service's database, by service id, for the outbox windows
 * @param eventSettleMs how long a step waits for both sides' event recordings to settle (section 2.3)
 */
public record ParityCliArgs(String monolithUrl, String monolithOfUrl, Map<String, String> serviceUrls, String tokenEndpoint,
                            boolean localIssuer, int issuerPort, Path issuerKeyFile, Path catalog, Path out, String context,
                            String scenario, String currency, boolean allowNotRunnable, String runId, String row,
                            boolean cutover, Map<String, String> revisions, String monolithDb,
                            Map<String, String> serviceDbs, long eventSettleMs) {

    public static final String USAGE = """
            parity --monolith-url URL [--monolith-of-url URL] [--service-url SERVICE_ID=URL ...] [--service-urls ID=URL,ID=URL]
                   [--token-endpoint URL | --local-issuer [--issuer-port N] [--issuer-key-file PATH]]
                   [--catalog DIR] [--out DIR] [--context CTX] [--scenario ID] [--row ALIGNMENT_ROW]
                   [--currency ISO] [--allow-not-runnable | --cutover] [--run-id ID] [--revision NAME=SHA ...]
                   [--monolith-db JDBC_URL] [--service-db SERVICE_ID=JDBC_URL ...] [--event-settle-ms N]
            Every scenario must run: NOT_RUNNABLE fails the gate (--require-all is the default and still accepted).
            --allow-not-runnable (local debugging only) turns a verdict whose only failures are NOT_RUNNABLE into
            INCOMPLETE, exit 0; it is refused with --require-all or --cutover.
            Database passwords come only from PARITY_DB_PASSWORD_MONOLITH and PARITY_DB_PASSWORD_<SERVICE_ID upper,
            - to _>; a JDBC URL carrying password= is refused.
            """;

    public static final long DEFAULT_EVENT_SETTLE_MS = 1500L;
    private static final String PASSWORD_ENV_PREFIX = "PARITY_DB_PASSWORD_";
    private static final Pattern PASSWORD_PARAM = Pattern.compile("(?i)(^|[?&])(ssl)?password=");
    private static final Pattern CREDENTIAL_PARAM = Pattern.compile("(?i)(user|password|sslpassword)=[^&]*&?");
    /** {@code //user:password@host}: credentials before the host (RFC 3986 userinfo). */
    private static final Pattern USERINFO = Pattern.compile("//([^/?#@]*)@");

    public static ParityCliArgs parse(String[] argv) {
        String monolith = null;
        String monolithOf = null;
        Map<String, String> services = new LinkedHashMap<>();
        String tokenEndpoint = null;
        boolean localIssuer = false;
        int issuerPort = 0;
        Path issuerKeyFile = null;
        Path catalog = Path.of("regression-parity/catalog");
        Path out = Path.of("build/regression-parity");
        String context = null;
        String scenario = null;
        String currency = "USD";
        boolean allowNotRunnable = false;
        boolean requireAll = false;
        String runId = null;
        String row = null;
        boolean cutover = false;
        Map<String, String> revisions = new LinkedHashMap<>();
        String monolithDb = null;
        Map<String, String> serviceDbs = new LinkedHashMap<>();
        long eventSettleMs = DEFAULT_EVENT_SETTLE_MS;
        for (int i = 0; i < argv.length; i++) {
            String flag = argv[i];
            switch (flag) {
                case "--monolith-url" -> monolith = value(argv, ++i, flag);
                case "--monolith-of-url" -> monolithOf = value(argv, ++i, flag);
                case "--service-url" -> putService(services, value(argv, ++i, flag));
                case "--service-urls" -> {
                    for (String pair : value(argv, ++i, flag).split(",")) {
                        if (!pair.isBlank()) {
                            putService(services, pair.trim());
                        }
                    }
                }
                case "--token-endpoint" -> tokenEndpoint = value(argv, ++i, flag);
                case "--local-issuer" -> localIssuer = true;
                case "--issuer-port" -> issuerPort = Integer.parseInt(value(argv, ++i, flag));
                case "--issuer-key-file" -> issuerKeyFile = Path.of(value(argv, ++i, flag));
                case "--catalog" -> catalog = Path.of(value(argv, ++i, flag));
                case "--out" -> out = Path.of(value(argv, ++i, flag));
                case "--context" -> context = value(argv, ++i, flag);
                case "--scenario" -> scenario = value(argv, ++i, flag);
                case "--currency" -> currency = value(argv, ++i, flag);
                case "--require-all" -> requireAll = true; // the default; refuses --allow-not-runnable
                case "--allow-not-runnable" -> allowNotRunnable = true;
                case "--run-id" -> runId = value(argv, ++i, flag);
                case "--row" -> row = value(argv, ++i, flag);
                case "--cutover" -> cutover = true;
                case "--revision" -> putPair(revisions, value(argv, ++i, flag), "NAME=SHA");
                case "--monolith-db" -> monolithDb = databaseUrl(flag, "monolith", value(argv, ++i, flag));
                case "--service-db" -> {
                    String pair = value(argv, ++i, flag);
                    int eq = pair.indexOf('=');
                    if (eq <= 0 || eq == pair.length() - 1) {
                        throw new IllegalArgumentException("expected SERVICE_ID=JDBC_URL, got " + pair);
                    }
                    serviceDbs.put(pair.substring(0, eq), databaseUrl(flag, pair.substring(0, eq), pair.substring(eq + 1)));
                }
                case "--event-settle-ms" -> eventSettleMs = Long.parseLong(value(argv, ++i, flag));
                default -> throw new IllegalArgumentException("unknown flag " + flag + "\n" + USAGE);
            }
        }
        if (eventSettleMs < 0) {
            throw new IllegalArgumentException("--event-settle-ms must not be negative");
        }
        if (monolith == null) {
            throw new IllegalArgumentException("--monolith-url is required\n" + USAGE);
        }
        if (allowNotRunnable && (cutover || requireAll)) {
            throw new IllegalArgumentException("--allow-not-runnable cannot be combined with "
                    + (cutover ? "--cutover" : "--require-all") + "\n" + USAGE);
        }
        return new ParityCliArgs(monolith, monolithOf, services, tokenEndpoint, localIssuer, issuerPort, issuerKeyFile, catalog, out, context,
                scenario, currency, allowNotRunnable, runId, row, cutover, revisions, monolithDb, serviceDbs, eventSettleMs);
    }

    /**
     * A URL with an embedded password ({@code password=}, {@code sslpassword=}, or {@code user:password@} before the
     * host) is refused: it would land in logs and in the report (review m7).
     */
    private static String databaseUrl(String flag, String id, String url) {
        java.util.regex.Matcher param = PASSWORD_PARAM.matcher(url);
        if (param.find()) {
            String parameter = (param.group(2) == null ? "" : param.group(2)) + "password=";
            throw new IllegalArgumentException(flag + " " + id + ": a JDBC URL must not carry " + parameter + "; set "
                    + passwordEnv(id) + " instead");
        }
        java.util.regex.Matcher userinfo = USERINFO.matcher(url);
        if (userinfo.find() && userinfo.group(1).contains(":")) {
            throw new IllegalArgumentException(flag + " " + id + ": a JDBC URL must not carry a password in its userinfo"
                    + " (user:password@host); set " + passwordEnv(id) + " instead");
        }
        return url;
    }

    /** Environment variable that holds the password for a database: {@code PARITY_DB_PASSWORD_<ID upper, - to _>}. */
    public static String passwordEnv(String id) {
        return PASSWORD_ENV_PREFIX + id.toUpperCase(Locale.ROOT).replace('-', '_');
    }

    /** The password for a database from the environment, or empty (trust or peer authentication). */
    public static Optional<String> password(String id, Function<String, String> env) {
        String value = env.apply(passwordEnv(id));
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value);
    }

    /**
     * The URL as the report may show it: the userinfo before the host and the {@code user=}, {@code password=} and
     * {@code sslpassword=} query parameters removed.
     */
    public static String withoutCredentials(String url) {
        url = USERINFO.matcher(url).replaceFirst("//");
        int q = url.indexOf('?');
        if (q < 0) {
            return url;
        }
        String query = CREDENTIAL_PARAM.matcher(url.substring(q + 1)).replaceAll("");
        if (query.endsWith("&")) {
            query = query.substring(0, query.length() - 1);
        }
        return query.isEmpty() ? url.substring(0, q) : url.substring(0, q + 1) + query;
    }

    /**
     * Base URLs of the monolith side, by route service: {@code monolith}, and {@code monolith-of} (the
     * open-finance oracle, a separate process because those capabilities run in their own Boot app) when
     * {@code --monolith-of-url} is given. Without it, open finance scenarios are NOT_RUNNABLE.
     */
    public Map<String, String> monolithUrls() {
        Map<String, String> urls = new LinkedHashMap<>();
        urls.put("monolith", monolithUrl);
        if (monolithOfUrl != null && !monolithOfUrl.isBlank()) {
            urls.put("monolith-of", monolithOfUrl);
        }
        return urls;
    }

    private static String value(String[] argv, int i, String flag) {
        if (i >= argv.length) {
            throw new IllegalArgumentException(flag + " needs a value");
        }
        return argv[i];
    }

    private static void putService(Map<String, String> services, String pair) {
        putPair(services, pair, "SERVICE_ID=URL");
    }

    private static void putPair(Map<String, String> into, String pair, String shape) {
        int eq = pair.indexOf('=');
        if (eq <= 0) {
            throw new IllegalArgumentException("expected " + shape + ", got " + pair);
        }
        into.put(pair.substring(0, eq), pair.substring(eq + 1));
    }
}
