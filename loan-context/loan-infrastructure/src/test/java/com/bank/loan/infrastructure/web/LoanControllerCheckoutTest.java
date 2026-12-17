package com.bank.loan.infrastructure.web;

import com.bank.loan.application.LoanManagementService;
import com.bank.loan.application.dto.CheckoutLoanRequest;
import com.bank.loan.application.dto.LoanResponse;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.util.MethodInvocationUtils;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanControllerCheckoutTest {

    @Mock
    private LoanManagementService loanService;

    @InjectMocks
    private LoanController controller;

    @Test
    void originateCheckoutLoanShouldDelegateAndReturnCreated() {
        LoanResponse created = new LoanResponse(
            "LOAN-CK-CTRL-1",
            "CUST-OWNER",
            new BigDecimal("3600.00"),
            new BigDecimal("9.0000"),
            12,
            "CREATED",
            LocalDate.now(),
            null,
            null,
            null,
            new BigDecimal("3600.00"),
            new BigDecimal("314.83"),
            Instant.now(),
            Instant.now()
        );
        when(loanService.originateCheckoutLoan(
            new CheckoutLoanRequest(
                "CUST-OWNER",
                new BigDecimal("3600.00"),
                "AED",
                new BigDecimal("9.00"),
                12,
                "MERCHANT-1",
                "ORDER-1",
                "LENDER-1"
            ),
            "idem-ctrl-1"
        )).thenReturn(created);

        ResponseEntity<LoanResponse> response = controller.originateCheckoutLoan(
            "idem-ctrl-1",
            new LoanController.CheckoutLoanHttpRequest(
                "CUST-OWNER",
                new BigDecimal("3600.00"),
                "AED",
                new BigDecimal("9.00"),
                12,
                "MERCHANT-1",
                "ORDER-1",
                "LENDER-1"
            )
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().loanId()).isEqualTo("LOAN-CK-CTRL-1");
        assertThat(response.getBody().termInMonths()).isEqualTo(12);
    }

    @Test
    void preAuthorizeShouldEnforceCustomerOwnershipAndRoleBoundariesForCheckout() throws Exception {
        DefaultMethodSecurityExpressionHandler handler = new DefaultMethodSecurityExpressionHandler();
        Method method = LoanController.class.getMethod(
            "originateCheckoutLoan", String.class, LoanController.CheckoutLoanHttpRequest.class);
        LoanController.CheckoutLoanHttpRequest body = new LoanController.CheckoutLoanHttpRequest(
            "CUST-OWNER",
            new BigDecimal("3600.00"),
            "AED",
            new BigDecimal("9.00"),
            12,
            "MERCHANT-1",
            "ORDER-1",
            "LENDER-1"
        );
        MethodInvocation invocation = MethodInvocationUtils.createFromClass(
            controller, LoanController.class, "originateCheckoutLoan",
            new Class<?>[]{String.class, LoanController.CheckoutLoanHttpRequest.class},
            new Object[]{"idem-auth-1", body});

        String spel = method.getAnnotation(PreAuthorize.class).value();
        ExpressionParser parser = new SpelExpressionParser();

        assertThat(evaluate(parser, handler, "CUST-ATTACKER", "ROLE_CUSTOMER", invocation, spel)).isFalse();
        assertThat(evaluate(parser, handler, "CUST-OWNER", "ROLE_CUSTOMER", invocation, spel)).isTrue();
        assertThat(evaluate(parser, handler, "banker-1", "ROLE_BANKER", invocation, spel)).isTrue();
        assertThat(evaluate(parser, handler, "admin-1", "ROLE_ADMIN", invocation, spel)).isTrue();
    }

    private static boolean evaluate(
            ExpressionParser parser,
            DefaultMethodSecurityExpressionHandler handler,
            String principal,
            String role,
            MethodInvocation invocation,
            String spel) {
        Authentication auth = new TestingAuthenticationToken(
            principal, "n/a", List.of(new SimpleGrantedAuthority(role)));
        EvaluationContext ctx = handler.createEvaluationContext(auth, invocation);
        return Boolean.TRUE.equals(parser.parseExpression(spel).getValue(ctx, Boolean.class));
    }
}
