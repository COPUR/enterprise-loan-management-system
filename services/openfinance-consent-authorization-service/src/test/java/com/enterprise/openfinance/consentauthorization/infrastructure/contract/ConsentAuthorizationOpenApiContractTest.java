package com.enterprise.openfinance.consentauthorization.infrastructure.contract;

import com.enterprise.openfinance.consentauthorization.Application;
import com.enterprise.openfinance.consentauthorization.support.TestIssuerServer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.MethodParameter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OpenAPI parity (implementation plan, universal task list; ADR-007 contract-first): the consent API's handler
 * mappings are compared with the canonical {@code api/openapi/consent-authorization-service.yaml} in both
 * directions, for operations, parameters and request bodies. The implementation may accept more than the contract
 * (a backward-compatible addition) only where {@link #ACCEPTED_RELAXATIONS} names it; it may never require
 * something the contract does not declare.
 * <p>
 * Every operation documents the security responses 401 and 403 with the {@code ErrorResponse} body, as the
 * repository's OpenAPI gate requires for secured operations. The 409 responses of authorize and revoke and the 400
 * responses of the other operations are not in the contract yet (README, Known gaps).
 */
@Tag("contract")
@SpringBootTest(
        classes = Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "openfinance.consent.persistence.mode=inmemory",
                "openfinance.outbox.enabled=false",
                "openfinance.internal.tokens.storage=memory",
                "openfinance.internal.secrets.storage=memory"
        }
)
@ActiveProfiles("test")
class ConsentAuthorizationOpenApiContractTest {

    private static final TestIssuerServer ISSUER = TestIssuerServer.shared();
    private static final String CONTRACT = "api/openapi/consent-authorization-service.yaml";
    private static final String PUBLIC_API_PREFIX = "/open-finance/";
    private static final Set<String> FAPI_HEADERS = Set.of("authorization", "dpop", "x-fapi-interaction-id");

    /**
     * {@code ?customerId=} is optional in the implementation and derived from the access token when absent;
     * the contract still marks it required (ADR-007 backward compatibility; removal is on the OpenAPI v-next
     * backlog, DDD principles section 7 item 6).
     */
    private static final Set<String> ACCEPTED_RELAXATIONS = Set.of("GET /open-finance/v1/consents query customerid");

    private static Map<String, Operation> contract;

    @DynamicPropertySource
    static void issuer(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", ISSUER::issuer);
    }

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @BeforeAll
    static void loadContract() throws IOException {
        contract = contractOperations(loadSpec());
    }

    @Test
    void implementedOperationsMatchCanonicalContract() {
        Map<String, HandlerMethod> implemented = implementedPublicOperations();

        assertThat(contract).as("the contract declares operations").isNotEmpty();
        assertThat(implemented.keySet())
                .as("public operations implemented but missing from the contract, or declared but not implemented")
                .containsExactlyInAnyOrderElementsOf(contract.keySet());
    }

    @Test
    void requiredFapiHeadersAreDeclaredAndEnforced() {
        Map<String, HandlerMethod> implemented = implementedPublicOperations();

        contract.forEach((operation, declared) -> {
            Set<String> contractHeaders = declared.required("header");
            assertThat(contractHeaders).as(operation + " contract headers").containsAll(FAPI_HEADERS);
            assertThat(requiredHeaders(implemented.get(operation)))
                    .as(operation + " required headers")
                    .isEqualTo(contractHeaders);
        });
    }

    @Test
    void parametersAndRequestBodiesMatchCanonicalContract() {
        Map<String, HandlerMethod> implemented = implementedPublicOperations();

        contract.forEach((operation, declared) -> {
            HandlerMethod handler = implemented.get(operation);
            assertThat(countOf(handler, PathVariable.class))
                    .as(operation + " path parameters")
                    .isEqualTo(declared.all("path").size());

            Set<String> accepted = queryParameters(handler, false);
            Set<String> required = queryParameters(handler, true);
            assertThat(accepted).as(operation + " query parameters").isEqualTo(declared.all("query"));
            assertThat(declared.required("query")).as(operation + " never requires an undeclared parameter")
                    .containsAll(required);
            for (String relaxed : difference(declared.required("query"), required)) {
                assertThat(ACCEPTED_RELAXATIONS)
                        .as(operation + " makes the required query parameter '" + relaxed + "' optional")
                        .contains(operation + " query " + relaxed);
            }

            assertThat(hasRequiredBody(handler))
                    .as(operation + " request body")
                    .isEqualTo(declared.requiresBody());
        });
    }

    /**
     * Every consent operation is protected by the scheme the runtime enforces: HTTP authentication scheme
     * {@code DPoP} (RFC 9449; guardrails catalog section 2.B, "Use DPoP token type for protected resource
     * endpoints"). The filter chain answers the {@code Bearer} scheme with 401, so a contract that documented it
     * would send generated clients down a path that cannot work. Scheme names are case-insensitive (RFC 9110
     * section 11.1). Under OAS 3.0.3 the {@code Authorization} header parameter is ignored, so only the security
     * scheme carries this rule.
     */
    @Test
    @SuppressWarnings("unchecked")
    void everyOperationRequiresTheDpopAuthenticationScheme() throws IOException {
        Map<String, Object> spec = loadSpec();
        Map<String, Object> components = (Map<String, Object>) spec.get("components");
        Map<String, Map<String, Object>> schemes = (Map<String, Map<String, Object>>) components.get("securitySchemes");

        ((Map<String, Map<String, Object>>) spec.get("paths")).forEach((path, item) -> item.forEach((method, value) -> {
            if (!Set.of("get", "put", "post", "delete", "patch").contains(method)) {
                return;
            }
            List<Map<String, Object>> security =
                    (List<Map<String, Object>>) ((Map<String, Object>) value).get("security");
            String operation = operationKey(method, path);
            assertThat(security).as(operation + " declares a security requirement").isNotEmpty();
            for (Map<String, Object> requirement : security) {
                for (String schemeName : requirement.keySet()) {
                    Map<String, Object> scheme = schemes.get(schemeName);
                    assertThat(scheme).as(operation + " security scheme " + schemeName).isNotNull();
                    assertThat(scheme.get("type")).as(operation + " " + schemeName + " type").isEqualTo("http");
                    assertThat(String.valueOf(scheme.get("scheme")))
                            .as(operation + " " + schemeName + " HTTP authentication scheme")
                            .isEqualToIgnoringCase("DPoP");
                }
            }
        }));
    }

    /**
     * The consent API's error contract for its security responses: every operation lists 401 and 403 with
     * {@code ErrorResponse}, whose four fields are required (guardrails catalog section 2.B, consistent error
     * contract; the repository's OpenAPI gate enforces the same for secured operations).
     */
    @Test
    @SuppressWarnings("unchecked")
    void everyOperationDocumentsItsSecurityErrorResponses() throws IOException {
        Map<String, Object> spec = loadSpec();
        Map<String, Object> schemas = (Map<String, Object>) ((Map<String, Object>) spec.get("components")).get("schemas");
        assertThat((List<String>) ((Map<String, Object>) schemas.get("ErrorResponse")).get("required"))
                .containsExactlyInAnyOrder("code", "message", "interactionId", "timestamp");

        ((Map<String, Map<String, Object>>) spec.get("paths")).forEach((path, item) -> item.forEach((method, value) -> {
            if (!Set.of("get", "put", "post", "delete", "patch").contains(method)) {
                return;
            }
            Map<String, Object> responses = (Map<String, Object>) ((Map<String, Object>) value).get("responses");
            for (String status : List.of("401", "403")) {
                Map<String, Object> response = (Map<String, Object>) responses.get(status);
                assertThat(response).as(operationKey(method, path) + " documents " + status).isNotNull();
                Map<String, Object> json = (Map<String, Object>) ((Map<String, Object>) response.get("content"))
                        .get("application/json");
                assertThat(((Map<String, Object>) json.get("schema")).get("$ref"))
                        .as(operationKey(method, path) + " " + status + " body")
                        .isEqualTo("#/components/schemas/ErrorResponse");
            }
        }));
    }

    @Test
    void embeddedOAuthPathsAbsentWhenDisabled() {
        assertThat(handlerMapping.getHandlerMethods().keySet())
                .flatMap(RequestMappingInfo::getPatternValues)
                .isNotEmpty()
                .noneMatch(pattern -> pattern.startsWith("/oauth2"));
        assertThat(contract.keySet())
                .as("the canonical consent contract publishes no /oauth2 endpoints; Keycloak is the authorization server")
                .noneMatch(operation -> operation.contains(" /oauth2"));
    }

    private Map<String, HandlerMethod> implementedPublicOperations() {
        Map<String, HandlerMethod> operations = new TreeMap<>();
        handlerMapping.getHandlerMethods().forEach((info, handler) -> {
            for (String pattern : info.getPatternValues()) {
                if (!pattern.startsWith(PUBLIC_API_PREFIX)) {
                    continue;
                }
                for (RequestMethod method : info.getMethodsCondition().getMethods()) {
                    operations.put(operationKey(method.name(), pattern), handler);
                }
            }
        });
        return operations;
    }

    private static Set<String> requiredHeaders(HandlerMethod handler) {
        Set<String> headers = new TreeSet<>();
        for (MethodParameter parameter : handler.getMethodParameters()) {
            RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
            if (header != null && header.required()) {
                headers.add(lower(header.value().isEmpty() ? header.name() : header.value()));
            }
        }
        return headers;
    }

    private static Set<String> queryParameters(HandlerMethod handler, boolean requiredOnly) {
        Set<String> names = new TreeSet<>();
        for (MethodParameter parameter : handler.getMethodParameters()) {
            RequestParam param = parameter.getParameterAnnotation(RequestParam.class);
            if (param != null && (!requiredOnly || param.required())) {
                names.add(lower(param.value().isEmpty() ? param.name() : param.value()));
            }
        }
        return names;
    }

    private static long countOf(HandlerMethod handler, Class<? extends java.lang.annotation.Annotation> annotation) {
        long count = 0;
        for (MethodParameter parameter : handler.getMethodParameters()) {
            if (parameter.hasParameterAnnotation(annotation)) {
                count++;
            }
        }
        return count;
    }

    private static boolean hasRequiredBody(HandlerMethod handler) {
        for (MethodParameter parameter : handler.getMethodParameters()) {
            RequestBody body = parameter.getParameterAnnotation(RequestBody.class);
            if (body != null && body.required()) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Operation> contractOperations(Map<String, Object> spec) {
        List<Map<String, Object>> servers = (List<Map<String, Object>>) spec.get("servers");
        String basePath = URI.create((String) servers.getFirst().get("url")).getPath();
        Map<String, Object> components = (Map<String, Object>) spec.getOrDefault("components", Map.of());
        Map<String, Object> sharedParameters = (Map<String, Object>) components.getOrDefault("parameters", Map.of());

        Map<String, Operation> operations = new TreeMap<>();
        ((Map<String, Map<String, Object>>) spec.get("paths")).forEach((path, item) -> item.forEach((method, value) -> {
            if (!Set.of("get", "put", "post", "delete", "patch", "head", "options").contains(method)) {
                return;
            }
            Map<String, Object> definition = (Map<String, Object>) value;
            List<Map<String, Object>> parameters = new ArrayList<>();
            for (Map<String, Object> parameter : (List<Map<String, Object>>) definition.getOrDefault(
                    "parameters", List.of())) {
                Object reference = parameter.get("$ref");
                parameters.add(reference == null
                        ? parameter
                        : (Map<String, Object>) sharedParameters.get(
                                ((String) reference).substring("#/components/parameters/".length())));
            }
            Map<String, Object> body = (Map<String, Object>) definition.get("requestBody");
            operations.put(operationKey(method, basePath + path),
                    new Operation(parameters, body != null && Boolean.TRUE.equals(body.get("required"))));
        }));
        return operations;
    }

    private static String operationKey(String method, String path) {
        return method.toUpperCase(Locale.ROOT) + " " + path.replaceAll("\\{[^}]+}", "{}");
    }

    private static Set<String> difference(Set<String> left, Set<String> right) {
        Set<String> result = new TreeSet<>(left);
        result.removeAll(right);
        return result;
    }

    private static String lower(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    private static Map<String, Object> loadSpec() throws IOException {
        for (String prefix : List.of("", "../", "../../", "../../../")) {
            Path candidate = Path.of(prefix + CONTRACT);
            if (Files.exists(candidate)) {
                try (Reader reader = Files.newBufferedReader(candidate)) {
                    return new Yaml(new SafeConstructor(new LoaderOptions())).load(reader);
                }
            }
        }
        throw new IOException("Unable to locate " + CONTRACT);
    }

    private record Operation(List<Map<String, Object>> parameters, boolean requiresBody) {

        Set<String> all(String location) {
            return names(location, false);
        }

        Set<String> required(String location) {
            return names(location, true);
        }

        private Set<String> names(String location, boolean requiredOnly) {
            Set<String> names = new TreeSet<>();
            for (Map<String, Object> parameter : parameters) {
                if (location.equals(parameter.get("in"))
                        && (!requiredOnly || Boolean.TRUE.equals(parameter.get("required")))) {
                    names.add(lower((String) parameter.get("name")));
                }
            }
            return names;
        }
    }
}
