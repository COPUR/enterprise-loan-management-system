package com.amanahfi.cbdc.journeys.iam.unit;

import com.amanahfi.cbdc.journeys.domain.iam.CbdcAccessDecision;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcPermission;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcRole;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcSubject;
import com.amanahfi.cbdc.journeys.domain.iam.WalletOwnership;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests: IAM value objects and their invariants (ADR-019). */
class CbdcIamDomainUnitTest {

    @Test
    void rolesMapOneToOneToKeycloakRoleNames() {
        assertThat(CbdcRole.fromClaim("wallet-owner")).contains(CbdcRole.WALLET_OWNER);
        assertThat(CbdcRole.fromClaim("cbdc-operator")).contains(CbdcRole.CBDC_OPERATOR);
        assertThat(CbdcRole.fromClaim("cbdc-auditor")).contains(CbdcRole.CBDC_AUDITOR);
        assertThat(CbdcRole.fromClaim("cbdc-admin")).contains(CbdcRole.CBDC_ADMIN);
        assertThat(CbdcRole.fromClaim(" CBDC-OPERATOR ")).as("case-sensitive, no trimming tricks").isEmpty();
        assertThat(CbdcRole.fromClaim("offline_access")).isEmpty();
        assertThat(CbdcRole.fromClaim(null)).isEmpty();
        assertThat(CbdcRole.WALLET_OWNER.authority()).isEqualTo("ROLE_wallet-owner");
        assertThat(CbdcRole.WALLET_OWNER.privileged()).isFalse();
        assertThat(CbdcRole.CBDC_OPERATOR.privileged()).isTrue();
        assertThat(CbdcRole.CBDC_AUDITOR.privileged()).isTrue();
        assertThat(CbdcRole.CBDC_ADMIN.privileged()).isTrue();
    }

    @Test
    void permissionsExposeKeycloakAuthorizationScopes() {
        assertThat(CbdcPermission.WALLET_READ.scope()).isEqualTo("wallet:read");
        assertThat(CbdcPermission.WALLET_TRANSFER.scope()).isEqualTo("wallet:transfer");
        assertThat(CbdcPermission.OUTBOX_READ.scope()).isEqualTo("outbox:read");
    }

    @Test
    void walletOwnershipIsAnImmutableSingleOwnerValueObject() {
        WalletOwnership a = WalletOwnership.of("wal-1", "sub-alice");
        WalletOwnership same = WalletOwnership.of("wal-1", "sub-alice");
        assertThat(a).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(a).isNotEqualTo(WalletOwnership.of("wal-1", "sub-bob"));
        assertThat(a).isNotEqualTo(WalletOwnership.of("wal-2", "sub-alice"));
        assertThat(a).isNotEqualTo("wal-1");
        assertThat(a.walletId()).isEqualTo("wal-1");
        assertThat(a.ownerSubject()).isEqualTo("sub-alice");
        assertThat(a.isOwnedBy("sub-alice")).isTrue();
        assertThat(a.isOwnedBy("sub-bob")).isFalse();
        assertThat(a.isOwnedBy(null)).isFalse();
        assertThat(a.isOwnedBy("SUB-ALICE")).as("subject match is exact").isFalse();
        assertThat(a.toString()).as("owner subject is PII-minimised in logs").doesNotContain("sub-alice").contains("wal-1");
        // there is deliberately no API to add a second owner or share the wallet
        assertThat(WalletOwnership.class.getDeclaredFields()).allMatch(f -> java.lang.reflect.Modifier.isFinal(f.getModifiers()));
        assertThat(java.lang.reflect.Modifier.isFinal(WalletOwnership.class.getModifiers())).isTrue();
    }

    @Test
    void walletOwnershipRejectsBlankOrAmbiguousInput() {
        assertThatThrownBy(() -> WalletOwnership.of(null, "s")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WalletOwnership.of(" ", "s")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WalletOwnership.of("w", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WalletOwnership.of("w", "")).isInstanceOf(IllegalArgumentException.class);
        assertThat(WalletOwnership.fromOwnerCandidates("w", Set.of("only"))).contains(WalletOwnership.of("w", "only"));
        assertThat(WalletOwnership.fromOwnerCandidates("w", Set.of())).as("unknown wallet").isEmpty();
        assertThat(WalletOwnership.fromOwnerCandidates("w", Set.of("a", "b"))).as("shared wallet fails closed").isEmpty();
        assertThat(WalletOwnership.fromOwnerCandidates("w", null)).isEmpty();
    }

    @Test
    void subjectIsDefensivelyCopiedAndValidated() {
        Set<CbdcRole> roles = new HashSet<>(Set.of(CbdcRole.WALLET_OWNER));
        CbdcSubject s = new CbdcSubject("sub-1", roles, "loa2");
        roles.add(CbdcRole.CBDC_ADMIN);
        assertThat(s.roles()).containsExactly(CbdcRole.WALLET_OWNER);
        assertThat(s.hasRole(CbdcRole.WALLET_OWNER)).isTrue();
        assertThat(s.hasRole(CbdcRole.CBDC_ADMIN)).isFalse();
        assertThat(s.isPrivileged()).isFalse();
        assertThat(s.hasAcrIn(Set.of("loa2", "loa3"))).isTrue();
        assertThat(new CbdcSubject("sub-1", null, null).roles()).isEmpty();
        assertThat(new CbdcSubject("sub-1", Set.of(), null).hasAcrIn(Set.of("loa2"))).isFalse();
        assertThat(new CbdcSubject("sub-1", Set.of(CbdcRole.CBDC_AUDITOR), "1").isPrivileged()).isTrue();
        assertThatThrownBy(() -> new CbdcSubject(" ", Set.of(), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcSubject(null, Set.of(), null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void accessDecisionFactoriesCarryStatusAndCode() {
        assertThat(CbdcAccessDecision.allow().allowed()).isTrue();
        CbdcAccessDecision d = CbdcAccessDecision.deny("wallet_access_denied", "no");
        assertThat(d.allowed()).isFalse();
        assertThat(d.httpStatus()).isEqualTo(403);
        assertThat(d.code()).isEqualTo("wallet_access_denied");
        CbdcAccessDecision su = CbdcAccessDecision.stepUp("mfa");
        assertThat(su.httpStatus()).isEqualTo(401);
        assertThat(su.code()).isEqualTo("insufficient_user_authentication");
        assertThat(su.stepUpRequired()).isTrue();
        assertThat(d.stepUpRequired()).isFalse();
        assertThat(Optional.of(d).map(CbdcAccessDecision::reason)).contains("no");
    }
}
