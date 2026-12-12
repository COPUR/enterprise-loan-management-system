package com.bank.loan.infrastructure.web;

import com.bank.loan.application.LoanManagementService;
import com.bank.loan.application.dto.DunningAssessmentResponse;
import com.bank.loan.domain.DunningAction;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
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
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanControllerDunningTest {

    @Mock
    private LoanManagementService loanService;

    @InjectMocks
    private LoanController controller;

    @Test
    void assessAndRecordDunningShouldDelegateAndReturnOk() {
        LocalDate assessmentDate = LocalDate.now().plusDays(40);
        DunningAssessmentResponse assessed = new DunningAssessmentResponse(
            "LOAN-CTRL-DN-1",
            assessmentDate,
            1,
            10,
            new BigDecimal("1040.00"),
            "AED",
            "DISBURSED",
            null
        );
        DunningAssessmentResponse recorded = new DunningAssessmentResponse(
            "LOAN-CTRL-DN-1",
            assessmentDate,
            1,
            10,
            new BigDecimal("1040.00"),
            "AED",
            "DISBURSED",
            DunningAction.REMINDER
        );
        when(loanService.assessDunning("LOAN-CTRL-DN-1", assessmentDate)).thenReturn(assessed);
        when(loanService.recordDunningAction("LOAN-CTRL-DN-1", assessmentDate, DunningAction.REMINDER, "Reminder #1"))
            .thenReturn(recorded);

        ResponseEntity<DunningAssessmentResponse> getRes = controller.assessDunning("LOAN-CTRL-DN-1", assessmentDate);
        ResponseEntity<DunningAssessmentResponse> postRes = controller.recordDunningAction(
            "LOAN-CTRL-DN-1",
            new LoanController.DunningActionRequest(assessmentDate, DunningAction.REMINDER, "Reminder #1")
        );

        assertThat(getRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getRes.getBody().overdueInstallmentCount()).isEqualTo(1);
        assertThat(postRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(postRes.getBody().action()).isEqualTo(DunningAction.REMINDER);
    }

    @Test
    void preAuthorizeExpressionsShouldEnforceOfficerBankerAdminRolesMatchingFilterChain() throws Exception {
        StaticApplicationContext appCtx = new StaticApplicationContext();
        appCtx.getBeanFactory().registerSingleton("loanService", loanService);
        appCtx.refresh();
        DefaultMethodSecurityExpressionHandler handler = new DefaultMethodSecurityExpressionHandler();
        handler.setApplicationContext(appCtx);

        Method statusMethod = LoanController.class.getMethod("assessDunning", String.class, LocalDate.class);
        Method actionMethod = LoanController.class.getMethod(
            "recordDunningAction", String.class, LoanController.DunningActionRequest.class);

        MethodInvocation statusCall = MethodInvocationUtils.createFromClass(
            controller, LoanController.class, "assessDunning",
            new Class<?>[]{String.class, LocalDate.class},
            new Object[]{"LOAN-CTRL-DN-1", LocalDate.now()});
        MethodInvocation actionCall = MethodInvocationUtils.createFromClass(
            controller, LoanController.class, "recordDunningAction",
            new Class<?>[]{String.class, LoanController.DunningActionRequest.class},
            new Object[]{"LOAN-CTRL-DN-1", new LoanController.DunningActionRequest(null, DunningAction.REMINDER, "Notice")});

        String statusSpel = statusMethod.getAnnotation(PreAuthorize.class).value();
        String actionSpel = actionMethod.getAnnotation(PreAuthorize.class).value();
        ExpressionParser parser = new SpelExpressionParser();

        assertThat(evaluate(parser, handler, "CUST-01", "ROLE_CUSTOMER", statusCall, statusSpel)).isFalse();
        assertThat(evaluate(parser, handler, "CUST-01", "ROLE_CUSTOMER", actionCall, actionSpel)).isFalse();
        assertThat(evaluate(parser, handler, "officer-01", "ROLE_LOAN_OFFICER", statusCall, statusSpel)).isTrue();
        assertThat(evaluate(parser, handler, "officer-01", "ROLE_LOAN_OFFICER", actionCall, actionSpel)).isTrue();
        assertThat(evaluate(parser, handler, "banker-01", "ROLE_BANKER", statusCall, statusSpel)).isTrue();
        assertThat(evaluate(parser, handler, "admin-01", "ROLE_ADMIN", actionCall, actionSpel)).isTrue();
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
}
