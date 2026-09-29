package com.enterprise.openfinance.consentauthorization.infrastructure.integration;

import com.enterprise.openfinance.consentauthorization.Application;
import com.enterprise.openfinance.consentauthorization.domain.port.in.PkceAuthorizationUseCase;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.PkceAuthorizationController;
import com.enterprise.openfinance.consentauthorization.support.TestIssuerServer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With the default configuration the embedded authorization-code endpoints do not exist: Keycloak is the
 * authorization server, and {@code /oauth2/**} falls into the deny-by-default chain.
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
class EmbeddedAuthorizationServerDisabledTest {

    private static final TestIssuerServer ISSUER = TestIssuerServer.shared();

    @DynamicPropertySource
    static void issuer(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", ISSUER::issuer);
    }

    @Autowired
    private ApplicationContext context;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void embeddedAuthorizationServerBeansAreAbsent() {
        assertThat(context.getBeanNamesForType(PkceAuthorizationController.class)).isEmpty();
        assertThat(context.getBeanNamesForType(PkceAuthorizationUseCase.class)).isEmpty();
        assertThat(context.containsBean("embeddedAuthorizationServerFilterChain")).isFalse();
    }

    @Test
    void noHandlerIsMappedUnderOauth2() {
        assertThat(handlerMapping.getHandlerMethods().keySet())
                .flatMap(RequestMappingInfo::getPatternValues)
                .isNotEmpty()
                .noneMatch(pattern -> pattern.startsWith("/oauth2"));
    }

    @Test
    void oauthEndpointsAreDeniedByDefault() throws Exception {
        mockMvc.perform(get("/oauth2/authorize")
                        .queryParam("response_type", "code")
                        .queryParam("client_id", "mobile-app")
                        .queryParam("redirect_uri", "https://tpp.example/callback")
                        .queryParam("scope", "ReadAccounts")
                        .queryParam("consent_id", "CONSENT-1")
                        .queryParam("code_challenge", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
                        .queryParam("code_challenge_method", "S256"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));

        mockMvc.perform(post("/oauth2/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "authorization_code")
                        .param("code", "code")
                        .param("code_verifier", "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
                        .param("client_id", "mobile-app")
                        .param("redirect_uri", "https://tpp.example/callback"))
                .andExpect(status().isUnauthorized());
    }
}
