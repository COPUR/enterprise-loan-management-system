package com.amanahfi.cbdc.journeys.iam.unit;

import com.amanahfi.cbdc.journeys.domain.iam.CbdcAccessDecision;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcAccessPolicy;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcPermission;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcRole;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcSubject;
import com.amanahfi.cbdc.journeys.domain.iam.WalletOwnership;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigInteger;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests: owner-based, role-based and step-up rules of the local PDP. */
class CbdcAccessPolicyUnitTest {

    private static final BigInteger THRESHOLD = BigInteger.valueOf(100_000);
    private final CbdcAccessPolicy policy = new CbdcAccessPolicy(THRESHOLD, Set.of("loa2", "loa3"));
    private final Optional<WalletOwnership> aliceWallet = Optional.of(WalletOwnership.of("wal-a", "alice"));

    private static CbdcSubject subject(String sub, String acr, CbdcRole... roles) {
        return new CbdcSubject(sub, Set.of(roles), acr);
    }

    @Test
    void ownerCanReadOwnWallet() {
        assertThat(policy.decide(subject("alice", "loa1", CbdcRole.WALLET_OWNER), CbdcPermission.WALLET_READ, aliceWallet, null).allowed()).isTrue();
    }

    @Test
    void nonOwnerCannotReadSomeoneElsesWallet() {
        CbdcAccessDecision d = policy.decide(subject("bob", "loa1", CbdcRole.WALLET_OWNER), CbdcPermission.WALLET_READ, aliceWallet, null);
        assertThat(d.allowed()).isFalse();
        assertThat(d.httpStatus()).isEqualTo(403);
        assertThat(d.code()).isEqualTo("wallet_access_denied");
    }

    @Test
    void unknownWalletIsIndistinguishableFromForeignWallet() {
        CbdcAccessDecision d = policy.decide(subject("alice", "loa1", CbdcRole.WALLET_OWNER), CbdcPermission.WALLET_READ, Optional.empty(), null);
        assertThat(d.code()).isEqualTo("wallet_access_denied");
    }

    @Test
    void subjectWithoutAnyCbdcRoleIsDenied() {
        assertThat(policy.decide(subject("alice", "loa2"), CbdcPermission.WALLET_READ, aliceWallet, null).code()).isEqualTo("missing_role");
        assertThat(policy.decide(subject("alice", "loa2"), CbdcPermission.WALLET_TRANSFER, aliceWallet, BigInteger.ONE).code()).isEqualTo("missing_role");
    }

    @Test
    void auditorAndOperatorWithMfaHaveReadOnlyWalletVisibility() {
        assertThat(policy.decide(subject("aud", "loa2", CbdcRole.CBDC_AUDITOR), CbdcPermission.WALLET_READ, aliceWallet, null).allowed()).isTrue();
        assertThat(policy.decide(subject("op", "loa2", CbdcRole.CBDC_OPERATOR), CbdcPermission.WALLET_READ, aliceWallet, null).allowed()).isTrue();
        assertThat(policy.decide(subject("adm", "loa2", CbdcRole.CBDC_ADMIN), CbdcPermission.WALLET_READ, aliceWallet, null).code())
                .as("IAM admins manage access, not customer data").isEqualTo("missing_role");
    }

    @ParameterizedTest
    @EnumSource(value = CbdcRole.class, names = {"CBDC_OPERATOR", "CBDC_AUDITOR", "CBDC_ADMIN"})
    void everyPrivilegedRoleNeedsMfa(CbdcRole role) {
        CbdcAccessDecision d = policy.decide(subject("staff", "loa1", role), CbdcPermission.OUTBOX_READ, Optional.empty(), null);
        assertThat(d.httpStatus()).isEqualTo(401);
        assertThat(d.stepUpRequired()).isTrue();
        CbdcAccessDecision noAcr = policy.decide(subject("staff", null, role), CbdcPermission.WALLET_READ, aliceWallet, null);
        assertThat(noAcr.stepUpRequired()).isTrue();
    }

    @Test
    void onlyOperatorsMayReadTheOutbox() {
        assertThat(policy.decide(subject("op", "loa2", CbdcRole.CBDC_OPERATOR), CbdcPermission.OUTBOX_READ, Optional.empty(), null).allowed()).isTrue();
        assertThat(policy.decide(subject("alice", "loa3", CbdcRole.WALLET_OWNER), CbdcPermission.OUTBOX_READ, Optional.empty(), null).code()).isEqualTo("outbox_requires_operator");
        assertThat(policy.decide(subject("aud", "loa2", CbdcRole.CBDC_AUDITOR), CbdcPermission.OUTBOX_READ, Optional.empty(), null).code()).isEqualTo("outbox_requires_operator");
        assertThat(policy.decide(subject("adm", "loa2", CbdcRole.CBDC_ADMIN), CbdcPermission.OUTBOX_READ, Optional.empty(), null).code()).isEqualTo("outbox_requires_operator");
    }

    @Test
    void ownerCanTransferBelowThresholdWithoutStepUp() {
        assertThat(policy.decide(subject("alice", "loa1", CbdcRole.WALLET_OWNER), CbdcPermission.WALLET_TRANSFER, aliceWallet, THRESHOLD).allowed()).isTrue();
    }

    @Test
    void highValueTransferRequiresStepUp() {
        CbdcAccessDecision d = policy.decide(subject("alice", "loa1", CbdcRole.WALLET_OWNER), CbdcPermission.WALLET_TRANSFER, aliceWallet, THRESHOLD.add(BigInteger.ONE));
        assertThat(d.httpStatus()).isEqualTo(401);
        assertThat(d.code()).isEqualTo("insufficient_user_authentication");
        assertThat(policy.decide(subject("alice", "loa2", CbdcRole.WALLET_OWNER), CbdcPermission.WALLET_TRANSFER, aliceWallet, THRESHOLD.add(BigInteger.ONE)).allowed()).isTrue();
    }

    @Test
    void nonOwnerCannotMoveFundsEvenWithStepUp() {
        assertThat(policy.decide(subject("bob", "loa3", CbdcRole.WALLET_OWNER), CbdcPermission.WALLET_TRANSFER, aliceWallet, BigInteger.TEN).code()).isEqualTo("wallet_access_denied");
    }

    @ParameterizedTest
    @EnumSource(value = CbdcRole.class, names = {"CBDC_OPERATOR", "CBDC_AUDITOR", "CBDC_ADMIN"})
    void privilegedStaffCanNeverMoveFunds(CbdcRole role) {
        CbdcAccessDecision d = policy.decide(subject("alice", "loa3", role), CbdcPermission.WALLET_TRANSFER, aliceWallet, BigInteger.TEN);
        assertThat(d.httpStatus()).isEqualTo(403);
        assertThat(d.code()).isEqualTo("sod_staff_cannot_move_funds");
    }

    @Test
    void misprovisionedIdentityWithConflictingRolesFailsClosed() {
        CbdcAccessDecision d = policy.decide(subject("alice", "loa3", CbdcRole.WALLET_OWNER, CbdcRole.CBDC_OPERATOR), CbdcPermission.WALLET_READ, aliceWallet, null);
        assertThat(d.code()).isEqualTo("sod_violation");
    }

    @Test
    void transferAmountMustBePositive() {
        assertThat(policy.decide(subject("alice", "loa2", CbdcRole.WALLET_OWNER), CbdcPermission.WALLET_TRANSFER, aliceWallet, null).code()).isEqualTo("invalid_amount");
        assertThat(policy.decide(subject("alice", "loa2", CbdcRole.WALLET_OWNER), CbdcPermission.WALLET_TRANSFER, aliceWallet, BigInteger.ZERO).code()).isEqualTo("invalid_amount");
    }

    @Test
    void policyConfigurationIsValidated() {
        assertThatThrownBy(() -> new CbdcAccessPolicy(null, Set.of("loa2"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcAccessPolicy(BigInteger.valueOf(-1), Set.of("loa2"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcAccessPolicy(THRESHOLD, Set.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcAccessPolicy(THRESHOLD, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> policy.decide(null, CbdcPermission.WALLET_READ, aliceWallet, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> policy.decide(subject("a", "loa2", CbdcRole.WALLET_OWNER), null, aliceWallet, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(policy.stepUpThresholdMinor()).isEqualTo(THRESHOLD);
        assertThat(policy.stepUpAcrValues()).containsExactlyInAnyOrder("loa2", "loa3");
        assertThat(policy.decide(subject("alice", "loa1", CbdcRole.WALLET_OWNER), CbdcPermission.WALLET_READ, null, null).code()).isEqualTo("wallet_access_denied");
    }
}
