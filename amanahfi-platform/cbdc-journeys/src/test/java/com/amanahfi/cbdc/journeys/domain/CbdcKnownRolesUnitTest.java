package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcRoles;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ELMS #160 CodeQL java/user-controlled-bypass (alerts 9, 10): token role claims must never be
 * copied verbatim into Spring authorities. Only the two known roles map to fixed authority
 * constants; every other claim value is dropped, and role checks live on the principal itself.
 */
class CbdcKnownRolesUnitTest {

    @Test
    void onlyKnownRolesMapToTheirFixedAuthority() {
        assertThat(CbdcRoles.grantedAuthorityFor("wallet-owner")).contains("ROLE_wallet-owner");
        assertThat(CbdcRoles.grantedAuthorityFor("cbdc-operator")).contains("ROLE_cbdc-operator");
        for (String unknown : new String[]{"offline_access", "super-admin", "ADMIN", "wallet-owner ", "Wallet-Owner", "", "  ", null}) {
            assertThat(CbdcRoles.grantedAuthorityFor(unknown)).as("claim role <%s>", unknown).isEqualTo(Optional.empty());
        }
    }

    @Test
    void authoritiesForDropsUnknownRolesAndKeepsOrderStable() {
        Set<String> claimRoles = new LinkedHashSet<>(List.of("offline_access", "cbdc-operator", "super-admin", "wallet-owner"));
        assertThat(CbdcRoles.grantedAuthoritiesFor(claimRoles))
                .containsExactly("ROLE_cbdc-operator", "ROLE_wallet-owner");
        assertThat(CbdcRoles.grantedAuthoritiesFor(Set.of())).isEmpty();
        assertThat(CbdcRoles.grantedAuthoritiesFor(null)).isEmpty();
    }

    @Test
    void principalAnswersRoleQuestionsWithoutNullableCallerChecks() {
        List<GrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("SCOPE_cbdc:wallet.read"), new SimpleGrantedAuthority("ROLE_cbdc-operator"));
        VerifiedPrincipal operator = new VerifiedPrincipal("op-1", "jkt", Set.of("cbdc:wallet.read"), authorities);
        VerifiedPrincipal plain = new VerifiedPrincipal("u-1", "jkt", Set.of(), List.of());

        assertThat(operator.hasRole(CbdcRoles.CBDC_OPERATOR)).isTrue();
        assertThat(operator.hasRole(CbdcRoles.WALLET_OWNER)).isFalse();
        assertThat(plain.hasRole(CbdcRoles.CBDC_OPERATOR)).isFalse();
        assertThat(operator.hasRole("cbdc-operator-extra")).isFalse();
    }
}
