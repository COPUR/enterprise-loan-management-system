package com.amanahfi.cbdc.journeys.iam.unit;

import com.amanahfi.cbdc.journeys.application.iam.CbdcAccessDeniedException;
import com.amanahfi.cbdc.journeys.application.iam.CbdcAuthorizationService;
import com.amanahfi.cbdc.journeys.application.iam.CbdcStepUpRequiredException;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcAccessPolicy;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcPermission;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcRole;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcSubject;
import com.amanahfi.cbdc.journeys.domain.iam.WalletOwnership;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcWalletOwnershipPort;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests: the single authorization port that every adapter calls. */
class CbdcAuthorizationServiceUnitTest {

    private final AtomicInteger lookups = new AtomicInteger();
    private final CbdcWalletOwnershipPort ownership = walletId -> {
        lookups.incrementAndGet();
        return "wal-a".equals(walletId) ? Optional.of(WalletOwnership.of("wal-a", "alice")) : Optional.empty();
    };
    private final CbdcAuthorizationService service = new CbdcAuthorizationService(
            new CbdcAccessPolicy(BigInteger.valueOf(1000), Set.of("loa2")), ownership);

    @Test
    void ownerIsAuthorized() {
        CbdcSubject alice = new CbdcSubject("alice", Set.of(CbdcRole.WALLET_OWNER), "loa1");
        service.enforce(alice, CbdcPermission.WALLET_READ, "wal-a", null);
        assertThat(service.authorize(alice, CbdcPermission.WALLET_TRANSFER, "wal-a", BigInteger.TEN).allowed()).isTrue();
    }

    @Test
    void denialBecomesForbiddenException() {
        CbdcSubject bob = new CbdcSubject("bob", Set.of(CbdcRole.WALLET_OWNER), "loa2");
        assertThatThrownBy(() -> service.enforce(bob, CbdcPermission.WALLET_TRANSFER, "wal-a", BigInteger.TEN))
                .isInstanceOfSatisfying(CbdcAccessDeniedException.class, ex -> {
                    assertThat(ex.httpStatus()).isEqualTo(403);
                    assertThat(ex.code()).isEqualTo("wallet_access_denied");
                });
    }

    @Test
    void stepUpBecomesUnauthorizedExceptionWithAcrValues() {
        CbdcSubject alice = new CbdcSubject("alice", Set.of(CbdcRole.WALLET_OWNER), "loa1");
        assertThatThrownBy(() -> service.enforce(alice, CbdcPermission.WALLET_TRANSFER, "wal-a", BigInteger.valueOf(5000)))
                .isInstanceOfSatisfying(CbdcStepUpRequiredException.class, ex -> {
                    assertThat(ex.httpStatus()).isEqualTo(401);
                    assertThat(ex.requiredAcrValues()).containsExactly("loa2");
                });
    }

    @Test
    void outboxDecisionNeedsNoWalletLookup() {
        CbdcSubject op = new CbdcSubject("op", Set.of(CbdcRole.CBDC_OPERATOR), "loa2");
        service.enforce(op, CbdcPermission.OUTBOX_READ, null, null);
        assertThat(lookups.get()).isZero();
    }

    @Test
    void blankWalletIdIsTreatedAsUnknownWallet() {
        CbdcSubject alice = new CbdcSubject("alice", Set.of(CbdcRole.WALLET_OWNER), "loa1");
        assertThat(service.authorize(alice, CbdcPermission.WALLET_READ, " ", null).code()).isEqualTo("wallet_access_denied");
        assertThat(service.authorize(alice, CbdcPermission.WALLET_READ, " wal-a ", null).allowed()).as("ids are trimmed").isTrue();
    }

    @Test
    void constructorRejectsMissingCollaborators() {
        assertThatThrownBy(() -> new CbdcAuthorizationService(null, ownership)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CbdcAuthorizationService(new CbdcAccessPolicy(BigInteger.ONE, Set.of("loa2")), null)).isInstanceOf(IllegalArgumentException.class);
    }
}
