package com.amanahfi.cbdc.journeys.iam.unit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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
        realm = new ObjectMapper().readTree(raw);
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

    @Test
    void containsNoSecretsOnlyPlaceholders() {
        assertThat(realm.path("users").size()).as("no users or passwords in realm-as-code").isZero();
        assertThat(raw).doesNotContainPattern(Pattern.compile("\"(secret|password|value)\"\\s*:\\s*\"(?!\\$\\{)[^\"]+\""));
        assertThat(raw).doesNotContain("BEGIN PRIVATE KEY").doesNotContain("privateKey");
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
        assertThat(svc.path("attributes").path("dpop.bound.access.tokens").asText()).isEqualTo("true");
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
}
