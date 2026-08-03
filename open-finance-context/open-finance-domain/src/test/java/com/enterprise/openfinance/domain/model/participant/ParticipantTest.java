package com.enterprise.openfinance.domain.model.participant;

import com.enterprise.openfinance.domain.event.ParticipantDeactivatedEvent;
import com.enterprise.openfinance.domain.event.ParticipantOnboardedEvent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParticipantTest {

    private static final ParticipantId ID = ParticipantId.of("BANK-AE-001");

    @Test
    void shouldOnboardAndActivateParticipantOnlyWithAnActiveCertificate() {
        Participant participant = participant(ParticipantRole.DATA_HOLDER, CBUAERegistrationStatus.ACTIVE);
        ParticipantCertificate active = certificate("CERT-ACTIVE", true);
        ParticipantCertificate inactive = certificate("CERT-INACTIVE", false);

        assertThat(participant.getDomainEvents()).hasOnlyElementsOfType(ParticipantOnboardedEvent.class);
        assertThat(participant.isActive()).isFalse();

        participant.addCertificate(active);
        participant.addCertificate(inactive);

        assertThat(participant.hasCertificate(active)).isTrue();
        assertThat(participant.getActiveCertificates()).containsExactly(active);
        assertThat(participant.hasActiveCertificates()).isTrue();
        assertThat(participant.isActive()).isTrue();
        assertThat(participant.canShareData()).isTrue();
        assertThat(participant.canReceiveData()).isFalse();
        assertThat(participant.canInitiatePayments()).isFalse();
        assertThat(participant.getLicenseNumber()).isEqualTo("LIC-AE-001");
        assertThat(participant.isRegistrationExpiringSoon(30)).isFalse();

        participant.removeCertificate(active);
        assertThat(participant.hasActiveCertificates()).isFalse();
    }

    @Test
    void shouldApplyCapabilitiesAccordingToParticipantRole() {
        Participant recipient = activeParticipant(ParticipantRole.DATA_RECIPIENT);
        Participant initiator = activeParticipant(ParticipantRole.PAYMENT_INITIATOR);

        assertThat(recipient.canReceiveData()).isTrue();
        assertThat(recipient.canShareData()).isFalse();
        assertThat(recipient.canInitiatePayments()).isFalse();
        assertThat(initiator.canInitiatePayments()).isTrue();
        assertThat(initiator.canShareData()).isFalse();
        assertThat(initiator.canReceiveData()).isFalse();
    }

    @Test
    void shouldSuspendAndReactivateParticipantWithAuditEvents() {
        Participant participant = activeParticipant(ParticipantRole.DATA_HOLDER);
        participant.clearDomainEvents();

        participant.deactivate("Regulatory review");

        assertThat(participant.getRegistration().getStatus()).isEqualTo(CBUAERegistrationStatus.SUSPENDED);
        assertThat(participant.isActive()).isFalse();
        assertThat(participant.getDomainEvents()).hasOnlyElementsOfType(ParticipantDeactivatedEvent.class);

        participant.reactivate();
        assertThat(participant.getRegistration().getStatus()).isEqualTo(CBUAERegistrationStatus.ACTIVE);
    }

    @Test
    void shouldEnforceParticipantLifecycleInvariants() {
        CBUAERegistration registration = registration(CBUAERegistrationStatus.ACTIVE);

        assertThatThrownBy(() -> new Participant(null, "Bank", ParticipantRole.DATA_HOLDER, registration))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Participant(ID, " ", ParticipantRole.DATA_HOLDER, registration))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Participant(ID, "Bank", null, registration))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Participant(ID, "Bank", ParticipantRole.DATA_HOLDER, null))
                .isInstanceOf(IllegalArgumentException.class);

        Participant participant = participant(ParticipantRole.DATA_HOLDER, CBUAERegistrationStatus.REVOKED);
        assertThatThrownBy(() -> participant.addCertificate(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> participant.removeCertificate(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> participant.deactivate(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(participant::reactivate).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> participant.updateRegistration(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldUseIdentityForEqualityAndExposeDiagnosticState() {
        Participant first = participant(ParticipantRole.DATA_HOLDER, CBUAERegistrationStatus.ACTIVE);
        Participant sameId = participant(ParticipantRole.DATA_RECIPIENT, CBUAERegistrationStatus.SUSPENDED);
        Participant different = new Participant(
                ParticipantId.of("BANK-AE-002"), "Other Bank", ParticipantRole.DATA_HOLDER,
                registration(CBUAERegistrationStatus.ACTIVE));

        first.updateRegistration(registration(CBUAERegistrationStatus.SUSPENDED));

        assertThat(first).isEqualTo(first).isEqualTo(sameId).isNotEqualTo(different).isNotEqualTo(null);
        assertThat(first.hashCode()).isEqualTo(sameId.hashCode());
        assertThat(first.toString()).contains("BANK-AE-001", "SUSPENDED", "Bank");
    }

    private static Participant activeParticipant(ParticipantRole role) {
        Participant participant = participant(role, CBUAERegistrationStatus.ACTIVE);
        participant.addCertificate(certificate("CERT-" + role, true));
        return participant;
    }

    private static Participant participant(ParticipantRole role, CBUAERegistrationStatus status) {
        return new Participant(ID, "Bank", role, registration(status));
    }

    private static CBUAERegistration registration(CBUAERegistrationStatus status) {
        return CBUAERegistration.builder().licenseNumber("LIC-AE-001").status(status).build();
    }

    private static ParticipantCertificate certificate(String id, boolean active) {
        return ParticipantCertificate.builder().certificateId(id).active(active).build();
    }
}
