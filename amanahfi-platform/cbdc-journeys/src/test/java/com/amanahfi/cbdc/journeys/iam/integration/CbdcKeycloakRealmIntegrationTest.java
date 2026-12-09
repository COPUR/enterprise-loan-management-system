package com.amanahfi.cbdc.journeys.iam.integration;

import com.amanahfi.cbdc.journeys.iam.support.IamConfigLoader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import dasniko.testcontainers.keycloak.KeycloakContainer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.ProtocolMapperRepresentation;
import org.keycloak.representations.idm.UserRepresentation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests against a real Keycloak (Testcontainers, dasniko) that imports the
 * realm-as-code file unchanged and issues real DPoP-bound tokens. Users and a throw-away
 * test client are created through the admin API with random credentials that never leave memory.
 * Run with: ./gradlew :amanahfi-platform:cbdc-journeys:keycloakIntegrationTest (needs Docker).
 */
@Tag("keycloak-it")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class CbdcKeycloakRealmIntegrationTest {

    /** Every non-secret IAM setting comes from the single loader iam/keycloak/iam-config.sh. */
    static final Map<String, String> IAM = IamConfigLoader.defaults();
    static final String REALM = IAM.get("CBDC_IAM_REALM");
    static final String API_CLIENT = IAM.get("CBDC_IAM_API_CLIENT_ID");
    static final String APP_CLIENT = IAM.get("CBDC_IAM_APP_CLIENT_ID");
    static final String IMAGE = System.getProperty("keycloak.image", IAM.get("CBDC_IAM_KEYCLOAK_IMAGE"));
    static final String API_SECRET = randomSecret();
    static final String IT_CLIENT_SECRET = randomSecret();
    static final Map<String, String> PASSWORDS = new java.util.HashMap<>();

    static KeycloakContainer keycloak;
    static final ObjectMapper JSON = new ObjectMapper();

    @BeforeAll
    static void startKeycloak() {
        keycloak = new KeycloakContainer(IMAGE)
                .withRealmImportFile("iam-realm/realm-cbdc.json")
                .withEnv(IAM)
                .withEnv("CBDC_WALLET_API_CLIENT_SECRET", API_SECRET)
                .withEnv("CBDC_WALLET_APP_REDIRECT_URI", "https://wallet.cbdc.test/callback")
                .withEnv("CBDC_WALLET_APP_WEB_ORIGIN", "https://wallet.cbdc.test")
                .withEnv("CBDC_INTERNAL_SERVICES_JWKS_URL", "https://internal.cbdc.test/jwks")
                .withEnv("CBDC_WALLET_WEB_BFF_REDIRECT_URI", "https://wallet.cbdc.test/bff/callback")
                .withEnv("CBDC_WALLET_WEB_BFF_JWKS_URL", "https://wallet.cbdc.test/bff/jwks")
                .withEnv("JAVA_OPTS_KC_HEAP", "-XX:MaxRAMPercentage=70")
                .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(1024L * 1024 * 1024));
        keycloak.start();
        provisionTestFixtures();
    }

    @AfterAll
    static void stopKeycloak() {
        if (keycloak != null) {
            keycloak.stop();
        }
    }

    static String issuer() {
        return keycloak.getAuthServerUrl().replaceAll("/$", "") + "/realms/cbdc";
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> "jdbc:h2:mem:cbdc_iam_kc;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        r.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        r.add("spring.datasource.username", () -> "sa");
        r.add("spring.datasource.password", () -> "");
        r.add("amanahfi.cbdc.journeys.security.expected-issuer", CbdcKeycloakRealmIntegrationTest::issuer);
        r.add("amanahfi.cbdc.journeys.security.expected-audience", () -> "cbdc-wallet-api");
        r.add("amanahfi.cbdc.journeys.iam.enabled", () -> "true");
        r.add("amanahfi.cbdc.journeys.iam.issuer-uri", CbdcKeycloakRealmIntegrationTest::issuer);
    }

    /** Test-only: a confidential client with the password grant so the suite can get user tokens headlessly. */
    static void provisionTestFixtures() {
        try (Keycloak admin = keycloak.getKeycloakAdminClient()) {
            RealmResource realm = admin.realm(REALM);
            ClientRepresentation it = new ClientRepresentation();
            it.setClientId("cbdc-it-only");
            it.setPublicClient(false);
            it.setSecret(IT_CLIENT_SECRET);
            it.setDirectAccessGrantsEnabled(true);
            it.setStandardFlowEnabled(false);
            it.setFullScopeAllowed(true);
            it.setDefaultClientScopes(List.of("basic", "roles", "acr", API_CLIENT + "-audience", "cbdc:wallet.read", "cbdc:journey.read"));
            it.setAttributes(Map.of("dpop.bound.access.tokens", "true"));
            realm.clients().create(it).close();
            createUser(realm, "it-alice", "wallet-owner");
            createUser(realm, "it-bob", "wallet-owner");
            createUser(realm, "it-operator", "cbdc-operator");
            ClientRepresentation noAud = new ClientRepresentation();
            noAud.setClientId("cbdc-it-no-audience");
            noAud.setPublicClient(false);
            noAud.setSecret(IT_CLIENT_SECRET);
            noAud.setDirectAccessGrantsEnabled(true);
            noAud.setStandardFlowEnabled(false);
            noAud.setDefaultClientScopes(List.of("basic", "roles", "acr", "cbdc:wallet.read", "cbdc:journey.read"));
            noAud.setAttributes(Map.of("dpop.bound.access.tokens", "true"));
            realm.clients().create(noAud).close();
        }
    }

    static void createUser(RealmResource realm, String username, String realmRole) {
        String password = randomSecret() + "aA1!";
        PASSWORDS.put(username, password);
        UserRepresentation u = new UserRepresentation();
        u.setUsername(username);
        u.setEnabled(true);
        u.setEmailVerified(true);
        u.setFirstName("It");
        u.setLastName("User");
        u.setEmail(username + "@cbdc.test");
        CredentialRepresentation c = new CredentialRepresentation();
        c.setType(CredentialRepresentation.PASSWORD);
        c.setTemporary(false);
        c.setValue(password);
        u.setCredentials(List.of(c));
        realm.users().create(u).close();
        String id = realm.users().searchByUsername(username, true).getFirst().getId();
        realm.users().get(id).roles().realmLevel().add(List.of(realm.roles().get(realmRole).toRepresentation()));
    }

    static String randomSecret() {
        byte[] b = new byte[24];
        new SecureRandom().nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    @Autowired
    private WebApplicationContext wac;

    @MockitoBean
    @SuppressWarnings("unused")
    private KafkaTemplate<String, String> kafkaTemplate;

    private MockMvc mvc;
    private ECKey dpopKey;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(SecurityMockMvcConfigurers.springSecurity()).build();
        dpopKey = new ECKeyGenerator(Curve.P_256).generate();
    }

    private String dpop(String method, String htu, String accessToken) throws Exception {
        JWTClaimsSet.Builder c = new JWTClaimsSet.Builder().jwtID(UUID.randomUUID().toString())
                .claim("htm", method).claim("htu", htu).issueTime(new Date());
        if (accessToken != null) {
            c.claim("ath", Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(accessToken.getBytes(StandardCharsets.US_ASCII))));
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt"))
                .jwk(dpopKey.toPublicJWK()).build(), c.build());
        jwt.sign(new ECDSASigner(dpopKey));
        return jwt.serialize();
    }

    private String userToken(String clientId, String username) throws Exception {
        String tokenEndpoint = issuer() + "/protocol/openid-connect/token";
        Map<String, String> form = Map.of("grant_type", "password", "client_id", clientId, "client_secret", IT_CLIENT_SECRET,
                "username", username, "password", PASSWORDS.get(username), "scope", "openid");
        String body = form.entrySet().stream().map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpRequest req = HttpRequest.newBuilder(URI.create(tokenEndpoint))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("DPoP", dpop("POST", tokenEndpoint, null))
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> res = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).as("token endpoint status (body masked)").isEqualTo(200);
        JsonNode json = JSON.readTree(res.body());
        assertThat(json.path("token_type").asText()).isEqualToIgnoringCase("DPoP");
        return json.path("access_token").asText();
    }

    private static JsonNode claims(String jwt) throws Exception {
        return JSON.readTree(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
    }

    private ResultActions getAs(String path, String token) throws Exception {
        return mvc.perform(get(path).header("Authorization", "DPoP " + token)
                .header("DPoP", dpop("GET", "http://localhost" + path, token))
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString()).accept("application/json"));
    }

    /** The local release dashboard imports as a PKCE+PAR public client whose release-manager role includes viewer. */
    @Test
    void releaseDashboardClientImportsWithViewerAndReleaseManagerRoles() {
        String dash = IAM.get("CBDC_IAM_DASHBOARD_CLIENT_ID");
        try (Keycloak admin = keycloak.getKeycloakAdminClient()) {
            var clients = admin.realm(REALM).clients();
            var c = clients.findByClientId(dash).getFirst();
            assertThat(c.isPublicClient()).isTrue();
            assertThat(c.isDirectAccessGrantsEnabled()).isFalse();
            assertThat(c.getRedirectUris()).containsExactly(IAM.get("CBDC_IAM_DASHBOARD_REDIRECT_URI"));
            assertThat(c.getAttributes()).containsEntry("pkce.code.challenge.method", "S256")
                    .containsEntry("require.pushed.authorization.requests", "true");
            var roles = clients.get(c.getId()).roles();
            assertThat(roles.list().stream().map(r -> r.getName()).toList())
                    .containsExactlyInAnyOrder("viewer", "release-manager");
            assertThat(roles.get("release-manager").getRoleComposites().stream().map(r -> r.getName()).toList())
                    .contains("viewer");
            assertThat(admin.realm(REALM).groups().groups().stream().map(g -> g.getName()).toList())
                    .contains("release-managers", "release-viewers");
        }
    }

    /** ADR-019 Accepted: BFF is confidential + DPoP; internal services are mTLS-bound under the FAPI 2.0 profile. */
    @Test
    void bffAndMtlsServiceClientsImportWithFapi2Bindings() {
        try (Keycloak admin = keycloak.getKeycloakAdminClient()) {
            var clients = admin.realm(REALM).clients();
            var bff = clients.findByClientId(IAM.get("CBDC_IAM_WEB_BFF_CLIENT_ID")).getFirst();
            assertThat(bff.isPublicClient()).isFalse();
            assertThat(bff.getClientAuthenticatorType()).isEqualTo("client-jwt");
            assertThat(bff.getAttributes()).containsEntry("dpop.bound.access.tokens", "true");
            var svc = clients.findByClientId(IAM.get("CBDC_IAM_SERVICES_CLIENT_ID")).getFirst();
            assertThat(svc.getAttributes()).containsEntry("tls.client.certificate.bound.access.tokens", "true");
            var policies = admin.realm(REALM).clientPoliciesPoliciesResource().getPolicies().getPolicies();
            assertThat(policies).anySatisfy(p -> assertThat(p.getProfiles()).contains("fapi-2-security-profile"));
        }
    }

    @Test
    void realmImportPublishesPs256SigningKeysAndHardenedSettings() throws Exception {
        HttpResponse<String> wk = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create(issuer() + "/.well-known/openid-configuration")).build(), HttpResponse.BodyHandlers.ofString());
        JsonNode cfg = JSON.readTree(wk.body());
        assertThat(cfg.path("issuer").asText()).isEqualTo(issuer());
        assertThat(cfg.path("pushed_authorization_request_endpoint").asText()).isNotBlank();
        assertThat(cfg.path("dpop_signing_alg_values_supported").toString()).contains("ES256");
        try (Keycloak admin = keycloak.getKeycloakAdminClient()) {
            var rep = admin.realm(REALM).toRepresentation();
            assertThat(rep.getAccessTokenLifespan()).isEqualTo(300);
            assertThat(rep.isBruteForceProtected()).isTrue();
            assertThat(rep.isEventsEnabled()).isTrue();
            assertThat(rep.isAdminEventsEnabled()).isTrue();
            assertThat(rep.getDefaultSignatureAlgorithm()).isEqualTo("PS256");
            var app = admin.realm(REALM).clients().findByClientId(APP_CLIENT).getFirst();
            assertThat(app.isPublicClient()).isTrue();
            assertThat(app.isDirectAccessGrantsEnabled()).isFalse();
            assertThat(app.getAttributes()).containsEntry("pkce.code.challenge.method", "S256");
            var fapi = admin.realm(REALM).clientPoliciesPoliciesResource().getPolicies().getPolicies();
            assertThat(fapi).anySatisfy(p -> {
                assertThat(p.getName()).isEqualTo("cbdc-fapi-2-dpop");
                assertThat(p.getProfiles()).contains("fapi-2-dpop-security-profile");
            });
            var api = admin.realm(REALM).clients().findByClientId(API_CLIENT).getFirst();
            assertThat(api.getAuthorizationServicesEnabled()).isTrue();
            var authz = admin.realm(REALM).clients().get(api.getId()).authorization();
            assertThat(authz.scopes().scopes()).extracting(s -> s.getName())
                    .containsExactlyInAnyOrder("wallet:read", "wallet:transfer", "outbox:read");
            assertThat(authz.policies().policies()).extracting(p -> p.getName())
                    .contains("only-wallet-owner-role", "only-cbdc-operator", "require-mfa-loa2", "outbox-read-permission");
        }
    }

    @Test
    void realTokensCarryRolesAudienceAcrAndDpopBinding() throws Exception {
        JsonNode c = claims(userToken("cbdc-it-only", "it-alice"));
        assertThat(c.path("iss").asText()).isEqualTo(issuer());
        assertThat(c.path("aud").toString()).contains("cbdc-wallet-api");
        assertThat(c.path("realm_access").path("roles").toString()).contains("wallet-owner");
        assertThat(c.path("resource_access").path("cbdc-wallet-api").path("roles").toString()).contains("wallet.read");
        assertThat(c.path("cnf").path("jkt").asText()).isNotBlank();
        assertThat(c.path("acr").asText()).isNotBlank();
        assertThat(c.path("exp").asLong() - c.path("iat").asLong()).isEqualTo(300);
        assertThat(c.has("email")).as("PII minimised: no email in access token").isFalse();
        assertThat(c.has("name")).isFalse();
    }

    @Test
    void ownerTokenIsAcceptedButOutboxIsOperatorOnly() throws Exception {
        getAs("/api/v1/cbdc/journeys/outbox", userToken("cbdc-it-only", "it-alice"))
                // #160's @PreAuthorize(ROLE_cbdc-operator) denies first; the PDP reason is covered in CbdcAccessPolicyUnitTest.
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));
    }

    @Test
    void operatorWithPasswordOnlyMustStepUp() throws Exception {
        getAs("/api/v1/cbdc/journeys/outbox", userToken("cbdc-it-only", "it-operator"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("insufficient_user_authentication")));
    }

    @Test
    void ownerCannotReadForeignOrUnknownWallet() throws Exception {
        getAs("/api/v1/cbdc/journeys/wallets/wal-someone-else", userToken("cbdc-it-only", "it-bob"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("wallet_access_denied"));
    }

    @Test
    void tokenWithoutWalletApiAudienceIsRejected() throws Exception {
        getAs("/api/v1/cbdc/journeys/outbox", userToken("cbdc-it-no-audience", "it-operator"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tamperedRealTokenIsRejected() throws Exception {
        String t = userToken("cbdc-it-only", "it-alice");
        String[] p = t.split("\\.");
        JsonNode c = claims(t);
        ((com.fasterxml.jackson.databind.node.ObjectNode) c.path("realm_access")).set("roles", JSON.valueToTree(List.of("cbdc-operator")));
        String forged = p[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(JSON.writeValueAsBytes(c)) + "." + p[2];
        getAs("/api/v1/cbdc/journeys/outbox", forged).andExpect(status().isUnauthorized());
    }
}
