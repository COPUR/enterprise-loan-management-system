package com.bank.parity.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalJwtIssuerTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private LocalJwtIssuer issuer;

    @AfterEach
    void stop() {
        if (issuer != null) {
            issuer.close();
        }
    }

    private ActorRegistry actors() {
        return new ActorRegistry(Map.of(
                "banker", new Actor("banker", List.of("banker"), "banker-1", null, "fintechbankx-web", false),
                "customer", new Actor("customer", List.of("customer"), null, "customerId", "fintechbankx-web", false),
                "anonymous", new Actor("anonymous", List.of(), null, null, null, true),
                "svc_loan", new Actor("svc_loan", List.of("service"), "service-account-svc-ln-loan-lifecycle", null,
                        "svc-ln-loan-lifecycle", false)));
    }

    @Test
    void mintsRs256TokensVerifiableAgainstServedJwks() throws Exception {
        issuer = LocalJwtIssuer.start(actors());

        String token = issuer.tokenFor("banker", Map.of(), "svc-ln-loan-lifecycle").orElseThrow();

        HttpResponse<String> jwks = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(issuer.jwksUri())).build(), HttpResponse.BodyHandlers.ofString());
        RSAKey key = (RSAKey) JWKSet.parse(jwks.body()).getKeys().getFirst();
        SignedJWT jwt = SignedJWT.parse(token);
        assertThat(jwt.verify(new RSASSAVerifier(key))).isTrue();
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo(issuer.issuerUri());
        assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("banker-1");
        assertThat(jwt.getJWTClaimsSet().getAudience()).contains("svc-ln-loan-lifecycle");
        assertThat(jwt.getJWTClaimsSet().getStringClaim("azp")).isEqualTo("fintechbankx-web");
        assertThat(jwt.getJWTClaimsSet().getClaim("customer_id")).as("only customers carry customer_id").isNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> realmAccess = (Map<String, Object>) jwt.getJWTClaimsSet().getClaim("realm_access");
        assertThat(realmAccess.get("roles")).isEqualTo(List.of("banker"));
    }

    @Test
    void subjectCanComeFromAScenarioVariable() throws Exception {
        issuer = LocalJwtIssuer.start(actors());

        String token = issuer.tokenFor("customer", Map.of("customerId", mapper.readTree("\"C-42\"")), "monolith")
                .orElseThrow();

        assertThat(SignedJWT.parse(token).getJWTClaimsSet().getSubject()).isEqualTo("C-42");
        assertThat(SignedJWT.parse(token).getJWTClaimsSet().getStringClaim("customer_id")).isEqualTo("C-42");
    }

    @Test
    void anonymousActorGetsNoToken() {
        issuer = LocalJwtIssuer.start(actors());

        assertThat(issuer.tokenFor("anonymous", Map.of(), "svc")).isEmpty();
    }

    @Test
    void servesOpenIdDiscoveryDocument() throws Exception {
        issuer = LocalJwtIssuer.start(actors());

        HttpResponse<String> discovery = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(issuer.issuerUri() + "/.well-known/openid-configuration")).build(),
                HttpResponse.BodyHandlers.ofString());
        JsonNode doc = mapper.readTree(discovery.body());

        assertThat(doc.get("issuer").asText()).isEqualTo(issuer.issuerUri());
        assertThat(doc.get("jwks_uri").asText()).isEqualTo(issuer.jwksUri());
    }

    @Test
    void tokenEndpointIssuesClientCredentialsTokensForTheServicesAudiences() throws Exception {
        issuer = LocalJwtIssuer.start(actors(), 0, null, List.of("svc-cus-profile-kyc", "svc-rsk-decisioning"));

        String basic = Base64.getEncoder().encodeToString("svc-ln-loan-lifecycle:any-secret".getBytes());
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(issuer.issuerUri() + "/protocol/openid-connect/token"))
                        .header("Authorization", "Basic " + basic)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = mapper.readTree(response.body());
        assertThat(body.get("token_type").asText()).isEqualTo("Bearer");
        assertThat(body.get("expires_in").asInt()).isPositive();
        SignedJWT jwt = SignedJWT.parse(body.get("access_token").asText());
        assertThat(jwt.getJWTClaimsSet().getAudience()).contains("svc-cus-profile-kyc", "svc-rsk-decisioning");
        assertThat(jwt.getJWTClaimsSet().getStringClaim("azp")).isEqualTo("svc-ln-loan-lifecycle");
        assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("service-account-svc-ln-loan-lifecycle");
        @SuppressWarnings("unchecked")
        Map<String, Object> realmAccess = (Map<String, Object>) jwt.getJWTClaimsSet().getClaim("realm_access");
        assertThat(realmAccess.get("roles")).isEqualTo(List.of("service"));
    }

    @Test
    void tokenEndpointRejectsOtherGrants() throws Exception {
        issuer = LocalJwtIssuer.start(actors(), 0, null, List.of());

        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(issuer.issuerUri() + "/protocol/openid-connect/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("grant_type=password&client_id=x")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(400);
    }

    @Test
    void keyFileKeepsTheSigningKeyAcrossRestarts(@TempDir Path dir) throws Exception {
        Path keyFile = dir.resolve("issuer-key.json");
        issuer = LocalJwtIssuer.start(actors(), 0, keyFile, List.of());
        String first = SignedJWT.parse(issuer.tokenFor("banker", Map.of(), "svc").orElseThrow()).getHeader().getKeyID();
        issuer.close();

        issuer = LocalJwtIssuer.start(actors(), 0, keyFile, List.of());
        String second = SignedJWT.parse(issuer.tokenFor("banker", Map.of(), "svc").orElseThrow()).getHeader().getKeyID();

        assertThat(Files.exists(keyFile)).isTrue();
        assertThat(second).isEqualTo(first);
    }

    @Test
    void anActorsClaimsAreAddedToItsTokens() throws Exception {
        ActorRegistry registry = new ActorRegistry(Map.of("tpp", new Actor("tpp", List.of("tpp"), "service-account-tpp-001",
                null, "TPP-001", false, true, List.of("payments"), null, Map.of("fbx_client_type", "open-finance-tpp"))));
        issuer = LocalJwtIssuer.start(registry);

        String token = issuer.accessTokenFor("tpp", Map.of(), "svc-pay-request-to-pay").orElseThrow().value();

        assertThat(SignedJWT.parse(token).getJWTClaimsSet().getStringClaim("fbx_client_type")).isEqualTo("open-finance-tpp");
    }

    @Test
    void anActorCannotOverrideTheClaimsTheIssuerOwns() {
        assertThatThrownBy(() -> new Actor("tpp", List.of("tpp"), "s", null, "TPP-001", false, true, List.of(), null,
                Map.of("azp", "TPP-002")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("azp");
    }

    @Test
    void dpopActorsGetTokensBoundToTheirProofKey() throws Exception {
        ActorRegistry registry = new ActorRegistry(Map.of(
                "tpp", new Actor("tpp", List.of("customer"), "PSU-001", null, "TPP-001", false, true,
                        List.of("read_accounts", "read_balances")),
                "banker", new Actor("banker", List.of("banker"), "banker-1", null, "fintechbankx-web", false)));
        issuer = LocalJwtIssuer.start(registry);

        AccessToken bound = issuer.accessTokenFor("tpp", Map.of(), "svc-of-personal-financial-data").orElseThrow();
        AccessToken plain = issuer.accessTokenFor("banker", Map.of(), "monolith").orElseThrow();

        assertThat(bound.dpopKey()).isNotNull();
        assertThat(issuer.accessTokenFor("tpp", Map.of(), "x").orElseThrow().dpopKey()).isSameAs(bound.dpopKey());
        com.nimbusds.jwt.JWTClaimsSet claims = SignedJWT.parse(bound.value()).getJWTClaimsSet();
        assertThat(claims.getJSONObjectClaim("cnf")).containsEntry("jkt", bound.dpopKey().computeThumbprint().toString());
        assertThat(claims.getStringClaim("scope")).isEqualTo("openid profile read_accounts read_balances");
        assertThat(claims.getStringClaim("azp")).isEqualTo("TPP-001");
        assertThat(plain.dpopKey()).isNull();
        assertThat(SignedJWT.parse(plain.value()).getJWTClaimsSet().getClaim("cnf")).isNull();
        assertThat(issuer.tokenFor("tpp", Map.of(), "x")).isPresent();
    }
}
