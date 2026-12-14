package com.enterprise.openfinance.consentauthorization.infrastructure.contract;

import com.enterprise.openfinance.consentauthorization.Application;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentStore;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("contract")
@SpringBootTest(
        classes = Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "spring.profiles.active=test",
                "openfinance.consent.persistence.mode=inmemory",
                "openfinance.outbox.enabled=false",
                "openfinance.internal.tokens.storage=memory",
                "openfinance.internal.secrets.storage=memory",
                "openfinance.internal.security.jwt-hmac-secret=0123456789abcdef0123456789abcdef"
        }
)
@AutoConfigureMockMvc
class HighRiskConsentContractTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ConsentStore consentStore;

    @Test
    void shouldHonorHighRiskConsentLifecycleResponseContractsWithRbac() throws Exception {
        String createPayload = """
                {
                  "customerId": "CUST-CONTRACT-01",
                  "participantId": "TPP-CONTRACT-01",
                  "scopes": ["ReadAccounts", "ReadBalances"],
                  "purpose": "High-risk consent contract verification",
                  "expiresAt": "%s"
                }
                """.formatted(Instant.now().plus(2, ChronoUnit.DAYS));

        String createBody = mockMvc.perform(withFapiHeaders(post("/open-finance/v1/consents"))
                        .with(user("tpp-client").roles("TPP"))
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.consentId").isString())
                .andExpect(jsonPath("$.customerId").value("CUST-CONTRACT-01"))
                .andExpect(jsonPath("$.participantId").value("TPP-CONTRACT-01"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.scopes").isArray())
                .andExpect(jsonPath("$.purpose").value("High-risk consent contract verification"))
                .andExpect(jsonPath("$.createdAt").isString())
                .andExpect(jsonPath("$.expiresAt").isString())
                .andExpect(jsonPath("$.active").value(false))
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode created = objectMapper.readTree(createBody);
        String consentId = created.path("consentId").asString();
        assertThat(consentId).isNotBlank();
        assertThat(consentStore.findById(consentId)).isPresent();

        mockMvc.perform(withFapiHeaders(post("/open-finance/v1/consents/{ConsentId}/authorize", consentId))
                        .with(user("customer-01").roles("CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consentId").value(consentId))
                .andExpect(jsonPath("$.status").value("AUTHORIZED"))
                .andExpect(jsonPath("$.authorizedAt").isString())
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(withFapiHeaders(patch("/open-finance/v1/consents/{ConsentId}/revoke", consentId))
                        .with(user("tpp-client").roles("TPP"))
                        .contentType("application/json")
                        .content("""
                                {"reason":"Contract revocation test"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consentId").value(consentId))
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.revokedAt").isString())
                .andExpect(jsonPath("$.revocationReason").value("Contract revocation test"))
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void shouldEnforceRuntimeAuthenticationAndRbacOnHighRiskConsentEndpoints() throws Exception {
        String createPayload = """
                {
                  "customerId": "CUST-CONTRACT-AUTH",
                  "participantId": "TPP-CONTRACT-AUTH",
                  "scopes": ["ReadAccounts"],
                  "purpose": "Runtime RBAC enforcement",
                  "expiresAt": "%s"
                }
                """.formatted(Instant.now().plus(1, ChronoUnit.DAYS));
        String interactionId = UUID.randomUUID().toString();

        mockMvc.perform(post("/open-finance/v1/consents")
                        .header("Authorization", "DPoP consent-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", interactionId)
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.interactionId").value(interactionId))
                .andExpect(jsonPath("$.timestamp").isString());

        mockMvc.perform(post("/open-finance/v1/consents")
                        .with(user("guest-user").roles("GUEST"))
                        .header("Authorization", "DPoP consent-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", interactionId)
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.interactionId").value(interactionId))
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    void shouldRejectConsentRequestsMissingOrInvalidFapi2Headers() throws Exception {
        String createPayload = """
                {
                  "customerId": "CUST-CONTRACT-02",
                  "participantId": "TPP-CONTRACT-02",
                  "scopes": ["ReadAccounts"],
                  "purpose": "FAPI2 DPoP enforcement",
                  "expiresAt": "%s"
                }
                """.formatted(Instant.now().plus(1, ChronoUnit.DAYS));

        String interactionId = UUID.randomUUID().toString();

        mockMvc.perform(post("/open-finance/v1/consents")
                        .with(user("tpp-client").roles("TPP"))
                        .header("Authorization", "Bearer plain-bearer-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", interactionId)
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.interactionId").value(interactionId))
                .andExpect(jsonPath("$.timestamp").isString());

        mockMvc.perform(post("/open-finance/v1/consents")
                        .with(user("tpp-client").roles("TPP"))
                        .header("Authorization", "DPoP consent-token")
                        .header("DPoP", "   ")
                        .header("X-FAPI-Interaction-ID", interactionId)
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.interactionId").value(interactionId))
                .andExpect(jsonPath("$.timestamp").isString());

        mockMvc.perform(post("/open-finance/v1/consents")
                        .with(user("tpp-client").roles("TPP"))
                        .header("Authorization", "DPoP consent-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .header("X-FAPI-Interaction-ID", "   ")
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.timestamp").isString());

        mockMvc.perform(post("/open-finance/v1/consents")
                        .with(user("tpp-client").roles("TPP"))
                        .header("Authorization", "DPoP consent-token")
                        .header("DPoP", "dpop-proof-jwt")
                        .contentType("application/json")
                        .content(createPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldAlignCoreManifestAndOpenApiSpecForHighRiskConsentOperations() throws IOException {
        Yaml yaml = new Yaml();
        Map<String, Object> spec = yaml.load(loadFromRepo("api/openapi/consent-authorization-service.yaml"));
        Map<String, Object> manifest = yaml.load(loadFromRepo("api/contracts/consumer-provider-core.yaml"));

        Map<String, Object> paths = (Map<String, Object>) spec.get("paths");
        assertOperationSpec(paths, "/consents", "post", "201");
        assertOperationSpec(paths, "/consents/{ConsentId}/authorize", "post", "200");
        assertOperationSpec(paths, "/consents/{ConsentId}/revoke", "patch", "200");

        List<Map<String, Object>> contracts = (List<Map<String, Object>>) manifest.get("contracts");
        List<String> contractIds = contracts.stream().map(entry -> String.valueOf(entry.get("contractId"))).toList();
        assertThat(contractIds).contains(
                "consent-create-consent",
                "consent-authorize-consent",
                "consent-revoke-consent"
        );
    }

    @Test
    void shouldRespectLayer1ScaleSafetyOnConsentHotPath() throws IOException {
        String controllerSource = loadFromRepo(
                "services/openfinance-consent-authorization-service/src/main/java/com/enterprise/openfinance/consentauthorization/infrastructure/rest/ConsentManagementController.java"
        );
        assertThat(controllerSource).doesNotContain("Files.walk");
        assertThat(controllerSource).doesNotContain("Files.list");
        assertThat(controllerSource).doesNotContain(".findAll(");
    }

    @SuppressWarnings("unchecked")
    private static void assertOperationSpec(Map<String, Object> paths, String path, String method, String successStatus) {
        Map<String, Object> pathItem = (Map<String, Object>) paths.get(path);
        assertThat(pathItem).isNotNull();
        Map<String, Object> operation = (Map<String, Object>) pathItem.get(method);
        assertThat(operation).isNotNull();
        Map<String, Object> responses = (Map<String, Object>) operation.get("responses");
        assertThat(responses).containsKeys(successStatus, "401", "403");
        List<Map<String, Object>> parameters = (List<Map<String, Object>>) operation.get("parameters");
        List<String> refs = parameters.stream().map(param -> String.valueOf(param.get("$ref"))).toList();
        assertThat(refs).contains(
                "#/components/parameters/Authorization",
                "#/components/parameters/DPoP",
                "#/components/parameters/InteractionId"
        );
    }

    private static MockHttpServletRequestBuilder withFapiHeaders(MockHttpServletRequestBuilder builder) {
        return builder
                .header("Authorization", "DPoP consent-contract-token")
                .header("DPoP", "dpop-proof-jwt")
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .accept("application/json");
    }

    private static String loadFromRepo(String relativePath) throws IOException {
        List<Path> candidates = List.of(
                Path.of(relativePath),
                Path.of("..", relativePath),
                Path.of("../..", relativePath),
                Path.of("../../..", relativePath)
        );
        for (Path candidate : candidates) {
            if (Files.exists(candidate)) {
                return Files.readString(candidate);
            }
        }
        throw new IOException("Unable to locate " + relativePath);
    }
}
