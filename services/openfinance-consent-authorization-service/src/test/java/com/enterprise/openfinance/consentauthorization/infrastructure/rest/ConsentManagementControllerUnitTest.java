package com.enterprise.openfinance.consentauthorization.infrastructure.rest;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentManagementUseCase;
import com.enterprise.openfinance.consentauthorization.infrastructure.config.ResourceServerAccessProperties;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ConsentResponse;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.CreateConsentRequest;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.RevokeConsentRequest;
import com.enterprise.openfinance.consentauthorization.infrastructure.security.JwtConsentRequesterMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class ConsentManagementControllerUnitTest {

    private static final Instant NOW = Instant.parse("2026-02-09T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final String AUTHORIZATION = "DPoP test-token";
    private static final String DPOP = "dpop-proof";
    private static final String INTERACTION_ID = "interaction-id";
    private static final String SCA = "urn:test:acr:sca";

    private static final JwtConsentRequesterMapper MAPPER = new JwtConsentRequesterMapper(
            new ResourceServerAccessProperties("consents", "sub", "azp", Set.of("consent-portal"), Set.of(SCA)));
    private static final Jwt TPP_JWT = jwt("CUST-1", "TPP-1", null);
    private static final ConsentRequester TPP = new ConsentRequester("CUST-1", "TPP-1", false, false);
    private static final Jwt PSU_JWT = jwt("CUST-2", "consent-portal", SCA);
    private static final ConsentRequester PSU = new ConsentRequester("CUST-2", "consent-portal", true, true);

    @Test
    void shouldCreateConsentAndReturnCreatedResponse() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);
        CreateConsentRequest request = new CreateConsentRequest(
                "CUST-1",
                "TPP-1",
                Set.of(" read_accounts ", "READ-BALANCES", " "),
                "PFM",
                NOW.plusSeconds(3600)
        );
        Consent created = sampleConsent("CUST-1", "TPP-1", Set.of("ReadAccounts", "ReadBalances"), NOW.plusSeconds(3600));
        Mockito.when(useCase.createConsent(Mockito.any(CreateConsentCommand.class), Mockito.eq(TPP))).thenReturn(created);

        ResponseEntity<ConsentResponse> response =
                controller.createConsent(TPP_JWT, AUTHORIZATION, DPOP, INTERACTION_ID, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getLocation()).hasToString("/open-finance/v1/consents/" + created.getConsentId());
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().consentId()).isEqualTo(created.getConsentId());

        ArgumentCaptor<CreateConsentCommand> commandCaptor = ArgumentCaptor.forClass(CreateConsentCommand.class);
        Mockito.verify(useCase).createConsent(commandCaptor.capture(), Mockito.eq(TPP));
        assertThat(commandCaptor.getValue().scopes()).containsExactlyInAnyOrder("READ_ACCOUNTS", "READ-BALANCES");
    }

    @Test
    void shouldReturnNotFoundWhenConsentDoesNotExist() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);
        Mockito.when(useCase.getConsent("CONSENT-MISSING", TPP)).thenReturn(Optional.empty());

        ResponseEntity<ConsentResponse> response =
                controller.getConsent(TPP_JWT, AUTHORIZATION, DPOP, INTERACTION_ID, "CONSENT-MISSING");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldReturnConsentListForCustomer() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);
        Consent consent = sampleConsent("CUST-2", "TPP-2", Set.of("ReadAccounts"), NOW.plusSeconds(3600));
        Mockito.when(useCase.listConsentsByCustomer("CUST-2", PSU)).thenReturn(List.of(consent));

        ResponseEntity<List<ConsentResponse>> response =
                controller.listConsentsByCustomer(PSU_JWT, AUTHORIZATION, DPOP, INTERACTION_ID, "CUST-2");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(1);
        assertThat(response.getBody().get(0).customerId()).isEqualTo("CUST-2");
    }

    @Test
    void shouldListThePrincipalsOwnConsentsWhenCustomerIdIsOmitted() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);
        Consent consent = sampleConsent("CUST-2", "TPP-2", Set.of("ReadAccounts"), NOW.plusSeconds(3600));
        Mockito.when(useCase.listConsentsByCustomer("CUST-2", PSU)).thenReturn(List.of(consent));

        ResponseEntity<List<ConsentResponse>> response =
                controller.listConsentsByCustomer(PSU_JWT, AUTHORIZATION, DPOP, INTERACTION_ID, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(1);
        Mockito.verify(useCase).listConsentsByCustomer("CUST-2", PSU);
    }

    @Test
    void shouldAuthorizeConsentWhenFound() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);
        Consent consent = sampleConsent("CUST-3", "TPP-3", Set.of("ReadAccounts"), NOW.plusSeconds(3600));
        consent.authorize(NOW.plusSeconds(10));
        Mockito.when(useCase.authorizeConsent(consent.getConsentId(), PSU)).thenReturn(Optional.of(consent));

        ResponseEntity<ConsentResponse> response = controller.authorizeConsent(
                PSU_JWT,
                AUTHORIZATION,
                DPOP,
                INTERACTION_ID,
                consent.getConsentId()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status().name()).isEqualTo("AUTHORIZED");
    }

    @Test
    void shouldReturnNotFoundWhenAuthorizingMissingConsent() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);
        Mockito.when(useCase.authorizeConsent("CONSENT-MISSING", PSU)).thenReturn(Optional.empty());

        ResponseEntity<ConsentResponse> response =
                controller.authorizeConsent(PSU_JWT, AUTHORIZATION, DPOP, INTERACTION_ID, "CONSENT-MISSING");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldRevokeConsentWhenFound() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);
        Consent consent = sampleConsent("CUST-4", "TPP-4", Set.of("ReadAccounts"), NOW.plusSeconds(3600));
        consent.revoke("Customer request", NOW.plusSeconds(20));
        Mockito.when(useCase.revokeConsent(consent.getConsentId(), "Customer request", PSU))
                .thenReturn(Optional.of(consent));

        ResponseEntity<ConsentResponse> response = controller.revokeConsent(
                PSU_JWT,
                AUTHORIZATION,
                DPOP,
                INTERACTION_ID,
                consent.getConsentId(),
                new RevokeConsentRequest("Customer request")
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status().name()).isEqualTo("REVOKED");
    }

    @Test
    void shouldReturnNotFoundWhenRevokingMissingConsent() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);
        Mockito.when(useCase.revokeConsent("CONSENT-MISSING", "reason", TPP)).thenReturn(Optional.empty());

        ResponseEntity<ConsentResponse> response = controller.revokeConsent(
                TPP_JWT,
                AUTHORIZATION,
                DPOP,
                INTERACTION_ID,
                "CONSENT-MISSING",
                new RevokeConsentRequest("reason")
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldRejectAuthorizationHeaderThatIsNotDpop() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);
        CreateConsentRequest request = new CreateConsentRequest(
                "CUST-5",
                "TPP-5",
                Set.of("ReadAccounts"),
                "PFM",
                NOW.plusSeconds(3600)
        );

        assertThatThrownBy(() -> controller.createConsent(TPP_JWT, "Bearer token", DPOP, INTERACTION_ID, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DPoP token type");
    }

    @Test
    void shouldRejectBlankDpopHeader() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);

        assertThatThrownBy(() -> controller.getConsent(TPP_JWT, AUTHORIZATION, " ", INTERACTION_ID, "CONSENT-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DPoP header is required");
    }

    @Test
    void shouldRejectBlankInteractionIdHeader() {
        ConsentManagementUseCase useCase = Mockito.mock(ConsentManagementUseCase.class);
        ConsentManagementController controller = new ConsentManagementController(useCase, MAPPER, CLOCK);

        assertThatThrownBy(() -> controller.listConsentsByCustomer(PSU_JWT, AUTHORIZATION, DPOP, "", "CUST-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("X-FAPI-Interaction-ID header is required");
    }

    private static Consent sampleConsent(String customerId, String participantId, Set<String> scopes, Instant expiresAt) {
        return Consent.create(
                new CreateConsentCommand(customerId, participantId, scopes, "PFM", expiresAt),
                new ConsentRequester(null, participantId, false, false),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private static Jwt jwt(String subject, String authorizedParty, String acr) {
        Jwt.Builder builder = Jwt.withTokenValue("t")
                .header("alg", "PS256")
                .claim("sub", subject)
                .claim("azp", authorizedParty);
        if (acr != null) {
            builder.claim("acr", acr);
        }
        return builder.build();
    }
}
