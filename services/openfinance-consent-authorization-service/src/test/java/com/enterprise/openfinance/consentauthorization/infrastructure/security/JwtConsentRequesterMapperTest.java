package com.enterprise.openfinance.consentauthorization.infrastructure.security;

import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.infrastructure.config.ResourceServerAccessProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class JwtConsentRequesterMapperTest {

    private static final String SCA = "urn:test:acr:sca";

    private final JwtConsentRequesterMapper mapper = new JwtConsentRequesterMapper(
            properties("sub", "azp", Set.of("consent-portal"), Set.of(SCA)));

    @Test
    void mapsFirstPartyPsuWithScaAcr() {
        ConsentRequester requester = mapper.toRequester(jwt("CUST-1", "consent-portal", SCA));

        assertThat(requester).isEqualTo(new ConsentRequester("CUST-1", "consent-portal", true, true));
    }

    @Test
    void mapsTppClientAsNotFirstPartyEvenWithScaAcr() {
        ConsentRequester requester = mapper.toRequester(jwt("CUST-1", "TPP-1", SCA));

        assertThat(requester.participantId()).isEqualTo("TPP-1");
        assertThat(requester.firstPartyChannel()).isFalse();
    }

    @Test
    void doesNotGrantScaForMissingOrOtherAcr() {
        assertThat(mapper.toRequester(jwt("CUST-1", "consent-portal", null)).strongCustomerAuthentication()).isFalse();
        assertThat(mapper.toRequester(jwt("CUST-1", "consent-portal", "urn:test:acr:basic"))
                .strongCustomerAuthentication()).isFalse();
    }

    @Test
    void readsConfiguredClaimNames() {
        JwtConsentRequesterMapper custom = new JwtConsentRequesterMapper(
                properties("customer_id", "client_id", Set.of("consent-portal"), Set.of(SCA)));
        Jwt jwt = Jwt.withTokenValue("t")
                .header("alg", "PS256")
                .claim("sub", "ignored-subject")
                .claim("azp", "ignored-azp")
                .claim("customer_id", "CUST-9")
                .claim("client_id", "consent-portal")
                .claim("acr", SCA)
                .build();

        assertThat(custom.toRequester(jwt)).isEqualTo(new ConsentRequester("CUST-9", "consent-portal", true, true));
    }

    @Test
    void emptyFirstPartyListMakesNoCallerFirstParty() {
        JwtConsentRequesterMapper noFirstParty = new JwtConsentRequesterMapper(
                properties("sub", "azp", Set.of(), Set.of(SCA)));

        assertThat(noFirstParty.toRequester(jwt("CUST-1", "consent-portal", SCA)).firstPartyChannel()).isFalse();
    }

    @Test
    void absentPrincipalHasNoIdentity() {
        ConsentRequester requester = mapper.toRequester(null);

        assertThat(requester).isEqualTo(new ConsentRequester(null, null, false, false));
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

    private static ResourceServerAccessProperties properties(String customerClaim, String participantClaim,
                                                             Set<String> firstPartyClients, Set<String> acr) {
        return new ResourceServerAccessProperties(
                "consents", customerClaim, participantClaim, firstPartyClients, acr, List.of("PS256", "ES256"));
    }
}
