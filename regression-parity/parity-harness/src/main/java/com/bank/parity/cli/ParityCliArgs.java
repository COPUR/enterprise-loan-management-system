package com.bank.parity.cli;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Command line of the parity run. Shaped for the cicd-templates ephemeral-env workflow: base URLs and the
 * token endpoint come in as parameters, everything else has a default.
 */
public record ParityCliArgs(String monolithUrl, String monolithOfUrl, Map<String, String> serviceUrls, String tokenEndpoint,
                            boolean localIssuer, int issuerPort, Path issuerKeyFile, Path catalog, Path out, String context,
                            String scenario, String currency, boolean allowNotRunnable, String runId, String row,
                            boolean cutover, Map<String, String> revisions) {

    public static final String USAGE = """
            parity --monolith-url URL [--monolith-of-url URL] [--service-url SERVICE_ID=URL ...] [--service-urls ID=URL,ID=URL]
                   [--token-endpoint URL | --local-issuer [--issuer-port N] [--issuer-key-file PATH]]
                   [--catalog DIR] [--out DIR] [--context CTX] [--scenario ID] [--row ALIGNMENT_ROW]
                   [--currency ISO] [--allow-not-runnable | --cutover] [--run-id ID] [--revision NAME=SHA ...]
            Every scenario must run: NOT_RUNNABLE fails the gate (--require-all is the default and still accepted).
            --allow-not-runnable (local debugging only) turns a verdict whose only failures are NOT_RUNNABLE into
            INCOMPLETE, exit 0; it is refused with --require-all or --cutover.
            """;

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
                default -> throw new IllegalArgumentException("unknown flag " + flag + "\n" + USAGE);
            }
        }
        if (monolith == null) {
            throw new IllegalArgumentException("--monolith-url is required\n" + USAGE);
        }
        if (allowNotRunnable && (cutover || requireAll)) {
            throw new IllegalArgumentException("--allow-not-runnable cannot be combined with "
                    + (cutover ? "--cutover" : "--require-all") + "\n" + USAGE);
        }
        return new ParityCliArgs(monolith, monolithOf, services, tokenEndpoint, localIssuer, issuerPort, issuerKeyFile, catalog, out, context,
                scenario, currency, allowNotRunnable, runId, row, cutover, revisions);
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
