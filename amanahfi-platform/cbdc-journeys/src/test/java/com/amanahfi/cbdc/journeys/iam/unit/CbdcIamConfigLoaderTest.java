package com.amanahfi.cbdc.journeys.iam.unit;

import com.amanahfi.cbdc.journeys.iam.support.IamConfigLoader;
import com.amanahfi.cbdc.journeys.infrastructure.security.iam.CbdcIamProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit tests: the single IAM config loader defines, defaults and validates every IAM setting. */
class CbdcIamConfigLoaderTest {

    private static Map<String, String> completeEnv() {
        Map<String, String> env = new HashMap<>();
        env.put("CBDC_IAM_DB_PASSWORD", "x".repeat(24));
        env.put("CBDC_IAM_BOOTSTRAP_ADMIN_USER", "bootstrap-test");
        env.put("CBDC_IAM_BOOTSTRAP_ADMIN_PASSWORD", "y".repeat(24));
        env.put("CBDC_WALLET_API_CLIENT_SECRET", "z".repeat(40));
        env.put("CBDC_WALLET_APP_REDIRECT_URI", "https://wallet.cbdc.test/callback");
        env.put("CBDC_WALLET_APP_WEB_ORIGIN", "https://wallet.cbdc.test");
        env.put("CBDC_INTERNAL_SERVICES_JWKS_URL", "https://internal.cbdc.test/jwks");
        env.put("CBDC_WALLET_WEB_BFF_REDIRECT_URI", "https://wallet.cbdc.test/bff/callback");
        env.put("CBDC_WALLET_WEB_BFF_JWKS_URL", "https://wallet.cbdc.test/bff/jwks");
        return env;
    }

    @Test
    void completeConfigurationPassesAndSecretsAreMasked() {
        IamConfigLoader.Result r = IamConfigLoader.run("--print", completeEnv());
        assertThat(r.exitCode()).as(r.stderr()).isZero();
        Map<String, String> v = r.values();
        assertThat(v).containsEntry("CBDC_IAM_REALM", "cbdc")
                .containsEntry("CBDC_IAM_ISSUER_URI", "http://127.0.0.1:18180/realms/cbdc")
                .containsEntry("CBDC_IAM_AUDIENCE", "cbdc-wallet-api")
                .containsEntry("CBDC_JOURNEYS_JWT_ISSUER", "http://127.0.0.1:18180/realms/cbdc")
                .containsEntry("CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID", "cbdc-wallet-api")
                .containsEntry("CBDC_IAM_DASHBOARD_CLIENT_ID", "release-dashboard")
                .containsEntry("CBDC_IAM_WEB_BFF_CLIENT_ID", "cbdc-wallet-web-bff")
                .containsEntry("CBDC_IAM_STEP_UP_THRESHOLD_MINOR", "100000")
                .containsEntry("CBDC_IAM_STEP_UP_THRESHOLD_TIER_1_MINOR", "100000")
                .containsEntry("CBDC_IAM_STEP_UP_THRESHOLD_TIER_2_MINOR", "100000")
                .containsEntry("CBDC_IAM_STEP_UP_THRESHOLD_TIER_3_MINOR", "100000")
                .containsEntry("CBDC_IAM_DASHBOARD_REDIRECT_URI", "http://127.0.0.1:4310/oidc/callback")
                .containsEntry("CBDC_IAM_DASHBOARD_WEB_ORIGIN", "http://127.0.0.1:4310")
                .containsEntry("CBDC_IAM_ACCESS_TOKEN_LIFESPAN", "300")
                .containsEntry("CBDC_WALLET_API_CLIENT_SECRET", "***")
                .containsEntry("CBDC_IAM_DB_PASSWORD", "***");
        assertThat(r.stdout()).doesNotContain("z".repeat(40)).doesNotContain("x".repeat(24));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CBDC_IAM_DB_PASSWORD", "CBDC_IAM_BOOTSTRAP_ADMIN_PASSWORD", "CBDC_WALLET_API_CLIENT_SECRET",
            "CBDC_WALLET_APP_REDIRECT_URI", "CBDC_INTERNAL_SERVICES_JWKS_URL", "CBDC_WALLET_WEB_BFF_REDIRECT_URI",
            "CBDC_WALLET_WEB_BFF_JWKS_URL"})
    void missingRequiredVariableFailsAndIsNamed(String missing) {
        Map<String, String> env = completeEnv();
        env.remove(missing);
        IamConfigLoader.Result r = IamConfigLoader.run("--check", env);
        assertThat(r.exitCode()).isEqualTo(2);
        assertThat(r.stderr()).contains(missing + " is required");
    }

    @Test
    void outOfPolicyValuesAreRejected() {
        Map<String, String> env = completeEnv();
        env.put("CBDC_IAM_ACCESS_TOKEN_LIFESPAN", "3600");
        env.put("CBDC_IAM_SSL_REQUIRED", "none");
        env.put("CBDC_IAM_STEP_UP_ACR_VALUES", "loa1,loa2");
        env.put("CBDC_IAM_ALLOWED_ALGORITHMS", "RS256,HS256");
        env.put("CBDC_IAM_KEYCLOAK_IMAGE", "quay.io/keycloak/keycloak:latest");
        env.put("CBDC_IAM_DASHBOARD_REDIRECT_URI", "http://127.0.0.1:4310/*");
        env.put("CBDC_IAM_STEP_UP_THRESHOLD_TIER_2_MINOR", "-5");
        env.put("CBDC_WALLET_API_CLIENT_SECRET", "short");
        IamConfigLoader.Result r = IamConfigLoader.run("--check", env);
        assertThat(r.exitCode()).isEqualTo(2);
        assertThat(r.stderr()).contains("CBDC_IAM_ACCESS_TOKEN_LIFESPAN must be between 60 and 300")
                .contains("CBDC_IAM_SSL_REQUIRED").contains("must not accept loa1")
                .contains("CBDC_IAM_ALLOWED_ALGORITHMS").contains("pinned by digest")
                .contains("at least 32 characters").contains("CBDC_IAM_DASHBOARD_REDIRECT_URI must be an exact URL")
                .contains("CBDC_IAM_STEP_UP_THRESHOLD_TIER_2_MINOR")
                .doesNotContain("short");
    }

    @Test
    void defaultsModeNeedsNoSecrets() {
        Map<String, String> d = IamConfigLoader.defaults();
        assertThat(d).containsKeys("CBDC_IAM_REALM", "CBDC_IAM_API_CLIENT_ID", "CBDC_IAM_APP_CLIENT_ID",
                "CBDC_IAM_SERVICES_CLIENT_ID", "CBDC_IAM_STEP_UP_THRESHOLD_MINOR");
        assertThat(d).doesNotContainKey("CBDC_WALLET_API_CLIENT_SECRET");
    }

    /** Spring defaults (CbdcIamProperties and application.yml) must equal the loader's, so there is one source of truth. */
    @Test
    void springDefaultsMatchTheLoader() throws Exception {
        Map<String, String> d = IamConfigLoader.defaults();
        CbdcIamProperties p = new CbdcIamProperties();
        assertThat(String.valueOf(p.isEnabled())).isEqualTo(d.get("CBDC_IAM_ENABLED"));
        assertThat(p.getResourceClientId()).isEqualTo(d.get("CBDC_IAM_API_CLIENT_ID"));
        assertThat(String.valueOf(p.getStepUpThresholdMinor())).isEqualTo(d.get("CBDC_IAM_STEP_UP_THRESHOLD_MINOR"));
        for (String tier : java.util.List.of("TIER_1", "TIER_2", "TIER_3")) {
            assertThat(String.valueOf(p.stepUpThresholdFor(tier))).isEqualTo(d.get("CBDC_IAM_STEP_UP_THRESHOLD_" + tier + "_MINOR"));
        }
        assertThat(String.join(",", p.getStepUpAcrValues())).isEqualTo(d.get("CBDC_IAM_STEP_UP_ACR_VALUES"));
        assertThat(String.join(",", p.getAllowedAlgorithms())).isEqualTo(d.get("CBDC_IAM_ALLOWED_ALGORITHMS"));

        Map<String, String> yml = ymlDefaults();
        assertThat(yml).containsEntry("CBDC_IAM_ENABLED", d.get("CBDC_IAM_ENABLED"))
                .containsEntry("CBDC_IAM_API_CLIENT_ID", d.get("CBDC_IAM_API_CLIENT_ID"))
                .containsEntry("CBDC_IAM_STEP_UP_THRESHOLD_MINOR", d.get("CBDC_IAM_STEP_UP_THRESHOLD_MINOR"))
                .containsEntry("CBDC_IAM_STEP_UP_THRESHOLD_TIER_1_MINOR", d.get("CBDC_IAM_STEP_UP_THRESHOLD_TIER_1_MINOR"))
                .containsEntry("CBDC_IAM_STEP_UP_THRESHOLD_TIER_2_MINOR", d.get("CBDC_IAM_STEP_UP_THRESHOLD_TIER_2_MINOR"))
                .containsEntry("CBDC_IAM_STEP_UP_THRESHOLD_TIER_3_MINOR", d.get("CBDC_IAM_STEP_UP_THRESHOLD_TIER_3_MINOR"))
                .containsEntry("CBDC_IAM_STEP_UP_ACR_VALUES", d.get("CBDC_IAM_STEP_UP_ACR_VALUES"))
                .containsEntry("CBDC_IAM_ALLOWED_ALGORITHMS", d.get("CBDC_IAM_ALLOWED_ALGORITHMS"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> ymlDefaults() throws Exception {
        try (InputStream in = Files.newInputStream(Path.of("src/main/resources/application.yml"))) {
            Map<String, Object> root = new Yaml().load(in);
            Map<String, Object> iam = (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>)
                    root.get("amanahfi")).get("cbdc")).get("journeys")).get("iam");
            Map<String, String> out = new HashMap<>();
            Pattern p = Pattern.compile("^\\$\\{([A-Z0-9_]+):([^}]*)}$");
            java.util.Deque<Object> todo = new java.util.ArrayDeque<>(iam.values());
            while (!todo.isEmpty()) {
                Object v = todo.pop();
                if (v instanceof Map<?, ?> nested) {
                    todo.addAll(nested.values());
                    continue;
                }
                Matcher m = p.matcher(String.valueOf(v));
                if (m.matches()) {
                    out.put(m.group(1), m.group(2));
                }
            }
            return out;
        }
    }
}
