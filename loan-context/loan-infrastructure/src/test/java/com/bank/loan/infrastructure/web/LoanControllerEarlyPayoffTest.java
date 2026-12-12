package com.bank.loan.infrastructure.web;

import com.bank.loan.application.LoanManagementService;
import com.bank.loan.application.dto.EarlyPayoffQuoteResponse;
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
class LoanControllerEarlyPayoffTest {

    @Mock
    private LoanManagementService loanService;

    @InjectMocks
    private LoanController controller;

    @Test
    void quoteEarlyPayoffShouldDelegateAndReturnOk() {
        LocalDate quoteDate = LocalDate.now();
        EarlyPayoffQuoteResponse quote = new EarlyPayoffQuoteResponse(
            "LOAN-CTRL-EP-1",
            quoteDate,
            quoteDate.plusDays(15),
            new BigDecimal("12000.00"),
            new BigDecimal("25.00"),
            BigDecimal.ZERO,
            new BigDecimal("12025.00"),
            new BigDecimal("450.00"),
            "AED"
        );
        when(loanService.quoteEarlyPayoff("LOAN-CTRL-EP-1", quoteDate)).thenReturn(quote);

        ResponseEntity<EarlyPayoffQuoteResponse> response = controller.quoteEarlyPayoff("LOAN-CTRL-EP-1", quoteDate);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().totalPayoffAmount()).isEqualByComparingTo("12025.00");
    }

    @Test
    void executeEarlyPayoffShouldDelegateWithAndWithoutRequestBody() {
        LocalDate settleDate = LocalDate.now();
        LoanResponse settled = new LoanResponse(
            "LOAN-CTRL-EP-2",
            "CUST-CTRL-2",
            new BigDecimal("12000.00"),
            new BigDecimal("7.50"),
            12,
            "FULLY_PAID",
            settleDate,
            settleDate,
            settleDate,
            settleDate.plusMonths(12),
            BigDecimal.ZERO,
            new BigDecimal("1040.00"),
            Instant.now(),
            Instant.now()
        );
        when(loanService.executeEarlyPayoff("LOAN-CTRL-EP-2", settleDate)).thenReturn(settled);
        when(loanService.executeEarlyPayoff("LOAN-CTRL-EP-2", null)).thenReturn(settled);

        ResponseEntity<LoanResponse> withBody = controller.executeEarlyPayoff(
            "LOAN-CTRL-EP-2",
            new LoanController.EarlyPayoffRequest(settleDate)
        );
        ResponseEntity<LoanResponse> withoutBody = controller.executeEarlyPayoff("LOAN-CTRL-EP-2", null);

        assertThat(withBody.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(withBody.getBody().status()).isEqualTo("FULLY_PAID");
        assertThat(withoutBody.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(withoutBody.getBody().outstandingBalance()).isEqualByComparingTo("0.00");
    }
}
