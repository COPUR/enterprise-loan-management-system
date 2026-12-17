package com.bank.loan.infrastructure.web;

import com.bank.loan.application.LoanManagementService;
import com.bank.loan.application.dto.LoanResponse;
import com.bank.loan.application.dto.RestructureLoanRequest;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanControllerRestructuringTest {

    @Mock
    private LoanManagementService loanService;

    @InjectMocks
    private LoanController controller;

    @Test
    void restructureLoanShouldUseAuthenticatedApproverAndDelegate() {
        LocalDate restructureDate = LocalDate.now();
        LoanResponse restructured = new LoanResponse(
            "LOAN-CTRL-RS-1",
            "CUST-CTRL-RS-1",
            new BigDecimal("12000.00"),
            new BigDecimal("6.5000"),
            24,
            "RESTRUCTURED",
            restructureDate,
            restructureDate,
            restructureDate,
            restructureDate.plusMonths(24),
            new BigDecimal("12000.00"),
            new BigDecimal("534.56"),
            Instant.now(),
            Instant.now()
        );
        TestingAuthenticationToken officerAuth = new TestingAuthenticationToken(
            "officer-42", "n/a", List.of(new SimpleGrantedAuthority("ROLE_LOAN_OFFICER")));
        when(loanService.restructureLoan(
            "LOAN-CTRL-RS-1",
            new RestructureLoanRequest(24, new BigDecimal("6.50"), restructureDate, "Hardship extension", "officer-42"),
            "idem-ctrl-1"
        )).thenReturn(restructured);

        ResponseEntity<LoanResponse> response = controller.restructureLoan(
            "LOAN-CTRL-RS-1",
            "idem-ctrl-1",
            new LoanController.RestructureLoanHttpRequest(
                24, new BigDecimal("6.50"), restructureDate, "Hardship extension", null),
            officerAuth
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().status()).isEqualTo("RESTRUCTURED");
        assertThat(response.getBody().termInMonths()).isEqualTo(24);

        assertThatThrownBy(() -> controller.restructureLoan(
            "LOAN-CTRL-RS-1",
            "idem-ctrl-2",
            new LoanController.RestructureLoanHttpRequest(
                24, new BigDecimal("6.50"), restructureDate, "Spoof attempt", "other-officer"),
            officerAuth
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("authenticated approver");
    }

    @Test
    void preAuthorizeShouldEnforceHumanOfficerOrBankerApprovalForRestructuring() throws Exception {
        DefaultMethodSecurityExpressionHandler handler = new DefaultMethodSecurityExpressionHandler();
        Method method = LoanController.class.getMethod(
            "restructureLoan", String.class, String.class, LoanController.RestructureLoanHttpRequest.class, Authentication.class);
        MethodInvocation invocation = MethodInvocationUtils.createFromClass(
            controller, LoanController.class, "restructureLoan",
            new Class<?>[]{String.class, String.class, LoanController.RestructureLoanHttpRequest.class, Authentication.class},
            new Object[]{"LOAN-CTRL-RS-1", "idem-ctrl-auth",
                new LoanController.RestructureLoanHttpRequest(24, new BigDecimal("6.50"), LocalDate.now(), "Hardship", "officer-1"),
                null});

        String spel = method.getAnnotation(PreAuthorize.class).value();
        ExpressionParser parser = new SpelExpressionParser();

        assertThat(evaluate(parser, handler, "CUST-1", "ROLE_CUSTOMER", invocation, spel)).isFalse();
        assertThat(evaluate(parser, handler, "officer-1", "ROLE_LOAN_OFFICER", invocation, spel)).isTrue();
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
