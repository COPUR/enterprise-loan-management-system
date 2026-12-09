package com.amanahfi.cbdc.journeys.iam.unit;

import com.amanahfi.cbdc.journeys.iam.support.IamConfigLoader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit/contract tests for ADR-020 (Agent identity and AAA): the separate platform realm "agents" holds one
 * confidential service-account client per agent, worker, CI job and service, with private_key_jwt only,
 * short-lived access tokens, no refresh tokens, least-privilege realm roles and audited events.
 */
class CbdcAgentsRealmContractTest {

    static final Path REALM = Path.of("iam/keycloak/agents/realm-agents.json");
    static final Pattern CHIEF = Pattern.compile("^agent-[a-z]+$");
    static String raw;
    static JsonNode realm;
    static Map<String, String> defaults;

    @BeforeAll
    static void load() throws Exception {
        raw = Files.readString(REALM);
        defaults = IamConfigLoader.defaults();
        Map<String, String> values = new HashMap<>(defaults);
        values.put("CBDC_AGENTS_JWKS_BASE_URL", "${CBDC_AGENTS_JWKS_BASE_URL}");
        realm = new ObjectMapper().readTree(IamConfigLoader.resolve(raw, values));
    }

    @Test
    void everyPlaceholderIsDefinedByTheSingleLoader() {
        Matcher m = Pattern.compile("\\$\\{([A-Z0-9_]+)}").matcher(raw);
        Set<String> seen = new HashSet<>();
        while (m.find()) {
            seen.add(m.group(1));
        }
        assertThat(seen).containsExactlyInAnyOrder("CBDC_AGENTS_REALM", "CBDC_AGENTS_ACCESS_TOKEN_LIFESPAN",
                "CBDC_AGENTS_EVENTS_EXPIRATION", "CBDC_AGENTS_JWKS_BASE_URL");
        assertThat(defaults).containsEntry("CBDC_AGENTS_REALM", "agents").containsEntry("CBDC_AGENTS_ACCESS_TOKEN_LIFESPAN", "300")
                .containsEntry("CBDC_AGENTS_REALM_ENABLED", "false").containsEntry("CBDC_AGENTS_EVENTS_EXPIRATION", "34560000");
        assertThat(realm.path("realm").asText()).isEqualTo("agents");
        assertThat(realm.path("accessTokenLifespan").asInt()).isEqualTo(300);
    }

    @Test
    void everyClientIsAConfidentialPrivateKeyJwtServiceAccountWithoutRefreshTokens() {
        assertThat(realm.path("clients").size()).isGreaterThanOrEqualTo(30);
        for (JsonNode c : realm.path("clients")) {
            String id = c.path("clientId").asText();
            JsonNode a = c.path("attributes");
            assertThat(c.path("publicClient").asBoolean()).as(id).isFalse();
            assertThat(c.path("serviceAccountsEnabled").asBoolean()).as(id).isTrue();
            assertThat(c.path("standardFlowEnabled").asBoolean()).as(id).isFalse();
            assertThat(c.path("implicitFlowEnabled").asBoolean()).as(id).isFalse();
            assertThat(c.path("directAccessGrantsEnabled").asBoolean()).as(id).isFalse();
            assertThat(c.path("clientAuthenticatorType").asText()).as(id).isEqualTo("client-jwt");
            assertThat(c.has("secret")).as(id).isFalse();
            assertThat(a.path("token.endpoint.auth.signing.alg").asText()).as(id).isEqualTo("PS256");
            assertThat(a.path("use.jwks.url").asText()).isEqualTo("true");
            assertThat(a.path("jwks.url").asText()).as(id).isEqualTo("${CBDC_AGENTS_JWKS_BASE_URL}/" + id + ".jwks.json");
            assertThat(Integer.parseInt(a.path("access.token.lifespan").asText())).as(id).isBetween(60, 300);
            assertThat(a.path("use.refresh.tokens").asText()).as(id).isEqualTo("false");
            assertThat(a.path("client_credentials.use_refresh_token").asText()).as(id).isEqualTo("false");
        }
    }

    @Test
    void tokenExchangeOnlyForChiefAgentsActingOnBehalfOfTheOwner() {
        for (JsonNode c : realm.path("clients")) {
            String id = c.path("clientId").asText();
            boolean chief = CHIEF.matcher(id).matches() && !id.startsWith("agent-bdat");
            assertThat(c.path("attributes").path("standard.token.exchange.enabled").asText()).as(id)
                    .isEqualTo(chief ? "true" : "false");
        }
    }

    @Test
    void rolesAreLeastPrivilegeAndWildcardsAreReadOnly() {
        Set<String> realmRoles = new HashSet<>();
        realm.path("roles").path("realm").forEach(r -> realmRoles.add(r.path("name").asText()));
        Pattern role = Pattern.compile("^[a-z]+:([a-z0-9*][a-z0-9._*-]*):([a-z]+)$");
        for (String r : realmRoles) {
            Matcher m = role.matcher(r);
            assertThat(m.matches()).as(r).isTrue();
            if (m.group(1).equals("*")) {
                assertThat(m.group(2)).as(r).isIn("read", "review");
            }
        }
        Set<String> clientIds = new HashSet<>();
        realm.path("clients").forEach(c -> clientIds.add(c.path("clientId").asText()));
        Set<String> accounts = new HashSet<>();
        for (JsonNode u : realm.path("users")) {
            String owner = u.path("serviceAccountClientId").asText();
            assertThat(owner).as("only service-account users, no humans or passwords").isNotEmpty();
            assertThat(u.has("credentials")).isFalse();
            accounts.add(owner);
            u.path("realmRoles").forEach(r -> assertThat(realmRoles).contains(r.asText()));
        }
        assertThat(accounts).isEqualTo(clientIds);
        JsonNode con = user("agent-con");
        assertThat(con.path("realmRoles").toString()).contains("repo:ev_pnc_consent_decision:write", "queue:chief-con:submit",
                "release:con:plan").doesNotContain("release:con:approve");
        assertThat(user("worker-con").path("realmRoles").toString()).contains("queue:chief-con:consume")
                .doesNotContain(":write");
    }

    @Test
    void authenticationAndAdminEventsAreRecordedWithoutRepresentations() {
        assertThat(realm.path("eventsEnabled").asBoolean()).isTrue();
        assertThat(realm.path("adminEventsEnabled").asBoolean()).isTrue();
        assertThat(realm.path("adminEventsDetailsEnabled").asBoolean()).as("no representations (may carry secrets)").isFalse();
        assertThat(realm.path("enabledEventTypes").toString()).contains("CLIENT_LOGIN", "CLIENT_LOGIN_ERROR",
                "TOKEN_EXCHANGE", "TOKEN_EXCHANGE_ERROR");
        assertThat(realm.path("eventsExpiration").asLong()).isEqualTo(34560000L);
        assertThat(raw).doesNotContainPattern(Pattern.compile("-----BEGIN [A-Z ]*KEY-----")).doesNotContain("privateKey");
    }

    /** The committed template is public: identities of private repositories are generated locally only. */
    @Test
    void publicTemplateNamesOnlyThePublicChiefs() {
        Set<String> ids = new HashSet<>();
        realm.path("clients").forEach(c -> ids.add(c.path("clientId").asText()));
        assertThat(ids).contains("agent-con", "agent-cbdc", "worker-cbdc", "ci-cbdc", "agent-bdat-data", "release-dashboard-svc")
                .doesNotContain("agent-den", "agent-lend");
    }

    @Test
    void agentsRealmIsNotImportedIntoTheCbdcKeycloakByDefault() throws Exception {
        assertThat(Files.readString(Path.of("iam/keycloak/docker-compose.iam.yml"))).doesNotContain("realm-agents.json");
    }

    private static JsonNode user(String clientId) {
        for (JsonNode u : realm.path("users")) {
            if (clientId.equals(u.path("serviceAccountClientId").asText())) {
                return u;
            }
        }
        throw new AssertionError("no service account for " + clientId);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "CBDC_AGENTS_REALM_ENABLED=true|CBDC_AGENTS_JWKS_BASE_URL is required",
            "CBDC_AGENTS_REALM_ENABLED=true,CBDC_AGENTS_JWKS_BASE_URL=http://127.0.0.1:4320/*|no wildcards",
            "CBDC_AGENTS_REALM_ENABLED=true,CBDC_AGENTS_JWKS_BASE_URL=http://127.0.0.1:4320/jwks/|no trailing slash",
            "CBDC_AGENTS_ACCESS_TOKEN_LIFESPAN=301|CBDC_AGENTS_ACCESS_TOKEN_LIFESPAN",
            "CBDC_AGENTS_REALM_ENABLED=maybe|CBDC_AGENTS_REALM_ENABLED must be true or false",
            "CBDC_AGENTS_REALM=Agents|CBDC_AGENTS_REALM must be lower-case kebab",
    })
    void loaderRejectsUnsafeAgentsRealmSettings(String env, String message) {
        Map<String, String> e = new HashMap<>();
        for (String kv : env.split(",")) {
            String[] p = kv.split("=", 2);
            e.put(p[0], p[1]);
        }
        IamConfigLoader.Result r = IamConfigLoader.run("--print-defaults", e);
        assertThat(r.exitCode()).isNotZero();
        assertThat(r.stderr()).contains(message);
    }

    @Test
    void loaderAcceptsAnEnabledAgentsRealmWithAnExactJwksBaseUrl() {
        IamConfigLoader.Result r = IamConfigLoader.run("--print-defaults",
                Map.of("CBDC_AGENTS_REALM_ENABLED", "true", "CBDC_AGENTS_JWKS_BASE_URL", "http://127.0.0.1:4320/agents-jwks"));
        assertThat(r.exitCode()).as(r.stderr()).isZero();
        assertThat(r.stdout()).contains("CBDC_AGENTS_JWKS_BASE_URL=http://127.0.0.1:4320/agents-jwks");
    }
}
