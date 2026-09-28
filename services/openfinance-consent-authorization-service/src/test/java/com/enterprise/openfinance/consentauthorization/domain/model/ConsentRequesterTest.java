package com.enterprise.openfinance.consentauthorization.domain.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class ConsentRequesterTest {

    @Test
    void matchesCustomerAndParticipantExactlyAndNullSafely() {
        ConsentRequester requester = new ConsentRequester("CUST-1", "TPP-1", false, false);

        assertThat(requester.isCustomer("CUST-1")).isTrue();
        assertThat(requester.isCustomer("cust-1")).isFalse();
        assertThat(requester.isCustomer(null)).isFalse();
        assertThat(requester.isParticipant("TPP-1")).isTrue();
        assertThat(requester.isParticipant("TPP-2")).isFalse();
        assertThat(requester.isParticipant(null)).isFalse();
    }

    @Test
    void treatsMissingOrBlankIdentityAsNoIdentity() {
        ConsentRequester anonymous = new ConsentRequester(" ", null, true, true);

        assertThat(anonymous.customerId()).isNull();
        assertThat(anonymous.isCustomer(" ")).isFalse();
        assertThat(anonymous.isCustomer(null)).isFalse();
        assertThat(anonymous.isParticipant(null)).isFalse();
        assertThat(anonymous.canListConsentsOf(null)).isFalse();
    }

    @Test
    void onlyTheFirstPartyCustomerCanListTheirConsents() {
        assertThat(new ConsentRequester("CUST-1", "portal", true, false).canListConsentsOf("CUST-1")).isTrue();
        assertThat(new ConsentRequester("CUST-1", "portal", true, false).canListConsentsOf("CUST-2")).isFalse();
        assertThat(new ConsentRequester("CUST-1", "TPP-1", false, true).canListConsentsOf("CUST-1")).isFalse();
    }
}
