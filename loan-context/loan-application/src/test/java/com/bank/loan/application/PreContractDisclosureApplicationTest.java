package com.bank.loan.application;

import com.bank.loan.application.dto.GeneratePreContractDisclosureRequest;
import com.bank.loan.application.dto.PreContractDisclosureResponse;
import com.bank.loan.domain.ConsumerCreditComplianceCalculator;
import com.bank.loan.domain.LoanCompliancePurpose;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.PreContractDisclosureGeneratedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@DisplayName("LN-18 Pre-Contract Compliance Disclosure Application Tests")
class PreContractDisclosureApplicationTest {

    @Mock
    private LoanRepository loanRepository;

    @Mock
    private CustomerCreditService customerCreditService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private Instant fixedInstant;
    private LoanManagementService loanService;

    @BeforeEach
    void setUp() {
        fixedInstant = Instant.parse("2026-12-12T08:00:00Z");
        Clock fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC);
        loanService = new LoanManagementService(
            loanRepository,
            customerCreditService,
            new ConsumerCreditComplianceCalculator(),
            eventPublisher,
            fixedClock
        );
    }

    @Test
    @DisplayName("should calculate BSMV/KKDF/APR disclosure, emit event with deterministic timestamp, and avoid repo writes")
    void shouldGeneratePreContractDisclosureAndEmitEvent() {
        GeneratePreContractDisclosureRequest request = new GeneratePreContractDisclosureRequest(
            "  CUST-TR-APP1  ",
            LoanCompliancePurpose.CONSUMER_CASH,
            new BigDecimal("100000.00"),
            "TRY",
            new BigDecimal("24.0000"),
            12,
            new BigDecimal("500.00")
        );

        PreContractDisclosureResponse response = loanService.generatePreContractDisclosure(request);

        assertThat(response.disclosureId()).startsWith("DISC-");
        assertThat(response.customerId()).isEqualTo("CUST-TR-APP1");
        assertThat(response.purpose()).isEqualTo("CONSUMER_CASH");
        assertThat(response.currency()).isEqualTo("TRY");
        assertThat(response.bsmvRate()).isEqualByComparingTo("0.1500");
        assertThat(response.kkdfRate()).isEqualByComparingTo("0.1500");
        assertThat(response.monthlyInstallmentWithTaxes()).isEqualByComparingTo("9807.83");
        assertThat(response.effectiveAnnualApr().scale()).isGreaterThanOrEqualTo(4);
        assertThat(response.effectiveAnnualApr()).isBetween(new BigDecimal("37.0000"), new BigDecimal("38.0000"));
        assertThat(response.totalBsmvAmount()).isEqualByComparingTo(response.totalKkdfAmount().add(new BigDecimal("75.00")));
        assertThat(response.totalCostOfCredit()).isEqualByComparingTo(
            response.totalRepayableAmount()
                .subtract(response.principalAmount())
                .add(response.allocationFee())
                .add(new BigDecimal("75.00"))
        );
        assertThat(response.mandatoryCoolingOffDays()).isEqualTo(14);
        assertThat(response.issuedDate()).isEqualTo(LocalDate.of(2026, 12, 12));
        assertThat(response.withdrawalDeadline()).isNull();
        assertThat(response.regulationReference()).isEqualTo("TKHK-6502-V1");
        assertThat(response.generatedAt()).isEqualTo(fixedInstant);

        GeneratePreContractDisclosureRequest signedRequest = new GeneratePreContractDisclosureRequest(
            "CUST-TR-APP1",
            LoanCompliancePurpose.CONSUMER_CASH,
            new BigDecimal("100000.00"),
            "TRY",
            new BigDecimal("24.0000"),
            12,
            new BigDecimal("500.00"),
            LocalDate.of(2026, 12, 15)
        );
        PreContractDisclosureResponse signedResponse = loanService.generatePreContractDisclosure(signedRequest);
        assertThat(signedResponse.withdrawalDeadline()).isEqualTo(LocalDate.of(2026, 12, 29));

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, org.mockito.Mockito.times(2)).publishEvent(captor.capture());
        assertThat(captor.getAllValues().get(0)).isInstanceOf(PreContractDisclosureGeneratedEvent.class);
        PreContractDisclosureGeneratedEvent event = (PreContractDisclosureGeneratedEvent) captor.getAllValues().get(0);
        assertThat(event.getDisclosureId()).isEqualTo(response.disclosureId());
        assertThat(event.getOccurredOn()).isEqualTo(fixedInstant);
        assertThat(event.getTotalTaxAmount().getAmount())
            .isEqualByComparingTo(response.totalBsmvAmount().add(response.totalKkdfAmount()));

        verifyNoInteractions(loanRepository);
        verifyNoInteractions(customerCreditService);
    }

    @Test
    @DisplayName("should reject null request or unsupported ISO currency code and support 2-arg compatibility constructor")
    void shouldValidateInputsAndSupportLegacyConstructor() {
        assertThatThrownBy(() -> loanService.generatePreContractDisclosure(null))
            .isInstanceOf(NullPointerException.class)
            .hasMessageContaining("request cannot be null");

        GeneratePreContractDisclosureRequest invalidCurrency = new GeneratePreContractDisclosureRequest(
            "CUST-TR-BADCUR",
            LoanCompliancePurpose.CONSUMER_CASH,
            new BigDecimal("50000.00"),
            "ZZZ",
            new BigDecimal("18.0000"),
            12,
            BigDecimal.ZERO
        );
        assertThatThrownBy(() -> loanService.generatePreContractDisclosure(invalidCurrency))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("ISO-4217");
        verifyNoInteractions(eventPublisher);

        LoanManagementService legacyService = new LoanManagementService(loanRepository, customerCreditService);
        PreContractDisclosureResponse housingResp = legacyService.generatePreContractDisclosure(
            new GeneratePreContractDisclosureRequest(
                "CUST-TR-HSG",
                LoanCompliancePurpose.HOUSING,
                new BigDecimal("200000.00"),
                "TRY",
                new BigDecimal("18.0000"),
                24,
                BigDecimal.ZERO
            )
        );
        assertThat(housingResp.monthlyInstallmentWithTaxes()).isEqualByComparingTo("9984.82");
        assertThat(housingResp.totalBsmvAmount()).isEqualByComparingTo("0.00");
    }
}
