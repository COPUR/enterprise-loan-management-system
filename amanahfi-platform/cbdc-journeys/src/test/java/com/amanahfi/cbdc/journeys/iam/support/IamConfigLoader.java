package com.amanahfi.cbdc.journeys.iam.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Test helper that runs the single IAM config loader (iam/keycloak/iam-config.sh) and resolves realm placeholders. */
public final class IamConfigLoader {

    public static final Path SCRIPT = Path.of("iam/keycloak/iam-config.sh");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Z0-9_]+)}");

    public record Result(int exitCode, String stdout, String stderr) {
        public Map<String, String> values() {
            Map<String, String> out = new LinkedHashMap<>();
            for (String line : stdout.split("\\R")) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    out.put(line.substring(0, eq), line.substring(eq + 1));
                }
            }
            return out;
        }
    }

    private IamConfigLoader() {
    }

    /** Runs the loader with a clean environment containing only {@code env} (plus PATH). */
    public static Result run(String mode, Map<String, String> env) {
        try {
            ProcessBuilder pb = new ProcessBuilder(List.of("bash", SCRIPT.toString(), mode));
            pb.environment().clear();
            pb.environment().put("PATH", "/usr/bin:/bin:/usr/local/bin:/opt/homebrew/bin");
            pb.environment().putAll(env);
            Process p = pb.start();
            if (!p.waitFor(30, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("iam-config.sh timed out");
            }
            return new Result(p.exitValue(),
                    new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8),
                    new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    /** Non-secret defaults exactly as the loader defines them. */
    public static Map<String, String> defaults() {
        Result r = run("--print-defaults", Map.of());
        if (r.exitCode() != 0) {
            throw new IllegalStateException("iam-config.sh --print-defaults failed: " + r.stderr());
        }
        return r.values();
    }

    /** Replaces every ${VAR} with the given values; unknown placeholders are an error. */
    public static String resolve(String text, Map<String, String> values) {
        Matcher m = PLACEHOLDER.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String v = values.get(m.group(1));
            if (v == null) {
                throw new IllegalStateException("unresolved placeholder " + m.group(1));
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(v));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
