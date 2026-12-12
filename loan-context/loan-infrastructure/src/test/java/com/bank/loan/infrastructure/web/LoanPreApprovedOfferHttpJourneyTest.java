package com.bank.loan.infrastructure.web;

import com.bank.loan.application.CustomerCreditService;
import com.bank.loan.application.InsufficientCreditException;
import com.bank.loan.application.LoanManagementService;
import com.bank.loan.application.LoanNotFoundException;
import com.bank.loan.application.dto.GeneratePreApprovedOfferRequest;
import com.bank.loan.domain.LoanRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("LN-11 Pre-Approved Offer HTTP Journey Tests")
class LoanPreApprovedOfferHttpJourneyTest {

    private LoanRepository loanRepository;
    private CustomerCreditService customerCreditService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        loanRepository = mock(LoanRepository.class);
        customerCreditService = mock(CustomerCreditService.class);
        LoanManagementService loanService = new LoanManagementService(loanRepository, customerCreditService);
        LoanController controller = new LoanController(loanService);

        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new LoanControllerExceptionHandler())
            .setValidator(validator)
            .build();
    }

    @Test
    @DisplayName("POST /api/v1/loans/pre-approved-offers returns 15-day soft offer without hard bureau pull")
    void shouldReturnPreApprovedOfferOverHttp() throws Exception {
        String payload = """
            {
              "customerId": "CUST-HTTP-001",
              "creditScore": 775,
              "dateOfBirth": "1991-06-15",
              "monthlyIncome": 20000,
              "existingMonthlyObligations": 1500,
              "active": true,
              "asOfDate": "2026-12-12"
            }
            """;

        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-ln11-001")
                .content(payload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.customerId").value("CUST-HTTP-001"))
            .andExpect(jsonPath("$.preApprovedLimit").value(390000))
            .andExpect(jsonPath("$.currency").value("AED"))
            .andExpect(jsonPath("$.offeredAnnualInterestRate").value(5.25))
            .andExpect(jsonPath("$.recommendedTermMonths").value(60))
            .andExpect(jsonPath("$.hardBureauPullRequired").value(false))
            .andExpect(jsonPath("$.creditCheckType").value("SOFT_PREQUALIFICATION"))
            .andExpect(jsonPath("$.issuedDate").value("2026-12-12"))
            .andExpect(jsonPath("$.expiresOn").value("2026-12-27"))
            .andExpect(jsonPath("$.remainingValidityDays").value(15))
            .andExpect(jsonPath("$.status").value("PRE_APPROVED"));
    }

    @Test
    @DisplayName("returns 422 BUSINESS_RULE_VIOLATION when customer is not pre-qualified")
    void shouldReturnUnprocessableEntityWhenIneligible() throws Exception {
        String payload = """
            {
              "customerId": "CUST-HTTP-INELIG",
              "creditScore": 540,
              "dateOfBirth": "1991-06-15",
              "monthlyIncome": 20000,
              "existingMonthlyObligations": 1000,
              "active": true,
              "asOfDate": "2026-12-12"
            }
            """;

        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-ln11-422")
                .content(payload))
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"))
            .andExpect(jsonPath("$.interactionId").value("corr-ln11-422"))
            .andExpect(jsonPath("$.message").value("Customer is not pre-qualified for a pre-approved loan offer"));
    }

    @Test
    @DisplayName("returns 400 INVALID_REQUEST on invalid fields or malformed JSON and sanitizes unsafe interactionId")
    void shouldReturnBadRequestAndSanitizeUnsafeInteractionId() throws Exception {
        String invalidPayload = """
            {
              "customerId": "   ",
              "creditScore": 920,
              "dateOfBirth": "1991-06-15",
              "monthlyIncome": -100,
              "existingMonthlyObligations": 0
            }
            """;

        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "bad\r\ninjection")
                .content(invalidPayload))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.interactionId").value("unknown"));

        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{malformed-json"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.message").value("Invalid request parameters"));
    }

    @Test
    @DisplayName("maps LoanNotFoundException to 404 and InsufficientCreditException to 422")
    void shouldMapNotFoundAndInsufficientCreditErrors() throws Exception {
        LoanControllerExceptionHandler handler = new LoanControllerExceptionHandler();
        MockHttpServletRequest notFoundReq = new MockHttpServletRequest();
        notFoundReq.addHeader("X-FAPI-Interaction-ID", "corr-404");
        MockHttpServletRequest creditReq = new MockHttpServletRequest();
        creditReq.addHeader("X-FAPI-Interaction-ID", "corr-credit");

        var notFound = handler.handleLoanNotFound(LoanNotFoundException.withId("LOAN-MISSING-1"), notFoundReq);
        var insufficient = handler.handleBusinessRuleViolation(
            InsufficientCreditException.forCustomer("CUST-1", "100000", "25000"),
            creditReq
        );

        assertThat(notFound.getStatusCode().value()).isEqualTo(404);
        assertThat(notFound.getBody().code()).isEqualTo("LOAN_NOT_FOUND");
        assertThat(insufficient.getStatusCode().value()).isEqualTo(422);
        assertThat(insufficient.getBody().code()).isEqualTo("INSUFFICIENT_CREDIT");

        when(loanRepository.findById(com.bank.loan.domain.LoanId.of("LOAN-MISSING-2")))
            .thenReturn(java.util.Optional.empty());
        mockMvc.perform(get("/api/v1/loans/LOAN-MISSING-2"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"));
    }

    @Test
    @DisplayName("enforces PreAuthorize staff/officer roles on pre-approved offer generation endpoint")
    void shouldEnforcePreAuthorizeRolesOnEndpoint() throws NoSuchMethodException {
        Method method = LoanController.class.getMethod("generatePreApprovedOffer", GeneratePreApprovedOfferRequest.class);
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);

        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("hasAnyRole('LOAN_OFFICER', 'BANKER', 'ADMIN')");
    }
}
