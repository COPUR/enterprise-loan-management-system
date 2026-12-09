package com.amanahfi.cbdc.journeys.iam.integration;

import com.amanahfi.cbdc.journeys.domain.iam.WalletOwnership;
import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcWalletOwnershipPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigInteger;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test: wallet ownership comes from the wallet's persisted owner_subject (#160, authoritative);
 * legacy wallets with no bound owner fall back to the approved wallet-opening audit record, failing closed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class CbdcWalletOwnershipAdapterIntegrationTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> "jdbc:h2:mem:cbdc_iam_own;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        r.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        r.add("spring.datasource.username", () -> "sa");
        r.add("spring.datasource.password", () -> "");
        // IAM on (Keycloak JWKS), so the fail-fast security validator needs issuer and audience but no static keys.
        r.add("amanahfi.cbdc.journeys.iam.enabled", () -> "true");
        r.add("amanahfi.cbdc.journeys.iam.issuer-uri", () -> "https://iam.cbdc.test/realms/cbdc");
        r.add("amanahfi.cbdc.journeys.security.expected-issuer", () -> "https://iam.cbdc.test/realms/cbdc");
        r.add("amanahfi.cbdc.journeys.security.expected-audience", () -> "cbdc-wallet-api");
    }

    @Autowired
    private CbdcWalletOwnershipPort ownershipPort;

    @Autowired
    private CbdcAuditDecisionRepository audits;

    @Autowired
    private CbdcLedgerWalletRepository wallets;

    @MockitoBean
    @SuppressWarnings("unused")
    private KafkaTemplate<String, String> kafkaTemplate;

    private void audit(String agent, String wallet, String decision, String reason) {
        audits.save(new CbdcAuditDecision("aud-" + UUID.randomUUID(), CbdcJourneyCode.CB_J1, decision, reason,
                agent, "m-1", wallet, "00-" + "a".repeat(32) + "-" + "b".repeat(16) + "-01", Instant.now()));
    }

    @Test
    void ownerIsTheSubjectThatOpenedTheWallet() {
        String w = "wal-own-" + UUID.randomUUID();
        audit("alice", w, "APPROVED", "Wallet opened (depositLinked=false)");
        audit("bob", w, "APPROVED", "Funding completed"); // other journeys never confer ownership
        assertThat(ownershipPort.findByWalletId(w)).contains(WalletOwnership.of(w, "alice"));
    }

    @Test
    void deniedOpeningsAndUnknownWalletsHaveNoOwner() {
        String w = "wal-den-" + UUID.randomUUID();
        audit("mallory", w, "DENIED", "Wallet opened attempt refused");
        assertThat(ownershipPort.findByWalletId(w)).isEmpty();
        assertThat(ownershipPort.findByWalletId("wal-missing")).isEmpty();
        assertThat(ownershipPort.findByWalletId(null)).isEmpty();
    }

    @Test
    void walletWithTwoOpeningSubjectsFailsClosed() {
        String w = "wal-amb-" + UUID.randomUUID();
        audit("alice", w, "APPROVED", "Wallet opened (depositLinked=true)");
        audit("eve", w, "APPROVED", "Wallet opened (depositLinked=true)");
        assertThat(ownershipPort.findByWalletId(w)).isEmpty();
    }

    @Test
    void persistedOwnerSubjectIsAuthoritativeOverAuditHistory() {
        String w = "wal-bound-" + UUID.randomUUID();
        wallets.save(CbdcLedgerWallet.openOwnedAtLfi(CbdcWalletOwner.of("carol"), w, "LFI-1", null,
                CbdcWalletTier.TIER_1, "AED", BigInteger.ZERO));
        audit("alice", w, "APPROVED", "Wallet opened (depositLinked=false)");
        assertThat(ownershipPort.findByWalletId(w)).contains(WalletOwnership.of(w, "carol"));
        assertThat(ownershipPort.findByWalletId("  " + w + " ")).contains(WalletOwnership.of(w, "carol"));
    }
}
