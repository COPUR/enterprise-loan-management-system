package com.bank.loan.infrastructure.web;

import com.bank.loan.application.CustomerCreditService;
import com.bank.loan.application.LoanManagementService;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.PreContractDisclosureGeneratedEvent;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.authorization.method.PreAuthorizeAuthorizationManager;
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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThan;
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

@DisplayName("LN-18 Pre-Contract Disclosure HTTP Journey & Security Tests")
class LoanPreContractDisclosureHttpJourneyTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-12T08:00:00Z");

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
                if ("/api/v1/loans/disclosures/pre-contract".equals(request.getRequestURI())
                        && "POST".equalsIgnoreCase(request.getMethod())) {
                    String rawHeader = request.getHeader("X-FAPI-Interaction-ID");
                    String safeId = rawHeader != null && LoanController.SAFE_INTERACTION_ID.matcher(rawHeader).matches()
                        ? rawHeader
                        : "unknown";
                    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                    if (auth == null || !auth.isAuthenticated()) {
                        writeSecurityError(response, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED",
                            "Authentication is required", safeId);
                        return;
                    }
                    try {
                        Method targetMethod = LoanController.class.getMethod(
                            "generatePreContractDisclosure",
                            String.class,
                            com.bank.loan.application.dto.GeneratePreContractDisclosureRequest.class
                        );
                        AuthorizationResult decision = preAuthorizeManager.authorize(
                            () -> auth,
                            methodInvocation(controller, targetMethod)
                        );
                        if (decision == null || !decision.isGranted()) {
                            writeSecurityError(response, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN",
                                "Access denied", safeId);
                            return;
                        }
                    } catch (NoSuchMethodException ex) {
                        throw new ServletException(ex);
                    }
                }
                filterChain.doFilter(request, response);
            }

            private void writeSecurityError(
                    HttpServletResponse response,
                    int httpStatus,
                    String code,
                    String message,
                    String interactionId) throws IOException {
                response.setStatus(httpStatus);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.getWriter().write(String.format(
                    "{\"code\":\"%s\",\"message\":\"%s\",\"interactionId\":\"%s\",\"timestamp\":\"%s\"}",
                    code,
                    message,
                    interactionId,
                    FIXED_INSTANT
                ));
            }
        };

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .addFilters(preAuthorizeFilter)
            .setControllerAdvice(new LoanControllerExceptionHandler(Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC)))
            .setValidator(validator)
            .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("POST /api/v1/loans/disclosures/pre-contract computes BSMV/KKDF/APR and emits event")
    void shouldReturnPreContractDisclosureOverHttp() throws Exception {
        authenticateAs("officer-tr-1", "ROLE_LOAN_OFFICER");

        String payload = """
            {
              "customerId": "CUST-TR-HTTP-01",
              "purpose": "CONSUMER_CASH",
              "principalAmount": 100000.00,
              "currency": "TRY",
              "nominalAnnualInterestRate": 24.0000,
              "termInMonths": 12,
              "allocationFee": 500.00
            }
            """;

        LocalDate today = LocalDate.now();
        mockMvc.perform(post("/api/v1/loans/disclosures/pre-contract")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-ln18-001")
                .content(payload))
            .andExpect(status().isOk())
            .andExpect(header().string("X-FAPI-Interaction-ID", "corr-ln18-001"))
            .andExpect(jsonPath("$.disclosureId").value(startsWith("DISC-")))
            .andExpect(jsonPath("$.customerId").value("CUST-TR-HTTP-01"))
            .andExpect(jsonPath("$.purpose").value("CONSUMER_CASH"))
            .andExpect(jsonPath("$.currency").value("TRY"))
            .andExpect(jsonPath("$.bsmvRate").value(0.15))
            .andExpect(jsonPath("$.kkdfRate").value(0.15))
            .andExpect(jsonPath("$.monthlyInstallmentWithTaxes").value(9807.83))
            .andExpect(jsonPath("$.totalBsmvAmount").value(greaterThan(2100.0)))
            .andExpect(jsonPath("$.totalKkdfAmount").value(greaterThan(2000.0)))
            .andExpect(jsonPath("$.totalRepayableAmount").value(greaterThan(117000.0)))
            .andExpect(jsonPath("$.totalCostOfCredit").value(greaterThan(17500.0)))
            .andExpect(jsonPath("$.effectiveAnnualApr").value(greaterThan(37.0)))
            .andExpect(jsonPath("$.effectiveAnnualApr").value(lessThan(38.0)))
            .andExpect(jsonPath("$.mandatoryCoolingOffDays").value(14))
            .andExpect(jsonPath("$.issuedDate").value(today.toString()))
            .andExpect(jsonPath("$.withdrawalDeadline").isEmpty())
            .andExpect(jsonPath("$.regulationReference").value("TKHK-6502-V1"))
            .andExpect(jsonPath("$.generatedAt").isNotEmpty());

        // Anchored contractDate sets withdrawalDeadline = contractDate + 14; COMMERCIAL FX applies 1% KKDF & 0 cooling-off days
        LocalDate contractDate = today.plusDays(3);
        mockMvc.perform(post("/api/v1/loans/disclosures/pre-contract")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-ln18-002")
                .content("""
                    {
                      "customerId": "CUST-TR-HTTP-02",
                      "purpose": "CONSUMER_CASH",
                      "principalAmount": 100000.00,
                      "currency": "TRY",
                      "nominalAnnualInterestRate": 24.0000,
                      "termInMonths": 12,
                      "allocationFee": 500.00,
                      "contractDate": "%s"
                    }
                    """.formatted(contractDate)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.withdrawalDeadline").value(contractDate.plusDays(14).toString()));

        mockMvc.perform(post("/api/v1/loans/disclosures/pre-contract")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-ln18-com-fx")
                .content("""
                    {
                      "customerId": "CUST-COM-FX-01",
                      "purpose": "COMMERCIAL",
                      "principalAmount": 50000.00,
                      "currency": "EUR",
                      "nominalAnnualInterestRate": 12.0000,
                      "termInMonths": 12,
                      "allocationFee": 200.00
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.kkdfRate").value(0.01))
            .andExpect(jsonPath("$.mandatoryCoolingOffDays").value(0))
            .andExpect(jsonPath("$.withdrawalDeadline").isEmpty());

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, org.mockito.Mockito.times(3)).publishEvent(captor.capture());
        assertThat(captor.getAllValues().get(0)).isInstanceOf(PreContractDisclosureGeneratedEvent.class);
    }

    @Test
    @DisplayName("enforces runtime @PreAuthorize returning OpenAPI ErrorResponse for 401 and 403")
    void shouldEnforcePreAuthorizeOverHttp() throws Exception {
        String payload = """
            {
              "customerId": "CUST-TR-SEC",
              "purpose": "CONSUMER_CASH",
              "principalAmount": 50000.00,
              "currency": "TRY",
              "nominalAnnualInterestRate": 20.0000,
              "termInMonths": 12,
              "allocationFee": 100.00
            }
            """;

        SecurityContextHolder.clearContext();
        mockMvc.perform(post("/api/v1/loans/disclosures/pre-contract")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-unauth")
                .content(payload))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
            .andExpect(jsonPath("$.message").value("Authentication is required"))
            .andExpect(jsonPath("$.interactionId").value("corr-unauth"))
            .andExpect(jsonPath("$.timestamp").isNotEmpty());

        authenticateAs("cust-1", "ROLE_CUSTOMER");
        mockMvc.perform(post("/api/v1/loans/disclosures/pre-contract")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-403")
                .content(payload))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.message").value("Access denied"))
            .andExpect(jsonPath("$.interactionId").value("corr-403"))
            .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("returns 400 INVALID_REQUEST on fee cap breach, invalid fields, unsafe/missing interaction header, and bad JSON")
    void shouldReturnBadRequestOnStatutoryOrValidationFailures() throws Exception {
        authenticateAs("banker-tr-1", "ROLE_BANKER");

        mockMvc.perform(post("/api/v1/loans/disclosures/pre-contract")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-fee-cap")
                .content("""
                    {
                      "customerId": "CUST-TR-CAP",
                      "purpose": "CONSUMER_CASH",
                      "principalAmount": 100000.00,
                      "currency": "TRY",
                      "nominalAnnualInterestRate": 24.0000,
                      "termInMonths": 12,
                      "allocationFee": 600.00
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.message").value(containsString("0.5%")))
            .andExpect(jsonPath("$.interactionId").value("corr-fee-cap"));

        mockMvc.perform(post("/api/v1/loans/disclosures/pre-contract")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "bad\r\nheader")
                .content("""
                    {
                      "customerId": "CUST-TR-BADHDR",
                      "purpose": "HOUSING",
                      "principalAmount": 100000.00,
                      "currency": "TRY",
                      "nominalAnnualInterestRate": 12.0000,
                      "termInMonths": 24,
                      "allocationFee": 0.00
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.message").value("Invalid X-FAPI-Interaction-ID format"))
            .andExpect(jsonPath("$.interactionId").value("unknown"));

        mockMvc.perform(post("/api/v1/loans/disclosures/pre-contract")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-invalid-body")
                .content("""
                    {
                      "customerId": " ",
                      "purpose": "CONSUMER_CASH",
                      "principalAmount": -5,
                      "currency": "TR",
                      "nominalAnnualInterestRate": 150,
                      "termInMonths": 0,
                      "allocationFee": -1
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        mockMvc.perform(post("/api/v1/loans/disclosures/pre-contract")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-TR-NOHDR",
                      "purpose": "HOUSING",
                      "principalAmount": 100000.00,
                      "currency": "TRY",
                      "nominalAnnualInterestRate": 12.0000,
                      "termInMonths": 24,
                      "allocationFee": 0.00
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.message").value("Missing required header: X-FAPI-Interaction-ID"));

        mockMvc.perform(post("/api/v1/loans/disclosures/pre-contract")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-bad-json")
                .content("{bad-json"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.message").value("Invalid request parameters"));
    }

    @Test
    @DisplayName("maps 404 LOAN_NOT_FOUND, 422 INSUFFICIENT_CREDIT, and 500 INTERNAL_ERROR cleanly")
    void shouldMapOtherControllerExceptionsThroughMockMvc() throws Exception {
        authenticateAs("admin-1", "ROLE_ADMIN");

        when(loanRepository.findById(LoanId.of("LOAN-MISSING-18"))).thenReturn(Optional.empty());
        mockMvc.perform(get("/api/v1/loans/LOAN-MISSING-18")
                .header("X-FAPI-Interaction-ID", "corr-404"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"));

        when(customerCreditService.hasAvailableCredit(any(), any())).thenReturn(false);
        when(customerCreditService.getAvailableCredit(any())).thenReturn(Money.aed(new BigDecimal("1000.00")));
        mockMvc.perform(post("/api/v1/loans")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-FAPI-Interaction-ID", "corr-422")
                .content("""
                    {
                      "customerId": "CUST-CR-LOW",
                      "principalAmount": 50000.00,
                      "currency": "AED",
                      "annualInterestRate": 6.5,
                      "termInMonths": 24
                    }
                    """))
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.code").value("INSUFFICIENT_CREDIT"));

        when(loanRepository.findById(LoanId.of("LOAN-ERR-500")))
            .thenThrow(new RuntimeException("internal leak"));
        mockMvc.perform(get("/api/v1/loans/LOAN-ERR-500")
                .header("X-FAPI-Interaction-ID", "corr-500"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
            .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
            .andExpect(jsonPath("$.timestamp").value(FIXED_INSTANT.toString()));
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
