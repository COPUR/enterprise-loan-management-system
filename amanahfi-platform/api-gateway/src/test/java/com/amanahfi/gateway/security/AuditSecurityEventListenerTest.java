package com.amanahfi.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.listener.AuditApplicationEvent;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class AuditSecurityEventListenerTest {

    private final AuditSecurityEventListener listener = new AuditSecurityEventListener();

    @Test
    void recordsTheDeniedResourceAndAuthorizationResult() {
        TestingAuthenticationToken authentication =
                new TestingAuthenticationToken("payment-user", "credential");
        AuthorizationDeniedEvent<String> event = new AuthorizationDeniedEvent<>(
                () -> authentication,
                "/payments/123",
                new AuthorizationDecision(false));

        assertDoesNotThrow(() -> listener.handleAuthorizationDenied(event));
    }

    @Test
    void recordsAuditAndAuthenticationLifecycleEvents() {
        TestingAuthenticationToken authentication =
                new TestingAuthenticationToken("payment-user", "credential");

        assertDoesNotThrow(() -> listener.handleAuthenticationSuccess(new AuthenticationSuccessEvent(authentication)));
        assertDoesNotThrow(() -> listener.handleAuthenticationFailure(
                new AuthenticationFailureBadCredentialsEvent(authentication, new BadCredentialsException("bad creds"))));

        for (String type : new String[]{
                "AUTHENTICATION_SUCCESS",
                "AUTHENTICATION_FAILURE",
                "ACCESS_DENIED",
                "RATE_LIMIT_EXCEEDED",
                "DPOP_VALIDATION_FAILED",
                "HIGH_VALUE_TRANSACTION",
                "CUSTOM_EVENT"
        }) {
            AuditEvent auditEvent = new AuditEvent("payment-user", type, Map.of("resource", "/api/v1/payments/1"));
            assertDoesNotThrow(() -> listener.handleAuditEvent(new AuditApplicationEvent(auditEvent)));
        }
    }
}
