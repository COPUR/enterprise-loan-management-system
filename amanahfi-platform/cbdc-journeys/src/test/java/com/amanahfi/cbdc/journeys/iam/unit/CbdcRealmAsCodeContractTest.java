package com.amanahfi.cbdc.journeys.iam.unit;

import com.amanahfi.cbdc.journeys.iam.support.IamConfigLoader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit/contract tests: the importable realm-as-code file meets the ADR-019 regulated controls. */
class CbdcRealmAsCodeContractTest {

    static final Path REALM = Path.of("iam/keycloak/realm-cbdc.json");
    static JsonNode realm;
    static String raw;

    @BeforeAll
    static void load() throws Exception {
        raw = Files.readString(REALM);
        Map<String, String> values = new HashMap<>(IamConfigLoader.defaults());
        // Required, no-default values (secrets and deployment URLs) stay as placeholders in the resolved model.
        for (String required : List.of("CBDC_WALLET_API_CLIENT_SECRET", "CBDC_WALLET_APP_REDIRECT_URI",
                "CBDC_WALLET_APP_WEB_ORIGIN", "CBDC_INTERNAL_SERVICES_JWKS_URL", "CBDC_WALLET_WEB_BFF_REDIRECT_URI", "CBDC_WALLET_WEB_BFF_JWKS_URL")) {
            values.put(required, "${" + required + "}");
        }
        realm = new ObjectMapper().readTree(IamConfigLoader.resolve(raw, values));
    }

    private static JsonNode client(String clientId) {
        for (JsonNode c : realm.path("clients")) {
            if (clientId.equals(c.path("clientId").asText())) {
                return c;
            }
        }
        throw new AssertionError("client not found: " + clientId);
    }

    private static List<String> texts(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.isTextual() ? n.asText() : n.path("name").asText()));
        return out;
    }

    /** Single config loader rule: every environment-specific value is a ${CBDC_*} placeholder, never a literal. */
    @Test
    void everyConfigurableValueIsALoaderPlaceholder() {
        assertThat(realm.path("realm").asText()).isEqualTo(IamConfigLoader.defaults().get("CBDC_IAM_REALM"));
        assertThat(raw).contains("${CBDC_IAM_REALM}").doesNotContain("\"cbdc-wallet-api\"").doesNotContain("\"cbdc-wallet-app\"")
                .doesNotContain("\"cbdc-internal-services\"")
                .contains("${CBDC_IAM_ACCESS_TOKEN_LIFESPAN}").contains("${CBDC_IAM_SSO_IDLE_TIMEOUT}")
                .contains("${CBDC_IAM_SSO_MAX_LIFESPAN}").contains("${CBDC_IAM_ACCESS_CODE_LIFESPAN}")
                .contains("${CBDC_IAM_BRUTE_FORCE_FAILURES}").contains("${CBDC_IAM_SSL_REQUIRED}");
        java.util.regex.Matcher m = Pattern.compile("\\$\\{([A-Z0-9_]+)}").matcher(raw);
        java.util.Set<String> loaderKnown = new java.util.HashSet<>(IamConfigLoader.defaults().keySet());
        loaderKnown.addAll(List.of("CBDC_WALLET_API_CLIENT_SECRET", "CBDC_WALLET_APP_REDIRECT_URI",
                "CBDC_WALLET_APP_WEB_ORIGIN", "CBDC_INTERNAL_SERVICES_JWKS_URL", "CBDC_WALLET_WEB_BFF_REDIRECT_URI", "CBDC_WALLET_WEB_BFF_JWKS_URL"));
        while (m.find()) {
            assertThat(loaderKnown).as("placeholder defined by iam-config.sh").contains(m.group(1));
        }
    }

    @Test
    void containsNoSecretsOnlyPlaceholders() {
        assertThat(realm.path("users").size()).as("no users or passwords in realm-as-code").isZero();
        assertThat(raw).doesNotContainPattern(Pattern.compile("\"(secret|password|value)\"\\s*:\\s*\"(?!\\$\\{)[^\"]+\""));
        assertThat(raw).doesNotContainPattern(Pattern.compile("-----BEGIN [A-Z ]*KEY-----")).doesNotContain("privateKey");
        assertThat(client("cbdc-wallet-api").path("secret").asText()).isEqualTo("${CBDC_WALLET_API_CLIENT_SECRET}");
    }

    @Test
    void tokenLifetimesAreShortAndRefreshTokensRotate() {
        assertThat(realm.path("realm").asText()).isEqualTo("cbdc");
        assertThat(realm.path("accessTokenLifespan").asInt()).isBetween(60, 300);
        assertThat(realm.path("revokeRefreshToken").asBoolean()).isTrue();
        assertThat(realm.path("refreshTokenMaxReuse").asInt()).isZero();
        assertThat(realm.path("ssoSessionIdleTimeout").asInt()).isLessThanOrEqualTo(900);
        assertThat(realm.path("ssoSessionMaxLifespan").asInt()).isLessThanOrEqualTo(14_400);
        assertThat(realm.path("accessCodeLifespan").asInt()).isLessThanOrEqualTo(60);
        assertThat(realm.path("sslRequired").asText()).isNotEqualTo("none");
        assertThat(realm.path("defaultSignatureAlgorithm").asText()).isEqualTo("PS256");
    }

    @Test
    void bruteForceAndPasswordPolicyAreOn() {
        assertThat(realm.path("bruteForceProtected").asBoolean()).isTrue();
        assertThat(realm.path("failureFactor").asInt()).isBetween(1, 5);
        assertThat(realm.path("passwordPolicy").asText()).contains("length(12)").contains("notUsername").contains("passwordHistory");
        assertThat(realm.path("registrationAllowed").asBoolean()).isFalse();
        assertThat(realm.path("otpPolicyAlgorithm").asText()).isEqualTo("HmacSHA256");
    }

    @Test
    void userAndAdminEventsAreAudited() {
        assertThat(realm.path("eventsEnabled").asBoolean()).isTrue();
        assertThat(realm.path("adminEventsEnabled").asBoolean()).isTrue();
        assertThat(realm.path("adminEventsDetailsEnabled").asBoolean()).isTrue();
        assertThat(texts(realm.path("eventsListeners"))).contains("jboss-logging");
        assertThat(texts(realm.path("enabledEventTypes"))).contains("LOGIN", "LOGIN_ERROR", "CODE_TO_TOKEN", "REFRESH_TOKEN_ERROR", "LOGOUT");
    }

    @Test
    void rolesCompositesAndGroupsMatchTheModel() {
        List<String> realmRoles = texts(realm.path("roles").path("realm"));
        assertThat(realmRoles).contains("wallet-owner", "cbdc-operator", "cbdc-auditor", "cbdc-admin");
        List<String> clientRoles = texts(realm.path("roles").path("client").path("cbdc-wallet-api"));
        assertThat(clientRoles).contains("wallet.read", "wallet.transfer", "outbox.read", "audit.read");
        for (JsonNode r : realm.path("roles").path("realm")) {
            if (r.path("name").asText().equals("cbdc-operator")) {
                assertThat(r.path("composite").asBoolean()).isTrue();
                assertThat(texts(r.path("composites").path("client").path("cbdc-wallet-api"))).contains("outbox.read").doesNotContain("wallet.transfer");
            }
            if (r.path("name").asText().equals("cbdc-admin")) {
                assertThat(r.path("composites").path("client").path("cbdc-wallet-api").size()).as("admins hold no data permissions").isZero();
            }
        }
        List<String> groups = texts(realm.path("groups"));
        assertThat(groups).contains("customers", "cbdc-operations", "cbdc-audit", "cbdc-iam-admins");
    }

    @Test
    void clientsFollowFapi2AndLeastPrivilege() {
        JsonNode api = client("cbdc-wallet-api");
        assertThat(api.path("publicClient").asBoolean()).isFalse();
        assertThat(api.path("standardFlowEnabled").asBoolean()).isFalse();
        assertThat(api.path("directAccessGrantsEnabled").asBoolean()).isFalse();
        assertThat(api.path("authorizationServicesEnabled").asBoolean()).isTrue();

        JsonNode app = client("cbdc-wallet-app");
        assertThat(app.path("publicClient").asBoolean()).isTrue();
        assertThat(app.path("directAccessGrantsEnabled").asBoolean()).isFalse();
        assertThat(app.path("implicitFlowEnabled").asBoolean()).isFalse();
        assertThat(app.path("attributes").path("pkce.code.challenge.method").asText()).isEqualTo("S256");
        assertThat(app.path("attributes").path("require.pushed.authorization.requests").asText()).isEqualTo("true");
        assertThat(app.path("attributes").path("dpop.bound.access.tokens").asText()).isEqualTo("true");
        assertThat(texts(app.path("redirectUris"))).allMatch(u -> u.startsWith("${"));
        assertThat(texts(app.path("optionalClientScopes"))).doesNotContain("offline_access");

        JsonNode svc = client("cbdc-internal-services");
        assertThat(svc.path("serviceAccountsEnabled").asBoolean()).isTrue();
        assertThat(svc.path("standardFlowEnabled").asBoolean()).isFalse();
        assertThat(svc.path("clientAuthenticatorType").asText()).isEqualTo("client-jwt");
        // ADR-019 Accepted (9 Dec 2026): internal services use mTLS certificate-bound tokens, not DPoP.
        assertThat(svc.path("attributes").path("tls.client.certificate.bound.access.tokens").asText()).isEqualTo("true");
        assertThat(svc.path("attributes").path("dpop.bound.access.tokens").asText()).isNotEqualTo("true");
        assertThat(svc.path("attributes").path("cbdc.fapi2.binding").asText()).isEqualTo("mtls");
        assertThat(app.path("attributes").path("cbdc.fapi2.binding").asText()).isEqualTo("dpop");
    }

    @Test
    void walletsAreFineGrainedResourcesWithOwnerAndOperatorPolicies() {
        JsonNode authz = client("cbdc-wallet-api").path("authorizationSettings");
        assertThat(authz.path("policyEnforcementMode").asText()).isEqualTo("ENFORCING");
        assertThat(authz.path("decisionStrategy").asText()).isEqualTo("UNANIMOUS");
        assertThat(texts(authz.path("scopes"))).containsExactlyInAnyOrder("wallet:read", "wallet:transfer", "outbox:read");
        assertThat(texts(authz.path("resources"))).contains("wallet", "outbox");
        assertThat(texts(authz.path("policies"))).contains("only-wallet-owner-role", "only-cbdc-operator", "require-mfa-loa2", "outbox-read-permission");
    }

    @Test
    void acrLevelsAreMappedForStepUp() {
        String loaMap = realm.path("attributes").path("acr.loa.map").asText();
        assertThat(loaMap).contains("loa1").contains("loa2").contains("loa3");
    }

    /** The local orchestrator dashboard is an OIDC client of this realm with viewer and release-manager roles. */
    @Test
    void releaseDashboardIsAnOidcClientWithViewerAndReleaseManagerRoles() {
        Map<String, String> d = IamConfigLoader.defaults();
        String id = d.get("CBDC_IAM_DASHBOARD_CLIENT_ID");
        assertThat(id).isEqualTo("release-dashboard");
        JsonNode c = client(id);
        assertThat(c.path("publicClient").asBoolean()).isTrue();
        assertThat(c.path("standardFlowEnabled").asBoolean()).isTrue();
        assertThat(c.path("implicitFlowEnabled").asBoolean()).isFalse();
        assertThat(c.path("directAccessGrantsEnabled").asBoolean()).isFalse();
        assertThat(c.path("serviceAccountsEnabled").asBoolean()).isFalse();
        assertThat(c.path("fullScopeAllowed").asBoolean()).isFalse();
        assertThat(c.path("attributes").path("pkce.code.challenge.method").asText()).isEqualTo("S256");
        assertThat(c.path("attributes").path("require.pushed.authorization.requests").asText()).isEqualTo("true");
        assertThat(c.path("redirectUris").toString()).contains(d.get("CBDC_IAM_DASHBOARD_REDIRECT_URI")).doesNotContain("*");
        assertThat(c.path("webOrigins").toString()).contains(d.get("CBDC_IAM_DASHBOARD_WEB_ORIGIN")).doesNotContain("*");
        assertThat(c.path("defaultClientScopes").toString()).doesNotContain("cbdc:").doesNotContain("-audience");
        assertThat(raw).contains("\"clientId\": \"${CBDC_IAM_DASHBOARD_CLIENT_ID}\"");

        JsonNode roles = realm.path("roles").path("client").path(id);
        List<String> names = new ArrayList<>();
        roles.forEach(r -> names.add(r.path("name").asText()));
        assertThat(names).containsExactlyInAnyOrder("viewer", "release-manager");
        for (JsonNode r : roles) {
            if (r.path("name").asText().equals("release-manager")) {
                assertThat(r.path("composite").asBoolean()).isTrue();
                assertThat(r.path("composites").path("client").path(id).toString()).contains("viewer");
            }
        }
        // Group-based assignment, and no wallet roles for dashboard users.
        assertThat(group("release-managers").path("clientRoles").path(id).toString()).contains("release-manager");
        assertThat(group("release-viewers").path("clientRoles").path(id).toString()).contains("viewer");
        for (JsonNode m : realm.path("scopeMappings")) {
            assertThat(m.path("client").asText()).isNotEqualTo(id);
        }
    }

    private static JsonNode group(String name) {
        for (JsonNode g : realm.path("groups")) {
            if (name.equals(g.path("name").asText())) {
                return g;
            }
        }
        throw new AssertionError("group not found: " + name);
    }

    /** ADR-019 Accepted: the web channel is a confidential BFF (strict FAPI 2.0); the public client is mobile-only. */
    @Test
    void webChannelIsAConfidentialFapi2BffClient() {
        Map<String, String> d = IamConfigLoader.defaults();
        JsonNode bff = client(d.get("CBDC_IAM_WEB_BFF_CLIENT_ID"));
        assertThat(d.get("CBDC_IAM_WEB_BFF_CLIENT_ID")).isEqualTo("cbdc-wallet-web-bff");
        assertThat(bff.path("publicClient").asBoolean()).isFalse();
        assertThat(bff.path("clientAuthenticatorType").asText()).isEqualTo("client-jwt");
        assertThat(bff.path("standardFlowEnabled").asBoolean()).isTrue();
        assertThat(bff.path("directAccessGrantsEnabled").asBoolean()).isFalse();
        assertThat(bff.path("implicitFlowEnabled").asBoolean()).isFalse();
        assertThat(bff.path("fullScopeAllowed").asBoolean()).isFalse();
        JsonNode a = bff.path("attributes");
        assertThat(a.path("pkce.code.challenge.method").asText()).isEqualTo("S256");
        assertThat(a.path("require.pushed.authorization.requests").asText()).isEqualTo("true");
        assertThat(a.path("dpop.bound.access.tokens").asText()).isEqualTo("true");
        assertThat(a.path("cbdc.fapi2.binding").asText()).isEqualTo("dpop");
        assertThat(a.path("token.endpoint.auth.signing.alg").asText()).isEqualTo("PS256");
        assertThat(a.path("jwks.url").asText()).isEqualTo("${CBDC_WALLET_WEB_BFF_JWKS_URL}");
        assertThat(texts(bff.path("redirectUris"))).containsExactly("${CBDC_WALLET_WEB_BFF_REDIRECT_URI}");
        assertThat(client(d.get("CBDC_IAM_APP_CLIENT_ID")).path("description").asText()).containsIgnoringCase("mobile");
    }

    /** Two FAPI 2.0 client policies: DPoP-bound (public mobile + BFF) and mTLS-bound (internal services). */
    @Test
    void fapi2PoliciesSplitByTokenBinding() {
        Map<String, String> profileByBinding = new HashMap<>();
        for (JsonNode pol : realm.path("clientPolicies").path("policies")) {
            String attrs = pol.path("conditions").get(0).path("configuration").path("attributes").asText();
            profileByBinding.put(attrs.contains("\"mtls\"") ? "mtls" : attrs.contains("\"dpop\"") ? "dpop" : "other",
                    pol.path("profiles").get(0).asText());
        }
        assertThat(profileByBinding).containsEntry("dpop", "fapi-2-dpop-security-profile")
                .containsEntry("mtls", "fapi-2-security-profile").doesNotContainKey("other");
    }

    /** The local compose stack must pass every realm placeholder to Keycloak, or the import fails at runtime. */
    @Test
    void composePassesEveryRealmPlaceholderToKeycloak() throws Exception {
        String compose = Files.readString(Path.of("iam/keycloak/docker-compose.iam.yml"));
        java.util.regex.Matcher m = Pattern.compile("\\$\\{([A-Z0-9_]+)}").matcher(raw);
        java.util.Set<String> missing = new java.util.TreeSet<>();
        while (m.find()) {
            if (!compose.contains("      " + m.group(1) + ": ${" + m.group(1) + ":?")) {
                missing.add(m.group(1));
            }
        }
        assertThat(missing).as("realm placeholders not passed by docker-compose.iam.yml").isEmpty();
    }
}
