package com.amanahfi.onboarding.domain.customer;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CustomerOnboardingTest {

    @Test
    void shouldOnboardIndividualAndBusinessCustomersThroughKycAndSuspendLifecycle() {
        Customer individual = Customer.create(
                "784-1990-1234567-1",
                "Amina Al Mansoori",
                "Amina@Example.com ",
                "+971501234567",
                LocalDate.of(1990, 5, 10),
                CustomerType.INDIVIDUAL
        ).withIslamicBankingPreference(true);

        KycDocument passport = new KycDocument(DocumentType.PASSPORT, "passport.pdf", "YmFzZTY0");
        individual.submitKycDocuments(passport);
        passport.approve();
        assertThat(passport.getStatus()).isEqualTo(DocumentStatus.APPROVED);
        assertThat(individual.getKycDocuments()).hasSize(1);
        assertThat(individual.requiresShariaSupervisoryBoardApproval()).isTrue();
        assertThat(individual.isKycCompleted()).isFalse();
        assertThat(individual.canAccessIslamicProducts()).isFalse();

        individual.approveKyc("KYC-OFF-1", "Verified via UAE PASS");
        assertThat(individual.isKycCompleted()).isTrue();
        assertThat(individual.canAccessIslamicProducts()).isTrue();
        assertThat(individual.canAccessConventionalProducts()).isFalse();
        assertThat(individual.getAgeInYears()).isGreaterThanOrEqualTo(30);

        individual.suspend("SANCTIONS_REVIEW");
        assertThat(individual.getStatus()).isEqualTo(CustomerStatus.SUSPENDED);
        assertThatThrownBy(() -> individual.suspend("AGAIN")).isInstanceOf(IllegalStateException.class);
        individual.reactivate("CLEARED");
        assertThat(individual.getStatus()).isEqualTo(CustomerStatus.ACTIVE);

        individual.updatePreferences(false, NotificationPreference.SMS, "Arabic");
        assertThat(individual.canAccessConventionalProducts()).isTrue();
        assertThat(individual.getPreferredLanguage()).isEqualTo("Arabic");

        Customer corp = Customer.createBusiness(
                "784-1988-7654321-2",
                "Al Noor Trading LLC",
                "corp@alnoor.ae",
                "+971551234567",
                "CN-998877",
                LocalDate.of(2002, 1, 15)
        );
        assertThat(corp.getBusinessDetails().getTradeLicenseNumber()).isEqualTo("CN-998877");
        corp.rejectKyc("KYC-OFF-2", "Blurry trade license");
        assertThat(corp.getStatus()).isEqualTo(CustomerStatus.KYC_REJECTED);
        KycDocument tradeLicense = new KycDocument(DocumentType.TRADE_LICENSE, "tl.pdf", "YmFzZTY0");
        tradeLicense.reject("Expired");
        assertThat(tradeLicense.getStatus()).isEqualTo(DocumentStatus.REJECTED);
        corp.submitKycDocuments(tradeLicense);
        corp.clearDomainEvents();
        assertThat(corp.getDomainEvents()).isEmpty();
    }

    @Test
    void shouldEnforceEmiratesIdMobileEmailAndAgeValidation() {
        assertThatThrownBy(() -> Customer.create(
                "999-1990-1234567-1", "Test", "a@b.com", "+971501234567",
                LocalDate.of(1990, 1, 1), CustomerType.INDIVIDUAL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Customer.create(
                "784-2099-1234567-1", "Test", "a@b.com", "+971501234567",
                LocalDate.of(1990, 1, 1), CustomerType.INDIVIDUAL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Customer.create(
                "784-1990-1234567-1", "Test", "bad-email", "+971501234567",
                LocalDate.of(1990, 1, 1), CustomerType.INDIVIDUAL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Customer.create(
                "784-1990-1234567-1", "Test", "a@b.com", "+1234567890",
                LocalDate.of(1990, 1, 1), CustomerType.INDIVIDUAL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Customer.create(
                "784-2015-1234567-1", "Test", "a@b.com", "+971501234567",
                LocalDate.now().minusYears(16), CustomerType.INDIVIDUAL))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
