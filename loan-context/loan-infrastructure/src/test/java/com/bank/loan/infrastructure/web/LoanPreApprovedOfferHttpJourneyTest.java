package com.bank.loan.infrastructure.web;

import com.bank.loan.application.CustomerCreditService;
import com.bank.loan.application.LoanManagementService;
import com.bank.loan.domain.InterestRate;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanPaymentCalculator;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanTerm;
import com.bank.loan.domain.PreApprovedOfferGeneratedEvent;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.authorization.method.PreAuthorizeAuthorizationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("LN-11 Pre-Approved Offer HTTP Journey & Security Tests")
class LoanPreApprovedOfferHttpJourneyTest {

    private LoanRepository loanRepository;
    private CustomerCreditService customerCreditService;
    private ApplicationEventPublisher eventPublisher;
    private LoanController controller;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        loanRepository = mock(LoanRepository.class);
        customerCreditService = mock(CustomerCreditService.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        LoanManagementService loanService = new LoanManagementService(
            loanRepository,
            customerCreditService,
            eventPublisher
        );
        controller = new LoanController(loanService);

        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        PreAuthorizeAuthorizationManager preAuthorizeManager = new PreAuthorizeAuthorizationManager();
        OncePerRequestFilter preAuthorizeFilter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest request,
                    HttpServletResponse response,
                    FilterChain filterChain) throws ServletException, IOException {
                if ("/api/v1/loans/pre-approved-offers".equals(request.getRequestURI())
                        && "POST".equalsIgnoreCase(request.getMethod())) {
                    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                    if (auth == null || !auth.isAuthenticated()) {
                        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                        response.getWriter().write("{\"code\":\"UNAUTHORIZED\"}");
                        return;
                    }
                    try {
                        Method targetMethod = LoanController.class.getMethod(
                            "generatePreApprovedOffer",
                            String.class,
                            com.bank.loan.application.dto.GeneratePreApprovedOfferRequest.class
                        );
                        MethodInvocation invocation = methodInvocation(controller, targetMethod);
                        AuthorizationResult decision = preAuthorizeManager.authorize(() -> auth, invocation);
                        if (decision == null || !decision.isGranted()) {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.getWriter().write("{\"code\":\"FORBIDDEN\"}");
                            return;
                        }
                    } catch (NoSuchMethodException ex) {
                        throw new ServletException(ex);
                    }
                }
                filterChain.doFilter(request, response);
            }
        };

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .addFilters(preAuthorizeFilter)
            .setControllerAdvice(new LoanControllerExceptionHandler())
            .setValidator(validator)
            .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("POST /api/v1/loans/pre-approved-offers enforces ROLE_LOAN_OFFICER and returns 15-day soft offer + emits event")
    void shouldReturnPreApprovedOfferOverHttpWhenAuthorized() throws Exception {
        authenticateAs("officer-1", "ROLE_LOAN_OFFICER");
        when(loanRepository.findByCustomerId(CustomerId.of("CUST-HTTP-001"))).thenReturn(List.of());
        when(customerCreditService.isCustomerActive(CustomerId.of("CUST-HTTP-001"))).thenReturn(true);

        String payload = """
            {
              "customerId": "CUST-HTTP-001",
              "creditScore": 775,
              "dateOfBirth": "1991-06-15",
              "monthlyIncome": 20000,
              "existingMonthlyObligations": 1500
            }
            """;

        LocalDate today = LocalDate.now();
        BigDecimal expectedMaxPrincipal = LoanPaymentCalculator.calculateMaxPrincipalFromMonthlyPayment(
            new BigDecimal("6500.00"),
            InterestRate.of(new BigDecimal("5.25")),
            60
        );
        BigDecimal expectedPayment = LoanPaymentCalculator.calculateMonthlyPayment(
            Money.aed(expectedMaxPrincipal),
            InterestRate.of(new BigDecimal("5.25")),
            LoanTerm.ofMonths(60)
        ).getAmount();

        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-ln11-001")
                .content(payload))
            .andExpect(status().isOk())
            .andExpect(header().string("X-FAPI-Interaction-ID", "corr-ln11-001"))
            .andExpect(jsonPath("$.offerId").value(startsWith("OFFER-")))
            .andExpect(jsonPath("$.customerId").value("CUST-HTTP-001"))
            .andExpect(jsonPath("$.preApprovedLimit").value(expectedMaxPrincipal.doubleValue()))
            .andExpect(jsonPath("$.currency").value("AED"))
            .andExpect(jsonPath("$.offeredAnnualInterestRate").value(5.25))
            .andExpect(jsonPath("$.recommendedTermMonths").value(60))
            .andExpect(jsonPath("$.estimatedMonthlyPayment").value(expectedPayment.doubleValue()))
            .andExpect(jsonPath("$.creditScore").value(775))
            .andExpect(jsonPath("$.hardBureauPullRequired").value(false))
            .andExpect(jsonPath("$.creditCheckType").value("SOFT_PREQUALIFICATION"))
            .andExpect(jsonPath("$.issuedDate").value(today.toString()))
            .andExpect(jsonPath("$.expiresOn").value(today.plusDays(15).toString()))
            .andExpect(jsonPath("$.remainingValidityDays").value(15))
            .andExpect(jsonPath("$.status").value("PRE_APPROVED"))
            .andExpect(jsonPath("$.assessedAt").isNotEmpty());

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue()).isInstanceOf(PreApprovedOfferGeneratedEvent.class);
    }

    @Test
    @DisplayName("enforces runtime @PreAuthorize returning 401 when unauthenticated and 403 for ROLE_CUSTOMER")
    void shouldEnforcePreAuthorizeOverHttp() throws Exception {
        String payload = """
            {
              "customerId": "CUST-HTTP-002",
              "creditScore": 775,
              "dateOfBirth": "1991-06-15",
              "monthlyIncome": 20000,
              "existingMonthlyObligations": 1500
            }
            """;

        SecurityContextHolder.clearContext();
        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-unauth")
                .content(payload))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        authenticateAs("cust-1", "ROLE_CUSTOMER");
        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-403")
                .content(payload))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("returns 422 BUSINESS_RULE_VIOLATION via MockMvc when customer is not pre-qualified")
    void shouldReturnUnprocessableEntityWhenIneligible() throws Exception {
        authenticateAs("banker-1", "ROLE_BANKER");
        when(loanRepository.findByCustomerId(CustomerId.of("CUST-HTTP-INELIG"))).thenReturn(List.of());
        when(customerCreditService.isCustomerActive(CustomerId.of("CUST-HTTP-INELIG"))).thenReturn(true);

        String payload = """
            {
              "customerId": "CUST-HTTP-INELIG",
              "creditScore": 540,
              "dateOfBirth": "1991-06-15",
              "monthlyIncome": 20000,
              "existingMonthlyObligations": 1000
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
    @DisplayName("returns 422 BUSINESS_RULE_VIOLATION via MockMvc when customer is inactive or unknown")
    void shouldRejectInactiveCustomerOverHttp() throws Exception {
        authenticateAs("banker-1", "ROLE_BANKER");
        when(loanRepository.findByCustomerId(CustomerId.of("CUST-HTTP-INACTIVE"))).thenReturn(List.of());
        when(customerCreditService.isCustomerActive(CustomerId.of("CUST-HTTP-INACTIVE"))).thenReturn(false);

        String payload = """
            {
              "customerId": "CUST-HTTP-INACTIVE",
              "creditScore": 780,
              "dateOfBirth": "1991-06-15",
              "monthlyIncome": 25000,
              "existingMonthlyObligations": 1000
            }
            """;

        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-ln11-inactive")
                .content(payload))
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"))
            .andExpect(jsonPath("$.interactionId").value("corr-ln11-inactive"))
            .andExpect(jsonPath("$.message").value("Customer is not pre-qualified for a pre-approved loan offer"));
    }

    @Test
    @DisplayName("returns 400 INVALID_REQUEST on invalid fields, missing header, or malformed JSON")
    void shouldReturnBadRequestAndSanitizeUnsafeInteractionId() throws Exception {
        authenticateAs("admin-1", "ROLE_ADMIN");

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
            .andExpect(jsonPath("$.message").value(containsString("Credit score must be between 300 and 850")))
            .andExpect(jsonPath("$.interactionId").value("unknown"));

        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-HTTP-003",
                      "creditScore": 760,
                      "dateOfBirth": "1991-06-15",
                      "monthlyIncome": 20000,
                      "existingMonthlyObligations": 500
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.message").value("Missing required header: X-FAPI-Interaction-ID"));

        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "bad\r\ninjection")
                .content("""
                    {
                      "customerId": "CUST-HTTP-003",
                      "creditScore": 760,
                      "dateOfBirth": "1991-06-15",
                      "monthlyIncome": 20000,
                      "existingMonthlyObligations": 500
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.message").value("Invalid X-FAPI-Interaction-ID format"))
            .andExpect(jsonPath("$.interactionId").value("unknown"));

        mockMvc.perform(post("/api/v1/loans")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-bad-arg")
                .content("""
                    {
                      "customerId": "CUST-HTTP-004",
                      "principalAmount": 500.00,
                      "currency": "AED",
                      "annualInterestRate": 6.5,
                      "termInMonths": 24
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.message").value("Minimum loan amount is $1,000"));

        mockMvc.perform(post("/api/v1/loans/pre-approved-offers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-bad-json")
                .content("{malformed-json"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.message").value("Invalid request parameters"));
    }

    @Test
    @DisplayName("maps LoanNotFoundException 404 and InsufficientCreditException 422 and unexpected 500 through MockMvc")
    void shouldMapErrorsThroughMockMvc() throws Exception {
        authenticateAs("banker-1", "ROLE_BANKER");
        when(loanRepository.findById(LoanId.of("LOAN-MISSING-2"))).thenReturn(Optional.empty());
        mockMvc.perform(get("/api/v1/loans/LOAN-MISSING-2")
                .header("X-FAPI-Interaction-ID", "corr-404"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"))
            .andExpect(jsonPath("$.interactionId").value("corr-404"));

        when(customerCreditService.hasAvailableCredit(any(), any()))
            .thenReturn(false);
        when(customerCreditService.getAvailableCredit(any()))
            .thenReturn(Money.aed(new BigDecimal("5000.00")));

        mockMvc.perform(post("/api/v1/loans")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-422-credit")
                .content("""
                    {
                      "customerId": "CUST-LOW-CR",
                      "principalAmount": 50000.00,
                      "currency": "AED",
                      "annualInterestRate": 6.5,
                      "termInMonths": 24
                    }
                    """))
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.code").value("INSUFFICIENT_CREDIT"))
            .andExpect(jsonPath("$.interactionId").value("corr-422-credit"));

        when(loanRepository.findById(LoanId.of("LOAN-BOOM")))
            .thenThrow(new RuntimeException("sensitive internal DB detail"));
        mockMvc.perform(get("/api/v1/loans/LOAN-BOOM")
                .header("X-FAPI-Interaction-ID", "corr-500"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
            .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
            .andExpect(jsonPath("$.interactionId").value("corr-500"));
    }

    private static void authenticateAs(String principal, String role) {
        var auth = new UsernamePasswordAuthenticationToken(
            principal,
            "n/a",
            List.of(new SimpleGrantedAuthority(role))
        );
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private static MethodInvocation methodInvocation(Object target, Method method) {
        return new MethodInvocation() {
            @Override public Method getMethod() { return method; }
            @Override public Object[] getArguments() { return new Object[method.getParameterCount()]; }
            @Override public Object proceed() { return null; }
            @Override public Object getThis() { return target; }
            @Override public AccessibleObject getStaticPart() { return method; }
        };
    }
}
