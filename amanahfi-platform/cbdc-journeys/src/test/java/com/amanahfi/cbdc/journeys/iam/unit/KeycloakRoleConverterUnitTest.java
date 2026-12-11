package com.amanahfi.cbdc.journeys.iam.unit;

import com.amanahfi.cbdc.journeys.domain.iam.CbdcRole;
import com.amanahfi.cbdc.journeys.infrastructure.security.iam.KeycloakRoleConverter;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests: Keycloak realm_access / resource_access claims to CBDC roles. */
class KeycloakRoleConverterUnitTest {

    private final KeycloakRoleConverter converter = new KeycloakRoleConverter("cbdc-wallet-api");

    @Test
    void readsRealmRoles() {
        Map<String, Object> claims = Map.of("realm_access", Map.of("roles", List.of("wallet-owner", "offline_access", "default-roles-cbdc")));
        assertThat(converter.roles(claims)).containsExactly(CbdcRole.WALLET_OWNER);
        assertThat(converter.roleNames(claims)).containsExactly("wallet-owner");
    }

    @Test
    void readsClientRolesOnlyForTheResourceServerClient() {
        Map<String, Object> claims = Map.of("resource_access", Map.of(
                "cbdc-wallet-api", Map.of("roles", List.of("cbdc-operator")),
                "some-other-client", Map.of("roles", List.of("cbdc-admin"))));
        assertThat(converter.roles(claims)).containsExactly(CbdcRole.CBDC_OPERATOR);
    }

    @Test
    void mergesRealmAndClientRolesIntoSpringAuthorities() {
        Map<String, Object> claims = Map.of(
                "realm_access", Map.of("roles", List.of("cbdc-auditor")),
                "resource_access", Map.of("cbdc-wallet-api", Map.of("roles", List.of("cbdc-auditor", "cbdc-operator"))));
        assertThat(converter.authorities(claims)).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_cbdc-auditor", "ROLE_cbdc-operator");
    }

    @Test
    void malformedOrMissingClaimsYieldNoRoles() {
        assertThat(converter.roles(Map.of())).isEmpty();
        assertThat(converter.roles(null)).isEmpty();
        assertThat(converter.roles(Map.of("realm_access", "wallet-owner"))).isEmpty();
        assertThat(converter.roles(Map.of("realm_access", Map.of("roles", "wallet-owner")))).isEmpty();
        assertThat(converter.roles(Map.of("realm_access", Map.of("roles", List.of(42, "wallet-owner"))))).containsExactly(CbdcRole.WALLET_OWNER);
        assertThat(converter.roles(Map.of("resource_access", List.of("x")))).isEmpty();
        assertThat(converter.roles(Map.of("resource_access", Map.of("cbdc-wallet-api", "x")))).isEmpty();
    }

    @Test
    void resourceClientIdIsRequired() {
        assertThatThrownBy(() -> new KeycloakRoleConverter(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new KeycloakRoleConverter(null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(converter.resourceClientId()).isEqualTo("cbdc-wallet-api");
    }
}
