package com.bank.parity.oracle;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OracleSecurityConfigurationTest {

    private static Jwt jwt(Map<String, Object> claims) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "RS256")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
        claims.forEach(builder::claim);
        return builder.build();
    }

    @Test
    void customerIdClaimNamesTheEndUserWhenPresent() {
        // Keycloak's sub is a UUID; the platform contract names the end user by customer_id
        AbstractAuthenticationToken auth = OracleSecurityConfiguration.authenticationConverter().convert(jwt(Map.of(
                "sub", "7f1c2a4e-0000-4000-8000-000000000001", "customer_id", "CUST-12345678",
                "realm_access", Map.of("roles", List.of("customer")))));

        assertThat(auth.getName()).isEqualTo("CUST-12345678");
        assertThat(auth.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_CUSTOMER");
    }

    @Test
    void subNamesThePrincipalWithoutCustomerId() {
        AbstractAuthenticationToken auth = OracleSecurityConfiguration.authenticationConverter().convert(jwt(Map.of(
                "sub", "banker-1", "realm_access", Map.of("roles", List.of("banker")))));

        assertThat(auth.getName()).isEqualTo("banker-1");
    }
}
