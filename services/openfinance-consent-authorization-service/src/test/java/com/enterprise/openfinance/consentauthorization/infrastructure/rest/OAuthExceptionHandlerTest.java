package com.enterprise.openfinance.consentauthorization.infrastructure.rest;

import com.enterprise.openfinance.consentauthorization.domain.command.ExchangeAuthorizationCodeCommand;
import com.enterprise.openfinance.consentauthorization.domain.port.in.PkceAuthorizationUseCase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The OAuth error format through Spring's own exception resolution, with both advices registered as in the
 * application: the OAuth advice must win for the authorization-server controller.
 */
@Tag("unit")
class OAuthExceptionHandlerTest {

    private static final String CODE = "Q2hhbmdlZC1ieS10aGUtdGVzdC1zdWl0ZS1mb3ItY29kZQ";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";

    private final PkceAuthorizationUseCase useCase = Mockito.mock(PkceAuthorizationUseCase.class);
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new PkceAuthorizationController(useCase))
            .setControllerAdvice(new ConsentExceptionHandler(), new OAuthExceptionHandler())
            .build();

    @Test
    void oauthExceptionKeepsItsErrorAndStatus() throws Exception {
        Mockito.when(useCase.exchange(Mockito.any(ExchangeAuthorizationCodeCommand.class)))
                .thenThrow(new OAuthException("invalid_client", "client is not registered", HttpStatus.UNAUTHORIZED));

        mockMvc.perform(token(VERIFIER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_client"))
                .andExpect(jsonPath("$.error_description").value("client is not registered"));
    }

    @Test
    void malformedVerifierIsInvalidGrant() throws Exception {
        mockMvc.perform(token("not-a-verifier"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_grant"))
                .andExpect(jsonPath("$.error_description").value("code_verifier is invalid"));
        Mockito.verifyNoInteractions(useCase);
    }

    @Test
    void malformedOrMissingParameterIsInvalidRequestWithGenericDescription() throws Exception {
        mockMvc.perform(token(VERIFIER, "http://evil.example/cb"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(jsonPath("$.error_description").value(OAuthExceptionHandler.INVALID_REQUEST_DESCRIPTION));
        mockMvc.perform(post("/oauth2/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "authorization_code"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));
        Mockito.verifyNoInteractions(useCase);
    }

    @Test
    void constraintViolationIsInvalidRequest() throws Exception {
        Mockito.when(useCase.exchange(Mockito.any(ExchangeAuthorizationCodeCommand.class)))
                .thenThrow(new jakarta.validation.ConstraintViolationException("code: must not be blank", Set.of()));

        mockMvc.perform(token(VERIFIER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(content().string(not(containsString("must not be blank"))));
    }

    @Test
    void unexpectedFailureIsServerErrorWithoutDetail() throws Exception {
        Mockito.when(useCase.exchange(Mockito.any(ExchangeAuthorizationCodeCommand.class)))
                .thenThrow(new IllegalStateException("connection to db-primary.internal refused"));

        mockMvc.perform(token(VERIFIER))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("server_error"))
                .andExpect(jsonPath("$.code").doesNotExist())
                .andExpect(content().string(not(containsString("db-primary"))));
    }

    @Test
    void frameworkServerErrorIsServerError() throws Exception {
        Mockito.when(useCase.exchange(Mockito.any(ExchangeAuthorizationCodeCommand.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "token store unavailable"));

        mockMvc.perform(token(VERIFIER))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("server_error"))
                .andExpect(content().string(not(containsString("token store"))));
    }

    private static MockHttpServletRequestBuilder token(String verifier) {
        return token(verifier, "https://tpp.example/callback");
    }

    private static MockHttpServletRequestBuilder token(String verifier, String redirectUri) {
        return post("/oauth2/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "authorization_code")
                .param("code", CODE)
                .param("code_verifier", verifier)
                .param("client_id", "client-app")
                .param("redirect_uri", redirectUri);
    }
}
