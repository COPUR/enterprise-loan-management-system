package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.CbdcJourneysApplication;
import com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyMandate;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.CbdcJourneyMandateEntity;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2SecurityProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.yaml.snakeyaml.Yaml;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcJourneysContractsAndUnitTest {

    private static final Instant NOW = Instant.parse("2026-12-05T09:00:00Z");

    @Test
    @SuppressWarnings("unchecked")
    void shouldSatisfyOpenApi31AsyncApi30AndInRepoManifest() throws Exception {
        Path base = Path.of("contracts").toAbsolutePath();
        if (!Files.exists(base)) {
            base = Path.of("amanahfi-platform/cbdc-journeys/contracts").toAbsolutePath();
        }
        String openapiRaw = Files.readString(base.resolve("cbdc-journeys-openapi.yaml"));
        assertThat(openapiRaw).doesNotContain("nullable:");
        Map<String, Object> openapi = new Yaml().load(openapiRaw);
        assertThat(openapi.get("openapi")).isEqualTo("3.1.0");
        assertThat(openapi.get("jsonSchemaDialect")).isEqualTo("https://json-schema.org/draft/2020-12/schema");
        assertThat(openapi.get("servers")).isNotNull();
        Map<String, Object> info = (Map<String, Object>) openapi.get("info");
        assertThat(info.get("license")).isNotNull();

        Map<String, Object> schemas = (Map<String, Object>) ((Map<String, Object>) openapi.get("components")).get("schemas");
        for (Map.Entry<String, Object> entry : schemas.entrySet()) {
            Map<String, Object> schema = (Map<String, Object>) entry.getValue();
            if ("object".equals(schema.get("type"))) {
                assertThat(schema.get("additionalProperties"))
                        .as("OpenAPI schema %s additionalProperties", entry.getKey())
                        .isEqualTo(Boolean.FALSE);
            }
        }
        Map<String, Object> resolveReq = (Map<String, Object>) schemas.get("ResolveHitlRequest");
        assertThat(((Map<String, Object>) resolveReq.get("properties"))).doesNotContainKey("approverId");

        Map<String, Object> paths = (Map<String, Object>) openapi.get("paths");
        for (String jPath : List.of(
                "/api/v1/cbdc/journeys/cb-j1/onboarding-funding",
                "/api/v1/cbdc/journeys/cb-j2/pay",
                "/api/v1/cbdc/journeys/cb-j3/disbursements",
                "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp")) {
            Map<String, Object> postOp = (Map<String, Object>) ((Map<String, Object>) paths.get(jPath)).get("post");
            Map<String, Object> responses = (Map<String, Object>) postOp.get("responses");
            assertThat(responses).as("404 response documented on %s", jPath).containsKey("404");
        }

        String asyncRaw = Files.readString(base.resolve("cbdc-journeys-asyncapi.yaml"));
        Map<String, Object> asyncapi = new Yaml().load(asyncRaw);
        assertThat(asyncapi.get("asyncapi")).isEqualTo("3.0.0");
        Map<String, Object> asyncSchemas = (Map<String, Object>) ((Map<String, Object>) asyncapi.get("components")).get("schemas");
        for (Map.Entry<String, Object> entry : asyncSchemas.entrySet()) {
            Map<String, Object> schema = (Map<String, Object>) entry.getValue();
            assertThat(schema.get("additionalProperties"))
                    .as("AsyncAPI schema %s additionalProperties", entry.getKey())
                    .isEqualTo(Boolean.FALSE);
        }

        Path manifestPath = base.getParent().resolve("api-manifest.yaml");
        Map<String, Object> manifest = new Yaml().load(Files.readString(manifestPath));
        Map<String, Object> meta = (Map<String, Object>) manifest.get("metadata");
        assertThat(meta.get("family")).isEqualTo("CBDC");
        assertThat(meta.get("registeredExternally")).isEqualTo(false);
    }

    @Test
    void shouldEnforceTraceparentHitlDualControlTimeoutAndVerifierFailClosed() throws Exception {
        String generated = CbdcTraceparentSupport.generate();
        assertThat(generated).matches("^00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-01$");
        assertThat(CbdcTraceparentSupport.normalizeOrGenerate(null)).matches("^00-[0-9a-f]{32}-[0-9a-f]{16}-01$");

        assertThatThrownBy(() -> CbdcTraceparentSupport.normalizeOrGenerate("00-" + "0".repeat(32) + "-" + "0".repeat(16) + "-01"))
                .hasMessageContaining("traceparent");

        CbdcJourneyMandate mandate = new CbdcJourneyMandate(
                "m-1", "agent-1", "w-1", CbdcJourneyMandate.Status.ACTIVE, "AED",
                BigInteger.valueOf(1000), BigInteger.valueOf(5000), BigInteger.ZERO, LocalDate.of(2026, 12, 5),
                BigInteger.valueOf(500), Set.of(CbdcJourneyCode.CB_J1, CbdcJourneyCode.CB_J2),
                Set.of("MERCH-1", "ACME, LLC"), Set.of("DOMESTIC"), NOW.plusSeconds(3600), null, null, 0L
        );
        mandate.assertOwnedBy("agent-1");
        mandate.assertWalletMatches("w-1");
        mandate.assertCurrencyMatches("AED");
        assertThatThrownBy(() -> mandate.assertOwnedBy("other-agent"))
                .isInstanceOf(CbdcJourneyDeniedException.class);
        assertThatThrownBy(() -> mandate.assertWalletMatches("other-wallet"))
                .isInstanceOf(CbdcJourneyDeniedException.class);
        assertThatThrownBy(() -> mandate.assertCurrencyMatches("USD"))
                .isInstanceOf(CbdcJourneyDeniedException.class);
        assertThat(CbdcJourneyMandateEntity.fromDomain(mandate).toDomain().getAllowedCounterparties())
                .containsExactlyInAnyOrder("MERCH-1", "ACME, LLC");

        mandate.assertUsable(CbdcJourneyCode.CB_J2, "MERCH-1", "DOMESTIC", BigInteger.valueOf(200), NOW);
        assertThatThrownBy(() -> mandate.assertUsable(CbdcJourneyCode.CB_J4, "MERCH-1", "DOMESTIC", BigInteger.valueOf(200), NOW))
                .isInstanceOf(CbdcJourneyDeniedException.class);
        mandate.revoke("Done", NOW);
        assertThatThrownBy(() -> mandate.revoke("Again", NOW.plusSeconds(5)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("already revoked");

        String fp1 = CbdcHitlApproval.fingerprint(CbdcJourneyCode.CB_J4, "m-1", "w-1", "target", "100", "AED", "fx=19500");
        String fp2 = CbdcHitlApproval.fingerprint(CbdcJourneyCode.CB_J4, "m-1", "w-1", "target", "100", "AED", "fx=20000");
        assertThat(fp1).isNotEqualTo(fp2);

        CbdcHitlApproval approval = new CbdcHitlApproval(
                "h-1", CbdcJourneyCode.CB_J3, "m-1",
                CbdcHitlApproval.fingerprint(CbdcJourneyCode.CB_J3, "m-1", "w-1", "target", "100", "AED"),
                CbdcHitlApproval.Status.PENDING, "agent-1", null, null, false, NOW.plusSeconds(60), 0L
        );
        assertThatThrownBy(() -> approval.resolve("agent-1", true, "self approve", NOW))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("Dual-control");
        assertThatThrownBy(() -> approval.resolve("approver-2", true, "late", NOW.plusSeconds(61)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("timed out");

        ObjectMapper mapper = new ObjectMapper();
        CbdcFapi2JwtDpopVerifier verifier = new CbdcFapi2JwtDpopVerifier(
                new CbdcFapi2SecurityProperties(),
                mapper,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/cbdc/journeys/audit");
        assertThatThrownBy(() -> verifier.verify(req))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessageContaining("fail-closed");

        // Blank expectedIssuer/expectedAudience with SPKI configured must also fail closed
        KeyPairGenerator rsaGen = KeyPairGenerator.getInstance("RSA");
        rsaGen.initialize(2048);
        KeyPair rsa = rsaGen.generateKeyPair();
        CbdcFapi2SecurityProperties noIssProps = new CbdcFapi2SecurityProperties();
        noIssProps.setTrustedPublicKeysSpki(Map.of("k1", Base64.getEncoder().encodeToString(rsa.getPublic().getEncoded())));
        CbdcFapi2JwtDpopVerifier noIssVerifier = new CbdcFapi2JwtDpopVerifier(noIssProps, mapper, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> noIssVerifier.verify(req))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessageContaining("fail-closed");

        // Signed JWT missing sub claim must fail closed
        KeyPairGenerator ecGen = KeyPairGenerator.getInstance("EC");
        ecGen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
        KeyPair ec = ecGen.generateKeyPair();
        ECPublicKey ecPub = (ECPublicKey) ec.getPublic();
        byte[] xBytes = ecPub.getW().getAffineX().toByteArray();
        byte[] yBytes = ecPub.getW().getAffineY().toByteArray();
        byte[] x32 = new byte[32];
        byte[] y32 = new byte[32];
        System.arraycopy(xBytes, Math.max(0, xBytes.length - 32), x32, Math.max(0, 32 - xBytes.length), Math.min(32, xBytes.length));
        System.arraycopy(yBytes, Math.max(0, yBytes.length - 32), y32, Math.max(0, 32 - yBytes.length), Math.min(32, yBytes.length));
        Map<String, Object> jwk = Map.of("kty", "EC", "crv", "P-256",
                "x", Base64.getUrlEncoder().withoutPadding().encodeToString(x32),
                "y", Base64.getUrlEncoder().withoutPadding().encodeToString(y32));
        String jkt = CbdcFapi2JwtDpopVerifier.computeRfc7638Thumbprint(mapper.valueToTree(jwk));

        String jwtHeader = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"RS256\",\"kid\":\"k1\"}".getBytes(StandardCharsets.UTF_8));
        Map<String, Object> missingSubClaims = new LinkedHashMap<>();
        missingSubClaims.put("iss", "https://auth.example");
        missingSubClaims.put("aud", "cbdc");
        missingSubClaims.put("exp", NOW.plusSeconds(300).getEpochSecond());
        missingSubClaims.put("scope", "cbdc:journey.read");
        missingSubClaims.put("cnf", Map.of("jkt", jkt));
        String jwtPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(mapper.writeValueAsBytes(missingSubClaims));
        Signature rsaSig = Signature.getInstance("SHA256withRSA");
        rsaSig.initSign(rsa.getPrivate());
        rsaSig.update((jwtHeader + "." + jwtPayload).getBytes(StandardCharsets.US_ASCII));
        String jwt = jwtHeader + "." + jwtPayload + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(rsaSig.sign());

        String dpopHeader = Base64.getUrlEncoder().withoutPadding().encodeToString(mapper.writeValueAsBytes(Map.of("alg", "ES256", "typ", "dpop+jwt", "jwk", jwk)));
        byte[] ath = MessageDigest.getInstance("SHA-256").digest(jwt.getBytes(StandardCharsets.US_ASCII));
        String dpopPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(mapper.writeValueAsBytes(Map.of(
                "jti", UUID.randomUUID().toString(),
                "htm", "GET",
                "htu", "http://localhost/api/v1/cbdc/journeys/audit",
                "iat", NOW.getEpochSecond(),
                "ath", Base64.getUrlEncoder().withoutPadding().encodeToString(ath))));
        Signature ecSig = Signature.getInstance("SHA256withECDSA");
        ecSig.initSign(ec.getPrivate());
        ecSig.update((dpopHeader + "." + dpopPayload).getBytes(StandardCharsets.US_ASCII));
        String dpop = dpopHeader + "." + dpopPayload + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(ecSig.sign());

        CbdcFapi2SecurityProperties fullProps = new CbdcFapi2SecurityProperties();
        fullProps.setTrustedPublicKeysSpki(noIssProps.getTrustedPublicKeysSpki());
        fullProps.setExpectedIssuer("https://auth.example");
        fullProps.setExpectedAudience("cbdc");
        CbdcFapi2JwtDpopVerifier fullVerifier = new CbdcFapi2JwtDpopVerifier(fullProps, mapper, Clock.fixed(NOW, ZoneOffset.UTC));

        MockHttpServletRequest missingSubReq = new MockHttpServletRequest("GET", "/api/v1/cbdc/journeys/audit");
        missingSubReq.setServerName("localhost");
        missingSubReq.setServerPort(80);
        missingSubReq.addHeader("X-FAPI-Interaction-ID", UUID.randomUUID().toString());
        missingSubReq.addHeader("Authorization", "DPoP " + jwt);
        missingSubReq.addHeader("DPoP", dpop);
        assertThatThrownBy(() -> fullVerifier.verify(missingSubReq))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessageContaining("missing sub");

        assertThat(new CbdcJourneysApplication().cbdcJourneysKafkaTemplate("localhost:9092")).isNotNull();
    }
}
