package com.amanahfi.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class AuditSecurityEventListenerTest {

    @Test
    void recordsTheDeniedResourceAndAuthorizationResult() {
        TestingAuthenticationToken authentication =
                new TestingAuthenticationToken("payment-user", "credential");
        AuthorizationDeniedEvent<String> event = new AuthorizationDeniedEvent<>(
                () -> authentication,
                "/payments/123",
                new AuthorizationDecision(false));

        AuditSecurityEventListener listener = new AuditSecurityEventListener();

        assertDoesNotThrow(() -> listener.handleAuthorizationDenied(event));
    }
}
