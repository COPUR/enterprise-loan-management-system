package com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.application.iam.CbdcAccessDeniedException;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcPermission;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcRole;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcSubject;
import com.amanahfi.cbdc.journeys.domain.port.in.CbdcAuthorizationPort;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.infrastructure.security.iam.CbdcIamProperties;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.util.EnumSet;
import java.util.Set;

/**
 * Inbound-adapter guard that turns the verified principal into a {@link CbdcSubject} and calls the
 * authorization port. Active only when Keycloak IAM is enabled; legacy scope checks stay in place either way.
 */
@Component
public class CbdcIamGuard {

    private final CbdcAuthorizationPort authorizationPort;
    private final CbdcIamProperties properties;

    public CbdcIamGuard(CbdcAuthorizationPort authorizationPort, CbdcIamProperties properties) {
        this.authorizationPort = authorizationPort;
        this.properties = properties;
    }

    public boolean active() {
        return properties.isEnabled();
    }

    public void requireWalletRead(VerifiedPrincipal principal, String walletId) {
        enforce(principal, CbdcPermission.WALLET_READ, walletId, null);
    }

    public void requireTransfer(VerifiedPrincipal principal, String walletId, BigInteger amountMinor) {
        enforce(principal, CbdcPermission.WALLET_TRANSFER, walletId, amountMinor);
    }

    public void requireOutboxRead(VerifiedPrincipal principal) {
        enforce(principal, CbdcPermission.OUTBOX_READ, null, null);
    }

    private void enforce(VerifiedPrincipal principal, CbdcPermission permission, String walletId, BigInteger amountMinor) {
        if (!active()) {
            return;
        }
        if (principal == null || principal.subject() == null || principal.subject().isBlank()) {
            throw new CbdcAccessDeniedException(403, "missing_subject", "authenticated subject is required");
        }
        authorizationPort.enforce(toSubject(principal), permission, walletId, amountMinor);
    }

    static CbdcSubject toSubject(VerifiedPrincipal principal) {
        Set<CbdcRole> roles = EnumSet.noneOf(CbdcRole.class);
        for (String name : principal.roles()) {
            CbdcRole.fromClaim(name).ifPresent(roles::add);
        }
        return new CbdcSubject(principal.subject(), roles, principal.acr());
    }
}
