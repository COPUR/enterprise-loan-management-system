package com.amanahfi.cbdc.journeys.iam.unit;

import com.amanahfi.cbdc.journeys.domain.iam.CbdcAccessDecision;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcRole;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcRoleGrantRequest;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcSegregationOfDuties;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcSubject;
import com.amanahfi.cbdc.journeys.domain.iam.FourEyesRoleGrantPolicy;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests: segregation of duties and four-eyes approval of role grants. */
class CbdcSegregationOfDutiesUnitTest {

    private final FourEyesRoleGrantPolicy fourEyes = new FourEyesRoleGrantPolicy(Set.of("loa2", "loa3"));
    private final CbdcSubject adminA = new CbdcSubject("admin-a", Set.of(CbdcRole.CBDC_ADMIN), "loa3");
    private final CbdcSubject adminB = new CbdcSubject("admin-b", Set.of(CbdcRole.CBDC_ADMIN), "loa3");

    @Test
    void customerRoleNeverCombinesWithStaffRoles() {
        assertThat(CbdcSegregationOfDuties.violations(Set.of(CbdcRole.WALLET_OWNER))).isEmpty();
        assertThat(CbdcSegregationOfDuties.violations(Set.of(CbdcRole.CBDC_OPERATOR))).isEmpty();
        assertThat(CbdcSegregationOfDuties.violations(Set.of(CbdcRole.WALLET_OWNER, CbdcRole.CBDC_OPERATOR))).isNotEmpty();
        assertThat(CbdcSegregationOfDuties.violations(Set.of(CbdcRole.WALLET_OWNER, CbdcRole.CBDC_ADMIN))).isNotEmpty();
        assertThat(CbdcSegregationOfDuties.violations(Set.of(CbdcRole.WALLET_OWNER, CbdcRole.CBDC_AUDITOR))).isNotEmpty();
    }

    @Test
    void staffHoldAtMostOneDutyRole() {
        assertThat(CbdcSegregationOfDuties.violations(Set.of(CbdcRole.CBDC_OPERATOR, CbdcRole.CBDC_ADMIN))).hasSize(1);
        assertThat(CbdcSegregationOfDuties.violations(Set.of(CbdcRole.CBDC_AUDITOR, CbdcRole.CBDC_OPERATOR))).hasSize(1);
        assertThat(CbdcSegregationOfDuties.isCompliant(Set.of(CbdcRole.CBDC_AUDITOR, CbdcRole.CBDC_ADMIN))).isFalse();
        assertThat(CbdcSegregationOfDuties.isCompliant(Set.of())).isTrue();
        assertThat(CbdcSegregationOfDuties.isCompliant(null)).isTrue();
    }

    @Test
    void secondAdminWithMfaApprovesCompliantGrant() {
        var req = new CbdcRoleGrantRequest("rq-1", "admin-a", "user-op", CbdcRole.CBDC_OPERATOR, Set.of());
        assertThat(fourEyes.approve(req, adminB).allowed()).isTrue();
    }

    @Test
    void requesterCannotApproveOwnRequest() {
        var req = new CbdcRoleGrantRequest("rq-2", "admin-a", "user-op", CbdcRole.CBDC_OPERATOR, Set.of());
        assertThat(fourEyes.approve(req, adminA).code()).isEqualTo("four_eyes_same_person");
    }

    @Test
    void nobodyGrantsOrApprovesTheirOwnRole() {
        var self = new CbdcRoleGrantRequest("rq-3", "admin-a", "admin-a", CbdcRole.CBDC_OPERATOR, Set.of(CbdcRole.CBDC_ADMIN));
        assertThat(fourEyes.approve(self, adminB).code()).isEqualTo("self_grant_forbidden");
        var forApprover = new CbdcRoleGrantRequest("rq-4", "admin-a", "admin-b", CbdcRole.CBDC_AUDITOR, Set.of());
        assertThat(fourEyes.approve(forApprover, adminB).code()).isEqualTo("self_grant_forbidden");
    }

    @Test
    void approverMustBeAdminWithFreshMfa() {
        var req = new CbdcRoleGrantRequest("rq-5", "admin-a", "user-op", CbdcRole.CBDC_OPERATOR, Set.of());
        CbdcSubject operator = new CbdcSubject("op-x", Set.of(CbdcRole.CBDC_OPERATOR), "loa3");
        assertThat(fourEyes.approve(req, operator).code()).isEqualTo("approver_not_admin");
        CbdcSubject weakAdmin = new CbdcSubject("admin-c", Set.of(CbdcRole.CBDC_ADMIN), "loa1");
        assertThat(fourEyes.approve(req, weakAdmin).stepUpRequired()).isTrue();
    }

    @Test
    void grantThatWouldBreakSodIsRejected() {
        var req = new CbdcRoleGrantRequest("rq-6", "admin-a", "citizen-1", CbdcRole.CBDC_OPERATOR, Set.of(CbdcRole.WALLET_OWNER));
        CbdcAccessDecision d = fourEyes.approve(req, adminB);
        assertThat(d.code()).isEqualTo("sod_violation");
        assertThat(req.resultingRoles()).containsExactlyInAnyOrder(CbdcRole.WALLET_OWNER, CbdcRole.CBDC_OPERATOR);
    }

    @Test
    void grantRequestIsValidated() {
        assertThatThrownBy(() -> new CbdcRoleGrantRequest(" ", "a", "b", CbdcRole.CBDC_OPERATOR, Set.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcRoleGrantRequest("r", null, "b", CbdcRole.CBDC_OPERATOR, Set.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcRoleGrantRequest("r", "a", "", CbdcRole.CBDC_OPERATOR, Set.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcRoleGrantRequest("r", "a", "b", null, Set.of())).isInstanceOf(IllegalArgumentException.class);
        assertThat(new CbdcRoleGrantRequest("r", "a", "b", CbdcRole.CBDC_AUDITOR, null).resultingRoles()).containsExactly(CbdcRole.CBDC_AUDITOR);
        assertThatThrownBy(() -> fourEyes.approve(null, adminB)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FourEyesRoleGrantPolicy(Set.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FourEyesRoleGrantPolicy(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
