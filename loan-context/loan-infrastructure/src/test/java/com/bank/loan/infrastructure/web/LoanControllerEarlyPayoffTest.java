package com.bank.loan.infrastructure.web;

import com.bank.loan.application.LoanManagementService;
import com.bank.loan.application.dto.EarlyPayoffQuoteResponse;
import com.bank.loan.application.dto.LoanResponse;
import com.bank.shared.kernel.domain.Money;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.expression.BeanFactoryResolver;
import org.springframework.context.support.StaticApplicationContext;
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
class LoanControllerEarlyPayoffTest {

    @Mock
    private LoanManagementService loanService;

    @InjectMocks
    private LoanController controller;

    @Test
    void quoteAndExecuteShouldDelegateAndReturnOk() {
        LocalDate settleDate = LocalDate.now();
        EarlyPayoffQuoteResponse quote = new EarlyPayoffQuoteResponse(
            "LOAN-CTRL-EP-1",
            settleDate,
            settleDate.plusDays(15),
            new BigDecimal("12000.00"),
            new BigDecimal("25.00"),
            BigDecimal.ZERO,
            new BigDecimal("12025.00"),
            new BigDecimal("450.00"),
            "AED"
        );
        LoanResponse settled = sampleSettled("LOAN-CTRL-EP-1", "CUST-OWNER", settleDate);
        when(loanService.quoteEarlyPayoff("LOAN-CTRL-EP-1", settleDate)).thenReturn(quote);
        when(loanService.executeEarlyPayoff(
            "LOAN-CTRL-EP-1", settleDate, Money.aed(new BigDecimal("12025.00")), "PAY-CTRL-1"))
            .thenReturn(settled);
        when(loanService.executeEarlyPayoff(
            "LOAN-CTRL-EP-1", null, Money.aed(new BigDecimal("12025.00")), "PAY-CTRL-2"))
            .thenReturn(settled);

        ResponseEntity<EarlyPayoffQuoteResponse> quoteRes = controller.quoteEarlyPayoff("LOAN-CTRL-EP-1", settleDate);
        ResponseEntity<LoanResponse> withBody = controller.executeEarlyPayoff(
            "LOAN-CTRL-EP-1",
            new LoanController.EarlyPayoffRequest(settleDate, new BigDecimal("12025.00"), "AED", "PAY-CTRL-1")
        );
        ResponseEntity<LoanResponse> withoutSettlementDate = controller.executeEarlyPayoff(
            "LOAN-CTRL-EP-1",
            new LoanController.EarlyPayoffRequest(null, new BigDecimal("12025.00"), "aed", "PAY-CTRL-2")
        );

        assertThat(quoteRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(quoteRes.getBody().totalPayoffAmount()).isEqualByComparingTo("12025.00");
        assertThat(withBody.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(withBody.getBody().status()).isEqualTo("FULLY_PAID");
        assertThat(withoutSettlementDate.getBody().outstandingBalance()).isEqualByComparingTo("0.00");
    }

    @Test
    void preAuthorizeExpressionsShouldEnforceCustomerOwnershipAndRoleBoundaries() throws Exception {
        when(loanService.getCustomerIdForLoan("LOAN-CTRL-EP-1")).thenReturn("CUST-OWNER");

        StaticApplicationContext appCtx = new StaticApplicationContext();
        appCtx.getBeanFactory().registerSingleton("loanService", loanService);
        appCtx.refresh();
        DefaultMethodSecurityExpressionHandler handler = new DefaultMethodSecurityExpressionHandler();
        handler.setApplicationContext(appCtx);

        Method quoteMethod = LoanController.class.getMethod("quoteEarlyPayoff", String.class, LocalDate.class);
        Method executeMethod = LoanController.class.getMethod(
            "executeEarlyPayoff", String.class, LoanController.EarlyPayoffRequest.class);

        MethodInvocation quoteCall = MethodInvocationUtils.createFromClass(
            controller, LoanController.class, "quoteEarlyPayoff",
            new Class<?>[]{String.class, LocalDate.class},
            new Object[]{"LOAN-CTRL-EP-1", LocalDate.now()});
        MethodInvocation executeCall = MethodInvocationUtils.createFromClass(
            controller, LoanController.class, "executeEarlyPayoff",
            new Class<?>[]{String.class, LoanController.EarlyPayoffRequest.class},
            new Object[]{"LOAN-CTRL-EP-1",
                new LoanController.EarlyPayoffRequest(LocalDate.now(), new BigDecimal("12025.00"), "AED", "PAY-AUTH-1")});

        String quoteSpel = quoteMethod.getAnnotation(PreAuthorize.class).value();
        String executeSpel = executeMethod.getAnnotation(PreAuthorize.class).value();
        ExpressionParser parser = new SpelExpressionParser();

        assertThat(evaluate(parser, handler, "CUST-ATTACKER", "ROLE_CUSTOMER", quoteCall, quoteSpel)).isFalse();
        assertThat(evaluate(parser, handler, "CUST-ATTACKER", "ROLE_CUSTOMER", executeCall, executeSpel)).isFalse();

        assertThat(evaluate(parser, handler, "CUST-OWNER", "ROLE_CUSTOMER", quoteCall, quoteSpel)).isTrue();
        assertThat(evaluate(parser, handler, "CUST-OWNER", "ROLE_CUSTOMER", executeCall, executeSpel)).isTrue();

        assertThat(evaluate(parser, handler, "officer-01", "ROLE_LOAN_OFFICER", quoteCall, quoteSpel)).isTrue();
        assertThat(evaluate(parser, handler, "officer-01", "ROLE_LOAN_OFFICER", executeCall, executeSpel)).isFalse();

        assertThat(evaluate(parser, handler, "banker-01", "ROLE_BANKER", quoteCall, quoteSpel)).isTrue();
        assertThat(evaluate(parser, handler, "banker-01", "ROLE_BANKER", executeCall, executeSpel)).isTrue();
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
        auth.setAuthenticated(true);
        EvaluationContext ctx = handler.createEvaluationContext(auth, invocation);
        return Boolean.TRUE.equals(parser.parseExpression(spel).getValue(ctx, Boolean.class));
    }

    private static LoanResponse sampleSettled(String loanId, String customerId, LocalDate settleDate) {
        return new LoanResponse(
            loanId,
            customerId,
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
    }
}
