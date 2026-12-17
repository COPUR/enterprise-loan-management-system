package com.bank.loan.infrastructure.web;

import com.bank.loan.application.LoanManagementService;
import com.bank.loan.application.dto.LoanResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanControllerRestructureTest {

    @Mock
    private LoanManagementService loanService;

    @InjectMocks
    private LoanController controller;

    @Test
    void restructureLoanShouldDelegateAndReturnOk() {
        LoanResponse expected = new LoanResponse(
            "LOAN-CTRL-RST-1",
            "CUST-CTRL-1",
            new BigDecimal("15000.00"),
            new BigDecimal("5.25"),
            24,
            "RESTRUCTURED",
            LocalDate.now(),
            LocalDate.now(),
            LocalDate.now(),
            LocalDate.now().plusMonths(24),
            new BigDecimal("15000.00"),
            new BigDecimal("660.00"),
            Instant.now(),
            Instant.now()
        );
        when(loanService.restructureLoan(
            "LOAN-CTRL-RST-1",
            new BigDecimal("5.25"),
            24,
            "Hardship schedule extension"
        )).thenReturn(expected);

        ResponseEntity<LoanResponse> response = controller.restructureLoan(
            "LOAN-CTRL-RST-1",
            new LoanController.RestructureLoanRequest(
                new BigDecimal("5.25"),
                24,
                "Hardship schedule extension"
            )
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo("RESTRUCTURED");
        assertThat(response.getBody().termInMonths()).isEqualTo(24);
    }

    @Test
    void restructureRequestShouldEnforceBeanValidationConstraints() {
        try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertThat(validator.validate(new LoanController.RestructureLoanRequest(null, 24, "Relief"))).isNotEmpty();
            assertThat(validator.validate(new LoanController.RestructureLoanRequest(new BigDecimal("-1.0"), 24, "Relief"))).isNotEmpty();
            assertThat(validator.validate(new LoanController.RestructureLoanRequest(new BigDecimal("5.25"), 3, "Relief"))).isNotEmpty();
            assertThat(validator.validate(new LoanController.RestructureLoanRequest(new BigDecimal("5.25"), 61, "Relief"))).isNotEmpty();
            assertThat(validator.validate(new LoanController.RestructureLoanRequest(new BigDecimal("5.25"), 24, " "))).isNotEmpty();
            assertThat(validator.validate(new LoanController.RestructureLoanRequest(new BigDecimal("5.25"), 24, "Relief"))).isEmpty();
        }
    }
}
