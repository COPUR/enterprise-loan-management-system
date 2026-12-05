package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyMandate;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2SecurityProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.yaml.snakeyaml.Yaml;

import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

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
    void shouldEnforceTraceparentHitlDualControlTimeoutAndVerifierFailClosed() {
        String generated = CbdcTraceparentSupport.generate();
        assertThat(generated).matches("^00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-01$");
        assertThat(CbdcTraceparentSupport.normalizeOrGenerate(null)).matches("^00-[0-9a-f]{32}-[0-9a-f]{16}-01$");

        assertThatThrownBy(() -> CbdcTraceparentSupport.normalizeOrGenerate("00-" + "0".repeat(32) + "-" + "0".repeat(16) + "-01"))
                .hasMessageContaining("traceparent");

        CbdcJourneyMandate mandate = new CbdcJourneyMandate(
                "m-1", "agent-1", "w-1", CbdcJourneyMandate.Status.ACTIVE, "AED",
                BigInteger.valueOf(1000), BigInteger.valueOf(5000), BigInteger.ZERO, LocalDate.of(2026, 12, 5),
                BigInteger.valueOf(500), Set.of(CbdcJourneyCode.CB_J1, CbdcJourneyCode.CB_J2),
                Set.of("MERCH-1"), Set.of("DOMESTIC"), NOW.plusSeconds(3600), null, null, 0L
        );
        mandate.assertUsable(CbdcJourneyCode.CB_J2, "MERCH-1", "DOMESTIC", BigInteger.valueOf(200), NOW);
        assertThatThrownBy(() -> mandate.assertUsable(CbdcJourneyCode.CB_J4, "MERCH-1", "DOMESTIC", BigInteger.valueOf(200), NOW))
                .isInstanceOf(CbdcJourneyDeniedException.class);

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

        CbdcFapi2JwtDpopVerifier verifier = new CbdcFapi2JwtDpopVerifier(
                new CbdcFapi2SecurityProperties(),
                new ObjectMapper(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/cbdc/journeys/audit");
        assertThatThrownBy(() -> verifier.verify(req))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessageContaining("fail-closed");
    }
}
