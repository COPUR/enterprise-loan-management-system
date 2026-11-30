package com.amanahfi.compliance.application;

import com.amanahfi.compliance.domain.check.CheckStatus;
import com.amanahfi.compliance.domain.check.CheckType;
import com.amanahfi.compliance.domain.check.ComplianceCheck;
import com.amanahfi.compliance.port.out.AmlProviderUnavailableException;
import com.amanahfi.compliance.port.out.ComplianceCheckRepository;
import com.amanahfi.compliance.port.out.ExternalAmlProvider;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ComplianceApplicationServiceTest {

    @Test
    void shouldPersistMandatoryReviewWhenAmlProviderIsUnavailable() {
        ComplianceCheckRepository repository = mock(ComplianceCheckRepository.class);
        ExternalAmlProvider provider = mock(ExternalAmlProvider.class);
        ComplianceCheck check = ComplianceCheck.createAmlCheck(
            "CUST-1", CheckType.CUSTOMER_ONBOARDING, "onboarding"
        );
        when(repository.findById(check.getCheckId())).thenReturn(Optional.of(check));
        when(provider.performScreening(any(), any()))
            .thenThrow(new AmlProviderUnavailableException("provider unavailable"));
        ComplianceApplicationService service = new ComplianceApplicationService(repository, provider);

        service.performAutomatedAmlScreening(check.getCheckId());

        assertThat(check.getStatus()).isEqualTo(CheckStatus.REQUIRES_REVIEW);
        assertThat(check.requiresManualReview()).isTrue();
        assertThat(check.getScreeningFailureReason()).isEqualTo("provider unavailable");
        verify(repository).save(check);
    }
}
