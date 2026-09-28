package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import com.enterprise.openfinance.consentauthorization.domain.command.AuthorizeWithPkceCommand;
import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.command.ExchangeAuthorizationCodeCommand;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentEventType;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;
import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentManagementUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.in.PkceAuthorizationUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentEventPort;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentStore;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.OAuthException;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.model.InternalTokenSession;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.port.out.InternalTokenSessionPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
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
        "openfinance.security.oauth2.clients[0].client-id=regulated-tpp",
        "openfinance.security.oauth2.clients[0].participant-id=TPP-REGULATED",
        "openfinance.security.oauth2.clients[0].redirect-uris[0]=https://tpp.example/callback"
})
class ConsentDurabilityPostgresIntegrationTest {

    private static final ConsentRequester REGULATED_TPP = new ConsentRequester(null, "TPP-REGULATED", false, false);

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
    }

    @Autowired
    private ConsentManagementUseCase consentManagement;

    @Autowired
    private PkceAuthorizationUseCase pkceAuthorization;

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

    @BeforeEach
    void cleanDatabase() {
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

    private boolean exchange(CyclicBarrier barrier, ExchangeAuthorizationCodeCommand command) throws Exception {
        barrier.await();
        try {
            pkceAuthorization.exchange(command);
            return true;
        } catch (OAuthException exception) {
            assertThat(exception.getMessage()).contains("already been consumed");
            return false;
        }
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
}
