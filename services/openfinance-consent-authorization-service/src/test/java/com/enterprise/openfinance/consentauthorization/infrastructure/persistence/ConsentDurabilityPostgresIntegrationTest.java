package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import com.enterprise.openfinance.consentauthorization.domain.command.AuthorizeWithPkceCommand;
import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.command.ExchangeAuthorizationCodeCommand;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentEventType;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.exception.OAuthError;
import com.enterprise.openfinance.consentauthorization.domain.exception.OAuthGrantException;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;
import com.enterprise.openfinance.consentauthorization.domain.model.TokenResult;
import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentExpiryUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentManagementUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.in.PkceAuthorizationUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentEventPort;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentStore;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.ConsentExceptionHandler;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ErrorResponse;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.model.InternalTokenSession;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.port.out.InternalTokenSessionPort;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Durability and atomicity on PostgreSQL through the use cases with the production profile, JPA, Flyway and the
 * transactional outbox. Runs in {@code integrationTest} (tag {@code postgres}); without Docker the container start
 * fails the build rather than skipping the class (outbox HLD section 23.2, XD-17).
 */
@Tag("postgres")
@Testcontainers
@ActiveProfiles("production")
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.default-schema=consent_authorization",
        "spring.flyway.schemas=consent_authorization",
        "openfinance.consent.persistence.mode=database",
        "openfinance.outbox.enabled=true",
        "openfinance.internal.tokens.storage=database",
        "openfinance.internal.secrets.storage=database",
        "openfinance.security.softhsm.enabled=false",
        "openfinance.internal.security.jwt-hmac-secret=${random.value}${random.value}",
        "openfinance.internal.security.internal-username=durability-internal-client",
        "openfinance.internal.security.internal-password=${random.uuid}",
        "openfinance.tenancy.tenant-id=TEST-LFI",
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://issuer.test.invalid",
        "spring.security.oauth2.resourceserver.jwt.audiences=consent-api-test",
        "openfinance.security.resource-server.required-scope=consents",
        "openfinance.security.resource-server.first-party-client-ids=consent-portal-test",
        "openfinance.security.resource-server.authorize-required-acr=urn:test:acr:sca",
        "openfinance.security.oauth2.embedded-authorization-server-enabled=true",
        // The registered clients are in databaseProperties: an indexed list binds from one property source only.
        // The tests drive the sweep themselves; a background run would race their assertions.
        "openfinance.consent.expiry-sweep.enabled=false"
})
@Import(ConsentDurabilityPostgresIntegrationTest.ClockConfiguration.class)
class ConsentDurabilityPostgresIntegrationTest {

    private static final ConsentRequester REGULATED_TPP = new ConsentRequester(null, "TPP-REGULATED", false, false);
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    /** Values at the V1 column limits: VARCHAR(120) identifiers and a VARCHAR(1000) redirect URI. */
    private static final String MAX_PARTICIPANT_ID = "P" + "p".repeat(119);
    private static final String MAX_CLIENT_ID = "c".repeat(120);
    private static final String MAX_REDIRECT_URI = "https://tpp.example/callback?q=" + "a".repeat(969);

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:15-alpine")
                    .withDatabaseName("consent_authorization")
                    .withUsername("consent_service")
                    .withPassword("consent_service_password");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("openfinance.security.oauth2.clients[0].client-id", () -> "regulated-tpp");
        registry.add("openfinance.security.oauth2.clients[0].participant-id", () -> "TPP-REGULATED");
        registry.add("openfinance.security.oauth2.clients[0].redirect-uris[0]", () -> "https://tpp.example/callback");
        registry.add("openfinance.security.oauth2.clients[1].client-id", () -> MAX_CLIENT_ID);
        registry.add("openfinance.security.oauth2.clients[1].participant-id", () -> MAX_PARTICIPANT_ID);
        registry.add("openfinance.security.oauth2.clients[1].redirect-uris[0]", () -> MAX_REDIRECT_URI);
    }

    @Autowired
    private ConsentManagementUseCase consentManagement;

    @Autowired
    private PkceAuthorizationUseCase pkceAuthorization;

    @Autowired
    private ConsentExpiryUseCase consentExpiry;

    @Autowired
    private OffsetClock clock;

    @Autowired
    private ConsentStore consentStore;

    @Autowired
    private ConsentEventPort consentEventPort;

    @Autowired
    private InternalTokenSessionPort tokenSessionPort;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void cleanDatabase() {
        clock.reset();
        jdbc.execute("TRUNCATE TABLE consent_authorization.event_outbox, "
                + "consent_authorization.authorization_code_grants, "
                + "consent_authorization.consent_scopes, "
                + "consent_authorization.consents, "
                + "consent_authorization.internal_token_sessions, "
                + "consent_authorization.internal_system_secrets CASCADE");
    }

    @Test
    void commitsConsentAndOutboxAtomicallyAndRollsBothBackOnFailure() {
        Consent committed = consentManagement.createConsent(command("CUST-ATOMIC"), REGULATED_TPP);

        assertThat(count("consents")).isOne();
        assertThat(count("event_outbox")).isOne();
        assertThat(jdbc.queryForObject(
                "select aggregate_id from consent_authorization.event_outbox where event_type = 'ConsentCreated'",
                String.class)).isEqualTo(committed.getConsentId());

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
            Consent rolledBack = Consent.create(command("CUST-ROLLBACK"), REGULATED_TPP, java.time.Clock.systemUTC());
            consentStore.save(rolledBack);
            consentEventPort.publish(ConsentLifecycleEvent.from(
                    rolledBack,
                    ConsentEventType.CREATED,
                    rolledBack.getCreatedAt()));
            throw new IllegalStateException("force transaction rollback");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(count("consents")).isOne();
        assertThat(count("event_outbox")).isOne();
    }

    @Test
    void reloadsConsentAndTokenSessionFromPostgres() {
        Consent created = consentManagement.createConsent(command("CUST-DURABLE"), REGULATED_TPP);
        consentManagement.authorizeConsent(created.getConsentId(), psu("CUST-DURABLE"));

        Consent reloaded = consentStore.findById(created.getConsentId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(ConsentStatus.AUTHORIZED);
        assertThat(reloaded.getScopes()).containsExactlyInAnyOrder("READACCOUNTS", "READBALANCES");
        assertThat(count("event_outbox")).isEqualTo(2);

        Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        InternalTokenSession session = InternalTokenSession.active(
                "jti-durable",
                "service-account",
                issuedAt,
                issuedAt.plus(15, ChronoUnit.MINUTES));
        transactions.executeWithoutResult(status -> tokenSessionPort.save(session));

        assertThat(tokenSessionPort.isActive("jti-durable", issuedAt.plusSeconds(1))).isTrue();
        transactions.executeWithoutResult(status -> tokenSessionPort.deactivate("jti-durable", issuedAt.plusSeconds(2)));
        assertThat(tokenSessionPort.isActive("jti-durable", issuedAt.plusSeconds(3))).isFalse();
    }

    @Test
    void allowsExactlyOneConcurrentAuthorizationCodeExchange() throws Exception {
        String verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        Consent consent = consentManagement.createConsent(command("CUST-CONCURRENT"), REGULATED_TPP);
        consentManagement.authorizeConsent(consent.getConsentId(), psu("CUST-CONCURRENT"));
        String code = pkceAuthorization.authorize(new AuthorizeWithPkceCommand(
                "code",
                "regulated-tpp",
                "https://tpp.example/callback",
                "ReadAccounts ReadBalances",
                "state-1",
                consent.getConsentId(),
                challenge(verifier),
                "S256")).code();

        ExchangeAuthorizationCodeCommand exchange = new ExchangeAuthorizationCodeCommand(
                "authorization_code",
                code,
                verifier,
                "regulated-tpp",
                "https://tpp.example/callback");
        CyclicBarrier startTogether = new CyclicBarrier(2);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Boolean> first = executor.submit(() -> exchange(startTogether, exchange));
            Future<Boolean> second = executor.submit(() -> exchange(startTogether, exchange));

            assertThat(java.util.List.of(first.get(), second.get())).containsExactlyInAnyOrder(true, false);
        }

        assertThat(jdbc.queryForObject(
                "select consumed from consent_authorization.authorization_code_grants where code = ?",
                Boolean.class,
                code)).isTrue();
    }

    @Test
    void concurrentReadsAtExpiryReturn200AndWriteNothing() throws Exception {
        Consent consent = consentManagement.createConsent(command("CUST-READ-EXPIRY"), REGULATED_TPP);
        consentManagement.authorizeConsent(consent.getConsentId(), psu("CUST-READ-EXPIRY"));
        moveExpiryIntoThePast(consent.getConsentId());
        long versionBefore = version(consent.getConsentId());
        int readers = 8;
        CyclicBarrier startTogether = new CyclicBarrier(readers);

        List<Future<Optional<Consent>>> reads = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int reader = 0; reader < readers; reader++) {
                reads.add(executor.submit(() -> {
                    startTogether.await();
                    return consentManagement.getConsent(consent.getConsentId(), REGULATED_TPP);
                }));
            }
            for (Future<Optional<Consent>> read : reads) {
                assertThat(read.get(30, TimeUnit.SECONDS)).isPresent();
            }
        }

        assertThat(count("event_outbox")).as("only the CREATED and AUTHORIZED facts").isEqualTo(2);
        assertThat(storedStatus(consent.getConsentId())).isEqualTo("AUTHORIZED");
        assertThat(version(consent.getConsentId())).as("reads never update the row").isEqualTo(versionBefore);
    }

    @Test
    void expiredEventIdSurvivesPostgresRoundTrip() {
        Instant expiresAtWithNanos = Instant.now().plus(1, ChronoUnit.HOURS)
                .truncatedTo(ChronoUnit.SECONDS)
                .plusNanos(123_456_789);
        Consent created = consentManagement.createConsent(new CreateConsentCommand(
                "CUST-ROUND-TRIP",
                "TPP-REGULATED",
                Set.of("ReadAccounts"),
                "Round trip",
                expiresAtWithNanos), REGULATED_TPP);

        Consent reloaded = consentStore.findById(created.getConsentId()).orElseThrow();

        assertThat(reloaded.getExpiresAt()).isEqualTo(created.getExpiresAt());
        assertThat(expiredEventId(reloaded)).isEqualTo(expiredEventId(created));
    }

    /**
     * XD-16: an authorize attempt past expiry persists EXPIRED and its deterministic ConsentExpired fact, then reports
     * the rejection; noRollbackFor keeps both. The sweep is disabled in this context, so only the authorize path can
     * have written them, and the row is read over JDBC rather than through the adapter's mapping.
     */
    @Test
    void authorizePastExpiryPersistsExpiredAndOneFactDespiteTheRejection() {
        String customerId = "CUST-AUTHORIZE-EXPIRED";
        Consent consent = consentManagement.createConsent(command(customerId), REGULATED_TPP);
        moveExpiryIntoThePast(consent.getConsentId());

        for (int attempt = 1; attempt <= 2; attempt++) {
            assertThatThrownBy(() -> consentManagement.authorizeConsent(consent.getConsentId(), psu(customerId)))
                    .isExactlyInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("expired");
        }

        assertThat(storedStatus(consent.getConsentId())).as("the EXPIRED transition is committed").isEqualTo("EXPIRED");
        Consent expired = consentStore.findById(consent.getConsentId()).orElseThrow();
        assertThat(jdbc.queryForList(
                "select id from consent_authorization.event_outbox where aggregate_id = ? "
                        + "and event_type = 'ConsentExpired'",
                java.util.UUID.class,
                consent.getConsentId()))
                .as("exactly one ConsentExpired fact, with the id derived from consentId, EXPIRED and expiresAt")
                .containsExactly(ConsentLifecycleEvent.expired(expired).eventId());
    }

    @Test
    void authorizeAndSweepRaceNeverReturns5xx() throws Exception {
        Consent consent = consentManagement.createConsent(command("CUST-SWEEP-RACE"), REGULATED_TPP);
        consentManagement.authorizeConsent(consent.getConsentId(), psu("CUST-SWEEP-RACE"));
        moveExpiryIntoThePast(consent.getConsentId());
        CountDownLatch sweeperFlushed = new CountDownLatch(1);
        CountDownLatch releaseSweeper = new CountDownLatch(1);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?> sweeper = executor.submit(() -> transactions.executeWithoutResult(status -> {
                // The expiry sweep (XD-16): claim the row FOR UPDATE SKIP LOCKED, persist EXPIRED and its
                // deterministic fact, and keep the transaction open while authorize arrives.
                List<String> claimed = jdbc.queryForList(
                        "select consent_id from consent_authorization.consents where consent_id = ? "
                                + "for update skip locked",
                        String.class,
                        consent.getConsentId());
                assertThat(claimed).containsExactly(consent.getConsentId());
                Consent expired = expiredCopy(consentStore.findById(consent.getConsentId()).orElseThrow());
                consentStore.save(expired);
                consentEventPort.publish(ConsentLifecycleEvent.from(
                        expired, ConsentEventType.EXPIRED, expired.getExpiresAt()));
                sweeperFlushed.countDown();
                await(releaseSweeper);
            }));
            await(sweeperFlushed);

            Future<?> authorize = executor.submit(() ->
                    consentManagement.authorizeConsent(consent.getConsentId(), psu("CUST-SWEEP-RACE")));
            Thread.sleep(500);
            assertThat(authorize).as("authorize waits for the sweeper's row lock").isNotDone();
            releaseSweeper.countDown();
            sweeper.get(30, TimeUnit.SECONDS);

            Throwable failure = catchThrowable(() -> authorize.get(30, TimeUnit.SECONDS));
            assertThat(failure).isInstanceOf(ExecutionException.class);
            assertThat(failure.getCause())
                    .as("an expired consent is a 409 conflict, never a lock or constraint failure (500)")
                    .isExactlyInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("expired");
        }

        assertThat(storedStatus(consent.getConsentId())).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject(
                "select count(*) from consent_authorization.event_outbox where event_type = 'ConsentExpired'",
                Long.class)).isOne();
    }

    @Test
    void duplicateOutboxEventFromConcurrentTransactionMapsToConflict() throws Exception {
        Consent expired = expiredCopy(Consent.create(command("CUST-DUPLICATE"), REGULATED_TPP, java.time.Clock.systemUTC()));
        ConsentLifecycleEvent event = ConsentLifecycleEvent.expired(expired);
        CountDownLatch firstInserted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);

        Throwable failure;
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?> first = executor.submit(() -> transactions.executeWithoutResult(status -> {
                consentEventPort.publish(event);
                firstInserted.countDown();
                await(releaseFirst);
            }));
            await(firstInserted);
            Future<?> second = executor.submit(() -> transactions.executeWithoutResult(status ->
                    consentEventPort.publish(event)));
            Thread.sleep(300);
            releaseFirst.countDown();
            first.get(30, TimeUnit.SECONDS);
            failure = catchThrowable(() -> second.get(30, TimeUnit.SECONDS));
        }

        assertThat(failure).isInstanceOf(ExecutionException.class);
        assertThat(failure.getCause()).isInstanceOf(DataIntegrityViolationException.class);
        ResponseEntity<ErrorResponse> response = new ConsentExceptionHandler().handleDataIntegrityViolation(
                (DataIntegrityViolationException) failure.getCause(), new MockHttpServletRequest());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("CONCURRENT_MODIFICATION");
        assertThat(count("event_outbox")).isOne();
    }

    /**
     * The authorization-code check holds its share lock until the caller's transaction ends, so it refuses to run
     * without one rather than taking and releasing the lock inside a transaction of its own.
     */
    @Test
    void authorizationCodeCheckRefusesToRunOutsideTheCallersTransaction() {
        Consent consent = authorizedConsent("CUST-MANDATORY-TX");
        Set<String> scopes = Set.of("READACCOUNTS");

        assertThatThrownBy(() -> consentManagement.canIssueAuthorizationCode(
                consent.getConsentId(), "TPP-REGULATED", scopes))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        Boolean insideTransaction = transactions.execute(status -> consentManagement.canIssueAuthorizationCode(
                consent.getConsentId(), "TPP-REGULATED", scopes));
        assertThat(insideTransaction).isTrue();
    }

    @Test
    void revokedConsentBlocksOutstandingAuthorizationCode() throws Exception {
        Consent consent = authorizedConsent("CUST-REVOKED-CODE");
        String code = issueCode(consent.getConsentId());

        consentManagement.revokeConsent(consent.getConsentId(), "Customer request", psu("CUST-REVOKED-CODE"));

        assertThatThrownBy(() -> pkceAuthorization.exchange(exchangeCommand(code)))
                .isInstanceOfSatisfying(OAuthGrantException.class,
                        refused -> assertThat(refused.getError()).isEqualTo(OAuthError.INVALID_GRANT));
        assertThat(consumed(code)).as("the refused code is not consumed").isFalse();
    }

    @Test
    void exchangeBlocksWhileRevokeUncommittedThenFails() throws Exception {
        Consent consent = authorizedConsent("CUST-REVOKE-FIRST");
        String code = issueCode(consent.getConsentId());
        CountDownLatch revokeFlushed = new CountDownLatch(1);
        CountDownLatch releaseRevoke = new CountDownLatch(1);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                Future<?> revoke = executor.submit(() -> transactions.executeWithoutResult(status -> {
                    // T1: the REVOKED row is written but not committed.
                    consentManagement.revokeConsent(consent.getConsentId(), "Customer request", psu("CUST-REVOKE-FIRST"));
                    entityManager.flush();
                    revokeFlushed.countDown();
                    await(releaseRevoke);
                }));
                await(revokeFlushed);

                Future<TokenResult> exchange = executor.submit(() -> pkceAuthorization.exchange(exchangeCommand(code)));
                assertBlockedOnRowLock(exchange, "the exchange waits for the uncommitted revoke");

                releaseRevoke.countDown();
                revoke.get(30, TimeUnit.SECONDS);
                Throwable failure = catchThrowable(() -> exchange.get(30, TimeUnit.SECONDS));

                assertThat(failure).isInstanceOf(ExecutionException.class);
                assertThat(failure.getCause()).isInstanceOfSatisfying(OAuthGrantException.class,
                        refused -> assertThat(refused.getError()).isEqualTo(OAuthError.INVALID_GRANT));
            } finally {
                releaseRevoke.countDown();
            }
        }

        assertThat(storedStatus(consent.getConsentId())).isEqualTo("REVOKED");
        assertThat(consumed(code)).isFalse();
    }

    @Test
    void revokeBlocksWhileExchangeHoldsShareLock() throws Exception {
        Consent consent = authorizedConsent("CUST-EXCHANGE-FIRST");
        String code = issueCode(consent.getConsentId());
        CountDownLatch exchanged = new CountDownLatch(1);
        CountDownLatch releaseExchange = new CountDownLatch(1);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                Future<TokenResult> exchange = executor.submit(() -> transactions.execute(status -> {
                    // T2: the exchange has passed its consent check and its transaction is still open.
                    TokenResult token = pkceAuthorization.exchange(exchangeCommand(code));
                    exchanged.countDown();
                    await(releaseExchange);
                    return token;
                }));
                await(exchanged);

                Future<Optional<Consent>> revoke = executor.submit(() -> consentManagement.revokeConsent(
                        consent.getConsentId(), "Customer request", psu("CUST-EXCHANGE-FIRST")));
                assertBlockedOnRowLock(revoke, "the revoke waits for the exchange's share lock on the consent");

                releaseExchange.countDown();
                assertThat(exchange.get(30, TimeUnit.SECONDS).accessToken()).isNotBlank();
                assertThat(revoke.get(30, TimeUnit.SECONDS)).map(Consent::getStatus).contains(ConsentStatus.REVOKED);
            } finally {
                releaseExchange.countDown();
            }
        }

        assertThat(consumed(code)).isTrue();
        assertThat(storedStatus(consent.getConsentId())).isEqualTo("REVOKED");
    }

    @Test
    void twoConcurrentSweepersExpireEachConsentOnceWithOneOutboxRow() throws Exception {
        List<String> due = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            String customerId = "CUST-SWEEP-" + index;
            Consent consent = consentManagement.createConsent(command(customerId), REGULATED_TPP);
            if (index % 2 == 0) {
                consentManagement.authorizeConsent(consent.getConsentId(), psu(customerId));
            }
            due.add(consent.getConsentId());
        }
        Consent revoked = authorizedConsent("CUST-SWEEP-REVOKED");
        consentManagement.revokeConsent(revoked.getConsentId(), "Customer request", psu("CUST-SWEEP-REVOKED"));
        Consent future = consentManagement.createConsent(new CreateConsentCommand(
                "CUST-SWEEP-FUTURE",
                "TPP-REGULATED",
                Set.of("ReadAccounts"),
                "Regulated account access",
                clock.instant().plus(3, ChronoUnit.HOURS)), REGULATED_TPP);
        clock.advance(Duration.ofHours(2));
        CyclicBarrier startTogether = new CyclicBarrier(2);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Integer> first = executor.submit(() -> sweepUntilNothingDue(startTogether));
            Future<Integer> second = executor.submit(() -> sweepUntilNothingDue(startTogether));

            assertThat(first.get(60, TimeUnit.SECONDS) + second.get(60, TimeUnit.SECONDS)).isEqualTo(20);
        }

        assertThat(jdbc.queryForList(
                "select consent_id from consent_authorization.consents where status = 'EXPIRED'", String.class))
                .containsExactlyInAnyOrderElementsOf(due);
        assertThat(jdbc.queryForList(
                "select aggregate_id from consent_authorization.event_outbox where event_type = 'ConsentExpired'",
                String.class))
                .as("exactly one ConsentExpired fact per consent")
                .containsExactlyInAnyOrderElementsOf(due);
        assertThat(jdbc.queryForObject(
                "select count(*) from consent_authorization.event_outbox o "
                        + "join consent_authorization.consents c on c.consent_id = o.aggregate_id "
                        + "where o.event_type = 'ConsentExpired' and o.occurred_at = c.expires_at",
                Long.class))
                .as("occurredAt is the expiry instant")
                .isEqualTo(20);
        assertThat(storedStatus(revoked.getConsentId())).isEqualTo("REVOKED");
        assertThat(storedStatus(future.getConsentId())).isEqualTo("PENDING");
        assertThat(consentExpiry.expireNextDueConsent()).as("a later run finds nothing due").isFalse();
    }

    /**
     * The domain bounds match the V1 columns: values at every limit commit on PostgreSQL (UAE-C30), so the only
     * way past a limit is the 400 the commands raise before persistence.
     */
    @Test
    void maximumLengthValuesPersistOnPostgres() throws Exception {
        String customerId = "C" + "u".repeat(119);
        ConsentRequester maxTpp = new ConsentRequester(null, MAX_PARTICIPANT_ID, false, false);
        Consent consent = consentManagement.createConsent(new CreateConsentCommand(
                customerId,
                MAX_PARTICIPANT_ID,
                Set.of("ReadAccounts"),
                "p".repeat(500),
                Instant.now().plus(1, ChronoUnit.HOURS)), maxTpp);
        consentManagement.authorizeConsent(consent.getConsentId(), psu(customerId));
        String code = pkceAuthorization.authorize(new AuthorizeWithPkceCommand(
                "code",
                MAX_CLIENT_ID,
                MAX_REDIRECT_URI,
                "ReadAccounts",
                "state-1",
                consent.getConsentId(),
                challenge(VERIFIER),
                "S256")).code();
        consentManagement.revokeConsent(consent.getConsentId(), "r".repeat(500), maxTpp);

        Map<String, Object> stored = jdbc.queryForMap(
                "select customer_id, participant_id, purpose, revocation_reason, status "
                        + "from consent_authorization.consents where consent_id = ?",
                consent.getConsentId());
        assertThat((String) stored.get("customer_id")).hasSize(120);
        assertThat((String) stored.get("participant_id")).hasSize(120);
        assertThat((String) stored.get("purpose")).hasSize(500);
        assertThat((String) stored.get("revocation_reason")).hasSize(500);
        assertThat(stored.get("status")).isEqualTo("REVOKED");
        Map<String, Object> grant = jdbc.queryForMap(
                "select client_id, redirect_uri from consent_authorization.authorization_code_grants where code = ?",
                code);
        assertThat((String) grant.get("client_id")).hasSize(120);
        assertThat((String) grant.get("redirect_uri")).isEqualTo(MAX_REDIRECT_URI).hasSize(1000);
        assertThat(count("event_outbox")).as("CREATED, AUTHORIZED and REVOKED").isEqualTo(3);
    }

    @Test
    void flywayV2IndexExists() {
        String definition = jdbc.queryForObject(
                "select indexdef from pg_indexes "
                        + "where schemaname = 'consent_authorization' and indexname = 'idx_consents_due_expiry'",
                String.class);

        assertThat(definition).contains("(expires_at)", "WHERE", "PENDING", "AUTHORIZED");
        assertThat(jdbc.queryForObject(
                "select success from consent_authorization.flyway_schema_history where version = '2'",
                Boolean.class)).isTrue();
    }

    private void moveExpiryIntoThePast(String consentId) {
        Instant now = Instant.now();
        jdbc.update("update consent_authorization.consents set created_at = ?, expires_at = ? where consent_id = ?",
                Timestamp.from(now.minus(2, ChronoUnit.HOURS)),
                Timestamp.from(now.minusSeconds(1)),
                consentId);
    }

    private static Consent expiredCopy(Consent consent) {
        return Consent.restore(
                consent.getConsentId(),
                consent.getCustomerId(),
                consent.getParticipantId(),
                consent.getScopes(),
                consent.getPurpose(),
                consent.getCreatedAt(),
                consent.getExpiresAt(),
                ConsentStatus.EXPIRED,
                consent.getAuthorizedAt(),
                consent.getRevokedAt(),
                consent.getRevocationReason());
    }

    private static java.util.UUID expiredEventId(Consent consent) {
        return ConsentLifecycleEvent.from(consent, ConsentEventType.EXPIRED, consent.getExpiresAt()).eventId();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private String storedStatus(String consentId) {
        return jdbc.queryForObject(
                "select status from consent_authorization.consents where consent_id = ?", String.class, consentId);
    }

    private long version(String consentId) {
        Long version = jdbc.queryForObject(
                "select version from consent_authorization.consents where consent_id = ?", Long.class, consentId);
        return version == null ? -1 : version;
    }

    private boolean exchange(CyclicBarrier barrier, ExchangeAuthorizationCodeCommand command) throws Exception {
        barrier.await();
        try {
            pkceAuthorization.exchange(command);
            return true;
        } catch (OAuthGrantException exception) {
            assertThat(exception.getMessage()).contains("already been consumed");
            return false;
        }
    }

    private int sweepUntilNothingDue(CyclicBarrier startTogether) throws Exception {
        startTogether.await();
        int expired = 0;
        while (consentExpiry.expireNextDueConsent()) {
            expired++;
        }
        return expired;
    }

    private Consent authorizedConsent(String customerId) {
        Consent consent = consentManagement.createConsent(command(customerId), REGULATED_TPP);
        consentManagement.authorizeConsent(consent.getConsentId(), psu(customerId));
        return consent;
    }

    private String issueCode(String consentId) throws Exception {
        return pkceAuthorization.authorize(new AuthorizeWithPkceCommand(
                "code",
                "regulated-tpp",
                "https://tpp.example/callback",
                "ReadAccounts ReadBalances",
                "state-1",
                consentId,
                challenge(VERIFIER),
                "S256")).code();
    }

    private static ExchangeAuthorizationCodeCommand exchangeCommand(String code) {
        return new ExchangeAuthorizationCodeCommand(
                "authorization_code", code, VERIFIER, "regulated-tpp", "https://tpp.example/callback");
    }

    private boolean consumed(String code) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select consumed from consent_authorization.authorization_code_grants where code = ?",
                Boolean.class,
                code));
    }

    /**
     * Waits until the task is parked on a PostgreSQL lock (or finishes), then requires it to still be blocked
     * 500 ms later, so the assertion rests on {@code pg_locks} rather than on timing alone.
     */
    private void assertBlockedOnRowLock(Future<?> task, String description) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!task.isDone() && waitingLocks() == 0 && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        Thread.sleep(500);
        assertThat(task).as(description).isNotDone();
        assertThat(waitingLocks()).as(description + " (pg_locks)").isPositive();
    }

    private long waitingLocks() {
        Long waiting = jdbc.queryForObject("select count(*) from pg_locks where not granted", Long.class);
        return waiting == null ? 0 : waiting;
    }

    private static ConsentRequester psu(String customerId) {
        return new ConsentRequester(customerId, "consent-portal-test", true, true);
    }

    private static CreateConsentCommand command(String customerId) {
        return new CreateConsentCommand(
                customerId,
                "TPP-REGULATED",
                Set.of("ReadAccounts", "ReadBalances"),
                "Regulated account access",
                Instant.now().plus(1, ChronoUnit.HOURS));
    }

    private static String challenge(String verifier) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(verifier.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }

    private long count(String table) {
        Long count = jdbc.queryForObject(
                "select count(*) from consent_authorization." + table,
                Long.class);
        return count == null ? 0 : count;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        @Primary
        OffsetClock offsetClock() {
            return new OffsetClock();
        }
    }

    /**
     * System time plus an offset the test can move forward, so consents are created at T and swept after T + 2h
     * without sleeping (the V1 check constraint requires expires_at after created_at).
     */
    static final class OffsetClock extends Clock {
        private final AtomicReference<Duration> offset = new AtomicReference<>(Duration.ZERO);

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.now().plus(offset.get());
        }

        void advance(Duration duration) {
            offset.updateAndGet(current -> current.plus(duration));
        }

        void reset() {
            offset.set(Duration.ZERO);
        }
    }
}
