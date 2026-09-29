package com.enterprise.openfinance.consentauthorization.infrastructure.integration;

import com.enterprise.openfinance.consentauthorization.Application;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentStore;
import com.enterprise.openfinance.consentauthorization.support.FapiTestTokens;
import com.enterprise.openfinance.consentauthorization.support.TestIssuerServer;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the real security filter chain and Spring Boot's issuer-uri JwtDecoder against an in-JVM issuer.
 * Each negative case changes exactly one field of the known-good token or proof. The ownership cases bind every
 * consent reference to the caller: a TPP reaches only its own participant's consents, and only the PSU, through
 * the bank's first-party channel with SCA, can authorize or list its consents.
 */
@Tag("integration")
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
@AutoConfigureMockMvc
class ConsentApiSecurityIntegrationTest {

    private static final TestIssuerServer ISSUER = TestIssuerServer.shared();
    private static final String CONSENTS_PATH = "/open-finance/v1/consents";
    private static final String CONSENTS_URL = "http://localhost" + CONSENTS_PATH;
    private static final String INVALID_PROOF_CHALLENGE = "DPoP error=\"invalid_dpop_proof\", algs=\"PS256 ES256\"";
    private static final RSAKey RSA_PROOF_KEY = FapiTestTokens.newRsaDpopKey();

    @DynamicPropertySource
    static void issuer(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", ISSUER::issuer);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ConsentStore consentStore;

    private final FapiTestTokens tokens = new FapiTestTokens(ISSUER);

    @Test
    void createsConsentWithValidDpopBoundToken() throws Exception {
        String accessToken = tokens.accessToken().sign();

        createConsent("DPoP " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void rejectsRequestWithoutAccessToken() throws Exception {
        createConsent(null, null)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "DPoP algs=\"PS256 ES256\""))
                .andExpect(jsonErrorBody("UNAUTHORIZED"));
    }

    @Test
    void rejectsForgedTokenWithValidLookingDPoPPrefix() throws Exception {
        createConsent("DPoP forged", "x")
                .andExpect(status().isUnauthorized())
                .andExpect(wwwAuthenticateError("invalid_token"))
                .andExpect(jsonErrorBody("UNAUTHORIZED"));
    }

    @Test
    void rejectsPlainBearerTokenEvenIfSignatureValid() throws Exception {
        String accessToken = tokens.accessToken().sign();

        createConsent("Bearer " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("DPoP")));
    }

    /**
     * A valid, correctly signed token that is not sender-constrained must not be usable as a bearer token: the
     * API accepts only the DPoP scheme (bearer token resolution is disabled).
     */
    @Test
    void rejectsUnboundBearerToken() throws Exception {
        String accessToken = tokens.accessToken().withoutDpopBinding().sign();

        createConsent("Bearer " + accessToken, null)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("DPoP")));
        createConsent("DPoP " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsProofSignedByDifferentKeyThanCnfJkt() throws Exception {
        String accessToken = tokens.accessToken().sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken)
                .signingKey(FapiTestTokens.newDpopKey())
                .sign();

        assertProofRejected(accessToken, proof);
    }

    /**
     * FAPI 2.0 (guardrails catalog section 2.A, XD-15): a proof signed with any algorithm outside the configured
     * PS256/ES256 set is refused before the access token or the consent is touched, even when it is otherwise
     * valid and bound to a valid PS256 access token. ES256K and EdDSA are covered by DpopProofAlgorithmFilterTest:
     * the JDK cannot sign secp256k1 or Ed25519 proofs for this test.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("proofAlgorithmsOutsideTheFapiSet")
    void rejectsProofSignedWithAlgorithmOutsideTheConfiguredSet(JWSAlgorithm algorithm, JWK proofKey)
            throws Exception {
        String customerId = uniqueCustomer();
        String accessToken = tokens.accessToken().confirmationKey(proofKey).sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken)
                .signingKey(proofKey)
                .algorithm(algorithm)
                .sign();

        createConsent(customerId, "DPoP " + accessToken, proof)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, INVALID_PROOF_CHALLENGE))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        assertThat(consentStore.findByCustomerId(customerId)).as("no consent is written").isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("proofAlgorithmsInTheFapiSet")
    void acceptsProofSignedWithConfiguredAlgorithm(JWSAlgorithm algorithm, JWK proofKey) throws Exception {
        String customerId = uniqueCustomer();
        String accessToken = tokens.accessToken().confirmationKey(proofKey).sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken)
                .signingKey(proofKey)
                .algorithm(algorithm)
                .sign();

        createConsent(customerId, "DPoP " + accessToken, proof)
                .andExpect(status().isCreated());
        assertThat(consentStore.findByCustomerId(customerId)).hasSize(1);
    }

    static Stream<Arguments> proofAlgorithmsOutsideTheFapiSet() {
        return Stream.of(
                Arguments.of(JWSAlgorithm.RS256, RSA_PROOF_KEY),
                Arguments.of(JWSAlgorithm.RS384, RSA_PROOF_KEY),
                Arguments.of(JWSAlgorithm.RS512, RSA_PROOF_KEY),
                Arguments.of(JWSAlgorithm.PS384, RSA_PROOF_KEY),
                Arguments.of(JWSAlgorithm.PS512, RSA_PROOF_KEY),
                Arguments.of(JWSAlgorithm.ES384, FapiTestTokens.newDpopKey(Curve.P_384)),
                Arguments.of(JWSAlgorithm.ES512, FapiTestTokens.newDpopKey(Curve.P_521)));
    }

    static Stream<Arguments> proofAlgorithmsInTheFapiSet() {
        return Stream.of(
                Arguments.of(JWSAlgorithm.PS256, RSA_PROOF_KEY),
                Arguments.of(JWSAlgorithm.ES256, FapiTestTokens.newDpopKey(Curve.P_256)));
    }

    @Test
    void rejectsProofWithWrongHtm() throws Exception {
        String accessToken = tokens.accessToken().sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken).method("GET").sign();

        assertProofRejected(accessToken, proof);
    }

    @Test
    void rejectsProofWithWrongHtu() throws Exception {
        String accessToken = tokens.accessToken().sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken)
                .targetUri("https://consent.open-finance.example.com" + CONSENTS_PATH)
                .sign();

        assertProofRejected(accessToken, proof);
    }

    /**
     * Each case below changes one field of an otherwise valid token or proof and pins the OAuth error. The
     * controls are Spring Security defaults (JwtTimestampValidator for the token; the DPoP proof validators for
     * iat, ath, typ and jti), so these tests are the regression net if a custom decoder or proof verifier ever
     * replaces them.
     */
    @Test
    void rejectsExpiredToken() throws Exception {
        assertTokenRejected(tokens.accessToken().expiresAt(Instant.now().minus(5, ChronoUnit.MINUTES)).sign());
    }

    @Test
    void rejectsTokenNotYetValid() throws Exception {
        assertTokenRejected(tokens.accessToken().notBefore(Instant.now().plus(5, ChronoUnit.MINUTES)).sign());
    }

    @Test
    void rejectsStaleProofIat() throws Exception {
        String accessToken = tokens.accessToken().sign();

        assertProofRejected(accessToken, tokens.proof("POST", CONSENTS_URL, accessToken)
                .issuedAt(Instant.now().minus(5, ChronoUnit.MINUTES))
                .sign());
    }

    @Test
    void rejectsFutureProofIat() throws Exception {
        String accessToken = tokens.accessToken().sign();

        assertProofRejected(accessToken, tokens.proof("POST", CONSENTS_URL, accessToken)
                .issuedAt(Instant.now().plus(5, ChronoUnit.MINUTES))
                .sign());
    }

    @Test
    void acceptsProofIssuedWithinTheAllowedClockSkew() throws Exception {
        String accessToken = tokens.accessToken().sign();

        createConsent(uniqueCustomer(), "DPoP " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken)
                .issuedAt(Instant.now().minusSeconds(20))
                .sign())
                .andExpect(status().isCreated());
    }

    @Test
    void rejectsProofBoundToAnotherAccessToken() throws Exception {
        String accessToken = tokens.accessToken().sign();
        String otherAccessToken = tokens.accessToken().sign();

        assertProofRejected(accessToken, tokens.proof("POST", CONSENTS_URL, accessToken)
                .boundTo(otherAccessToken)
                .sign());
    }

    @Test
    void rejectsProofWithJwtTyp() throws Exception {
        String accessToken = tokens.accessToken().sign();

        assertProofRejected(accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).type("JWT").sign());
    }

    @Test
    void rejectsProofWithoutJti() throws Exception {
        String accessToken = tokens.accessToken().sign();

        assertProofRejected(accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).withoutJti().sign());
    }

    /**
     * An unsigned proof passes DpopProofAlgorithmFilter (not a readable JWS) and is refused by Spring's proof
     * decoder; regression guard for that division of work.
     */
    @Test
    void rejectsUnsignedProof() throws Exception {
        String accessToken = tokens.accessToken().sign();

        assertProofRejected(accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).unsigned());
    }

    @Test
    void rejectsTwoDpopHeaders() throws Exception {
        String customerId = uniqueCustomer();
        String accessToken = tokens.accessToken().sign();

        mockMvc.perform(post(CONSENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                        .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                        .header("DPoP",
                                tokens.proof("POST", CONSENTS_URL, accessToken).sign(),
                                tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                        .content(consentPayload(customerId, FapiTestTokens.TPP_CLIENT)))
                .andExpect(status().isUnauthorized())
                .andExpect(wwwAuthenticateError("invalid_request"))
                .andExpect(jsonErrorBody("UNAUTHORIZED"));
        assertThat(consentStore.findByCustomerId(customerId)).isEmpty();
    }

    @Test
    void rejectsTokenWithWrongAudience() throws Exception {
        assertTokenRejected(tokens.accessToken().audience("another-resource-server").sign());
    }

    @Test
    void rejectsTokenWithWrongIssuer() throws Exception {
        assertTokenRejected(tokens.accessToken().issuer("https://untrusted-issuer.test.invalid").sign());
    }

    @Test
    void rejectsRs256SignedToken() throws Exception {
        assertTokenRejected(tokens.accessToken().algorithm(JWSAlgorithm.RS256).sign());
    }

    @Test
    void rejectsHs256Token() throws Exception {
        assertTokenRejected(tokens.accessToken().signWithHs256());
    }

    @Test
    void rejectsAlgNone() throws Exception {
        assertTokenRejected(tokens.accessToken().unsigned());
    }

    @Test
    void rejectsTokenWithoutRequiredScope() throws Exception {
        String accessToken = tokens.accessToken().scope("accounts").sign();

        createConsent("DPoP " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isForbidden())
                .andExpect(wwwAuthenticateError("insufficient_scope"))
                .andExpect(jsonErrorBody("FORBIDDEN"));
    }

    @Test
    void rejectsReplayedDpopProof() throws Exception {
        String accessToken = tokens.accessToken().sign();
        String proof = tokens.proof("POST", CONSENTS_URL, accessToken).sign();

        createConsent("DPoP " + accessToken, proof)
                .andExpect(status().isCreated());
        assertProofRejected(accessToken, proof);
    }

    @Test
    void tppCannotCreateConsentForOtherParticipant() throws Exception {
        String accessToken = tokens.accessToken().sign();

        send(HttpMethod.POST, CONSENTS_PATH, accessToken, consentPayload("CUST-SEC-OTHER", "TPP-SEC-02"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("Access to the consent is not permitted"));
    }

    @Test
    void otherTppGetsNotFoundForForeignConsent() throws Exception {
        String consentId = createConsentFor(uniqueCustomer());
        String consentPath = CONSENTS_PATH + "/" + consentId;

        send(HttpMethod.GET, consentPath, tokens.accessToken().authorizedParty("TPP-SEC-02").sign(), null)
                .andExpect(status().isNotFound());
        send(HttpMethod.GET, consentPath, tokens.accessToken().sign(), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consentId").value(consentId));
    }

    @Test
    void listForAnotherCustomerIsForbidden() throws Exception {
        String owner = uniqueCustomer();
        createConsentFor(owner);

        String otherPsuToken = tokens.psuAccessToken(uniqueCustomer()).sign();

        mockMvc.perform(dpopRequest(HttpMethod.GET, CONSENTS_PATH, otherPsuToken, null)
                        .queryParam("customerId", owner))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void listWithoutCustomerIdDerivesFromPrincipal() throws Exception {
        String customerId = uniqueCustomer();
        String consentId = createConsentFor(customerId);
        createConsentFor(uniqueCustomer());

        send(HttpMethod.GET, CONSENTS_PATH, tokens.psuAccessToken(customerId).sign(), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].consentId").value(consentId));
    }

    @Test
    void tppCannotAuthorizeConsent() throws Exception {
        String consentId = createConsentFor(uniqueCustomer());

        authorize(consentId, tokens.accessToken().sign())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertStatus(consentId, "PENDING");
    }

    @Test
    void firstPartyTokenWithoutRequiredAcrCannotAuthorize() throws Exception {
        String customerId = uniqueCustomer();
        String consentId = createConsentFor(customerId);

        authorize(consentId, tokens.psuAccessToken(customerId).acr(null).sign())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertStatus(consentId, "PENDING");
    }

    @Test
    void firstPartyPsuWithScaCanAuthorizeOwnConsent() throws Exception {
        String customerId = uniqueCustomer();
        String consentId = createConsentFor(customerId);

        authorize(consentId, tokens.psuAccessToken(customerId).sign())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHORIZED"));
    }

    @Test
    void otherTppCannotRevokeForeignConsent() throws Exception {
        String consentId = createConsentFor(uniqueCustomer());
        String revokePath = CONSENTS_PATH + "/" + consentId + "/revoke";

        send(HttpMethod.PATCH, revokePath, tokens.accessToken().authorizedParty("TPP-SEC-02").sign(),
                "{\"reason\":\"Not my consent\"}")
                .andExpect(status().isNotFound());
        assertStatus(consentId, "PENDING");
    }

    @Test
    void unmappedPathIsDenied() throws Exception {
        mockMvc.perform(get("/internal/v1/unknown"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/anything"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(not(containsString("Whitelabel"))));
    }

    @Test
    void lowercaseDpopSchemeIsAcceptedLikeTheFilterChainAcceptsIt() throws Exception {
        String accessToken = tokens.accessToken().sign();

        createConsent("dpop " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isCreated());
    }

    @Test
    void missingInteractionIdWithValidTokenReturns400() throws Exception {
        String accessToken = tokens.accessToken().sign();

        mockMvc.perform(post(CONSENTS_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                        .header("DPoP", tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consentPayload("CUST-SEC-NO-IX", FapiTestTokens.TPP_CLIENT)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request is invalid"));
    }

    @Test
    void oversizedPurposeReturns400NotServerError() throws Exception {
        String payload = consentPayload(uniqueCustomer(), FapiTestTokens.TPP_CLIENT)
                .replace("Security integration test", "p".repeat(501));

        send(HttpMethod.POST, CONSENTS_PATH, tokens.accessToken().sign(), payload)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("purpose must be at most 500 characters"));
    }

    @Test
    void nullScopeEntryReturns400NotServerError() throws Exception {
        String payload = consentPayload(uniqueCustomer(), FapiTestTokens.TPP_CLIENT)
                .replace("[\"ReadAccounts\"]", "[\"ReadAccounts\", null]");

        send(HttpMethod.POST, CONSENTS_PATH, tokens.accessToken().sign(), payload)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    /**
     * TC-SEC-002: an injection-shaped consent id or customer id is rejected by input validation (400) before any
     * lookup, so neither a 404 nor a database error can be observed.
     */
    @Test
    void sqlInjectionConsentIdReturns400() throws Exception {
        String accessToken = tokens.accessToken().sign();
        String injectedPath = CONSENTS_PATH + "/1'%20OR%20'1'='1";

        mockMvc.perform(request(HttpMethod.GET, URI.create(injectedPath))
                        .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                        .header("DPoP", tokens.proof("GET", "http://localhost" + injectedPath, accessToken).sign())
                        .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(content().string(not(containsString("OR"))));

        String customerId = uniqueCustomer();
        mockMvc.perform(dpopRequest(HttpMethod.GET, CONSENTS_PATH, tokens.psuAccessToken(customerId).sign(), null)
                        .queryParam("customerId", "1' OR '1'='1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void unknownPathReturns404NotServerError() throws Exception {
        send(HttpMethod.GET, "/open-finance/v1/unknown", tokens.accessToken().sign(), null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void wrongMethodReturns405() throws Exception {
        String consentId = createConsentFor(uniqueCustomer());

        send(HttpMethod.DELETE, CONSENTS_PATH + "/" + consentId, tokens.accessToken().sign(), null)
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("GET")))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
        assertStatus(consentId, "PENDING");
    }

    @Test
    void wrongMediaTypeReturns415() throws Exception {
        String accessToken = tokens.accessToken().sign();

        mockMvc.perform(dpopRequest(HttpMethod.POST, CONSENTS_PATH, accessToken, null)
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(consentPayload(uniqueCustomer(), FapiTestTokens.TPP_CLIENT)))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    private String createConsentFor(String customerId) throws Exception {
        String body = send(HttpMethod.POST, CONSENTS_PATH, tokens.accessToken().sign(),
                consentPayload(customerId, FapiTestTokens.TPP_CLIENT))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).path("consentId").asText();
    }

    private ResultActions authorize(String consentId, String accessToken) throws Exception {
        String authorizePath = CONSENTS_PATH + "/" + consentId + "/authorize";
        return send(HttpMethod.POST, authorizePath, accessToken, null);
    }

    private void assertStatus(String consentId, String expectedStatus) throws Exception {
        String consentPath = CONSENTS_PATH + "/" + consentId;
        send(HttpMethod.GET, consentPath, tokens.accessToken().sign(), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expectedStatus));
    }

    /**
     * Sends a DPoP-bound request; the proof's htu is the request URL without its query, as RFC 9449 requires.
     */
    private ResultActions send(HttpMethod method, String path, String accessToken, String body) throws Exception {
        return mockMvc.perform(dpopRequest(method, path, accessToken, body));
    }

    private MockHttpServletRequestBuilder dpopRequest(HttpMethod method, String path, String accessToken,
                                                      String body) {
        MockHttpServletRequestBuilder builder = request(method, path)
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", tokens.proof(method.name(), "http://localhost" + path, accessToken).sign())
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString());
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return builder;
    }

    private static String consentPayload(String customerId, String participantId) {
        return """
                {
                  "customerId": "%s",
                  "participantId": "%s",
                  "scopes": ["ReadAccounts"],
                  "purpose": "Security integration test",
                  "expiresAt": "%s"
                }
                """.formatted(customerId, participantId, Instant.now().plus(2, ChronoUnit.DAYS));
    }

    private static String uniqueCustomer() {
        return "CUST-SEC-" + UUID.randomUUID();
    }

    private void assertTokenRejected(String accessToken) throws Exception {
        createConsent("DPoP " + accessToken, tokens.proof("POST", CONSENTS_URL, accessToken).sign())
                .andExpect(status().isUnauthorized())
                .andExpect(wwwAuthenticateError("invalid_token"))
                .andExpect(jsonErrorBody("UNAUTHORIZED"));
    }

    private void assertProofRejected(String accessToken, String proof) throws Exception {
        createConsent("DPoP " + accessToken, proof)
                .andExpect(status().isUnauthorized())
                .andExpect(wwwAuthenticateError("invalid_dpop_proof"))
                .andExpect(jsonErrorBody("UNAUTHORIZED"));
    }

    private ResultActions createConsent(String authorization, String proof) throws Exception {
        return createConsent("CUST-SEC-001", authorization, proof);
    }

    private ResultActions createConsent(String customerId, String authorization, String proof) throws Exception {
        MockHttpServletRequestBuilder request = post(CONSENTS_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .content(consentPayload(customerId, FapiTestTokens.TPP_CLIENT));
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        if (proof != null) {
            request.header("DPoP", proof);
        }
        return mockMvc.perform(request);
    }

    /**
     * The whole challenge: the OAuth error code and the configured proof algorithms, never an
     * {@code error_description} that would leak validation detail (README error contract, guardrails section 2.B).
     */
    private static ResultMatcher wwwAuthenticateError(String error) {
        return header().string(HttpHeaders.WWW_AUTHENTICATE,
                "DPoP error=\"" + error + "\", algs=\"PS256 ES256\"");
    }

    /**
     * The consent API's JSON error body, which every 401 and 403 carries (README section Validation and errors).
     */
    private static ResultMatcher jsonErrorBody(String code) {
        return result -> {
            content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON).match(result);
            jsonPath("$.code").value(code).match(result);
            jsonPath("$.message").isNotEmpty().match(result);
            jsonPath("$.interactionId").isNotEmpty().match(result);
        };
    }
}
