package com.enterprise.openfinance.paymentinitiation.application;

import com.enterprise.openfinance.paymentinitiation.domain.command.SubmitPaymentCommand;
import com.enterprise.openfinance.paymentinitiation.domain.event.PaymentSubmittedEvent;
import com.enterprise.openfinance.paymentinitiation.domain.exception.FundsReservationUnavailableException;
import com.enterprise.openfinance.paymentinitiation.domain.exception.IdempotencyConflictException;
import com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyScope;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentConsent;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentConsentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentInitiation;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentSettings;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.model.RiskAssessmentDecision;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.JwsSignatureValidationPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentConsentPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentEventPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentIdempotencyPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PayloadHashPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.RiskAssessmentPort;
import com.enterprise.openfinance.paymentinitiation.domain.service.PaymentStatusPolicy;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class PaymentInitiationServiceTest {

    private static final Instant NOW = Instant.parse("2026-02-09T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void shouldSubmitImmediatePaymentWhenAllValid() {
        TestConsentPort consentPort = new TestConsentPort(authorizedConsent());
        TestIdempotencyPort idempotencyPort = new TestIdempotencyPort();
        TestTransactionPort transactionPort = new TestTransactionPort();
        TestFundsReservation funds = new TestFundsReservation(true);
        TestRisk risk = new TestRisk(RiskAssessmentDecision.PASS);
        TestEventPublisher events = new TestEventPublisher();

        PaymentInitiationService service = service(
                consentPort,
                idempotencyPort,
                transactionPort,
                funds,
                risk,
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                events
        );

        PaymentResult result = service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null));

        assertThat(result.status()).isEqualTo(PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS);
        assertThat(result.idempotencyReplay()).isFalse();
        assertThat(result.paymentId()).isNotBlank();
        assertThat(transactionPort.saveCount.get()).isEqualTo(1);
        assertThat(funds.reserveCount.get()).isEqualTo(1);
        assertThat(events.publishCount.get()).isEqualTo(1);
    }

    @Test
    void shouldReturnCachedResultForIdempotentReplay() {
        TestConsentPort consentPort = new TestConsentPort(authorizedConsent());
        TestIdempotencyPort idempotencyPort = new TestIdempotencyPort();
        TestTransactionPort transactionPort = new TestTransactionPort();
        TestFundsReservation funds = new TestFundsReservation(true);

        PaymentInitiationService service = service(
                consentPort,
                idempotencyPort,
                transactionPort,
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        PaymentResult first = service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null));
        PaymentResult second = service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null));

        assertThat(first.idempotencyReplay()).isFalse();
        assertThat(second.idempotencyReplay()).isTrue();
        assertThat(second.paymentId()).isEqualTo(first.paymentId());
        assertThat(transactionPort.saveCount.get()).isEqualTo(1);
        assertThat(funds.reserveCount.get()).isEqualTo(1);
    }

    @Test
    void shouldRejectIdempotencyConflictWhenPayloadDiffers() {
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                new TestTransactionPort(),
                new TestFundsReservation(true),
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null));

        assertThatThrownBy(() -> service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"101.00\"}", null)))
                .isInstanceOf(IdempotencyConflictException.class)
                .hasMessage("Idempotency conflict");
    }

    @Test
    void shouldRejectInvalidSignature() {
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                new TestTransactionPort(),
                new TestFundsReservation(true),
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(false),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        assertThatThrownBy(() -> service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Signature Invalid");
    }

    @Test
    void shouldRejectWhenConsentBindingFails() {
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                new TestTransactionPort(),
                new TestFundsReservation(true),
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        SubmitPaymentCommand invalidAmount = new SubmitPaymentCommand(
                "TPP-001",
                "IDEMP-001",
                "CONS-001",
                new PaymentInitiation(
                        "INSTR-001",
                        "E2E-001",
                        "ACC-DEBTOR-001",
                        new BigDecimal("600.00"),
                        "AED",
                        "IBAN",
                        "AE120001000000123456789",
                        "Vendor LLC",
                        null
                ),
                "ix-001",
                "{\"amount\":\"600.00\"}",
                "detached-jws"
        );

        assertThatThrownBy(() -> service.submitPayment(invalidAmount))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Consent binding validation failed");
    }

    @Test
    void shouldRejectWhenFundsAreInsufficient() {
        TestFundsReservation funds = new TestFundsReservation(false);
        TestTransactionPort transactionPort = new TestTransactionPort();
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                transactionPort,
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        assertThatThrownBy(() -> service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Insufficient funds");
        assertThat(funds.releasedReferences).isEmpty();
        assertThat(transactionPort.saveCount.get()).isZero();
    }

    @Test
    void shouldReserveWithTppScopedIdempotencyReference() {
        TestFundsReservation funds = new TestFundsReservation(true);
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                new TestTransactionPort(),
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null));
        service.submitPayment(commandFor("TPP-002", "IDEMP-001"));

        assertThat(funds.reservedReferences).containsExactly(
                new IdempotencyScope("TPP-001", "IDEMP-001").sha256Hex(),
                new IdempotencyScope("TPP-002", "IDEMP-001").sha256Hex()
        );
        assertThat(funds.reservedReferences.getFirst())
                .as("the reference is opaque: no raw TPP or idempotency key reaches the funds provider")
                .doesNotContain("TPP-001", "IDEMP-001");
    }

    @Test
    void shouldReleaseReservationWhenPersistenceFailsAfterReserve() {
        TestFundsReservation funds = new TestFundsReservation(true);
        TestTransactionPort transactionPort = new TestTransactionPort();
        transactionPort.saveFailure = new RuntimeException("payment store unavailable");
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                transactionPort,
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        assertThatThrownBy(() -> service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null)))
                .isSameAs(transactionPort.saveFailure);
        assertThat(funds.releasedReferences).containsExactlyElementsOf(funds.reservedReferences).hasSize(1);
        assertThat(funds.calls).containsExactly("reserve", "release");
        assertThat(funds.heldReferences).isEmpty();
    }

    /**
     * The mixed-version race: the binding goes to a writer that never used this reference, so
     * the hold this attempt created is its own and is released (IdempotencyLockMixedVersionRace).
     */
    @Test
    void shouldReleaseItsOwnNewHoldWhenAnotherWriterWinsTheBinding() {
        TestFundsReservation funds = new TestFundsReservation(true);
        TestTransactionPort transactionPort = new TestTransactionPort();
        transactionPort.saveFailure = new IdempotencyConflictException();
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                transactionPort,
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        assertThatThrownBy(() -> service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null)))
                .isSameAs(transactionPort.saveFailure);
        assertThat(funds.calls).containsExactly("reserve", "release");
        assertThat(funds.heldReferences).isEmpty();
    }

    @Test
    void shouldReleaseReservationWhenIdempotencyBindingFails() {
        TestFundsReservation funds = new TestFundsReservation(true);
        TestIdempotencyPort idempotencyPort = new TestIdempotencyPort();
        idempotencyPort.saveFailure = new IdempotencyConflictException();
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                idempotencyPort,
                new TestTransactionPort(),
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        assertThatThrownBy(() -> service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null)))
                .isSameAs(idempotencyPort.saveFailure);
        assertThat(funds.releasedReferences).containsExactlyElementsOf(funds.reservedReferences).hasSize(1);
    }

    @Test
    void shouldNotReleaseAnEarlierAttemptsHoldWhenTheResubmissionConflicts() {
        TestFundsReservation funds = new TestFundsReservation(true);
        TestIdempotencyPort idempotencyPort = new TestIdempotencyPort();
        TestTransactionPort transactionPort = new TestTransactionPort();
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                idempotencyPort,
                transactionPort,
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );
        service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null));
        idempotencyPort.records.clear();
        transactionPort.saveFailure = new IdempotencyConflictException();

        assertThatThrownBy(() -> service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null)))
                .isSameAs(transactionPort.saveFailure);
        assertThat(funds.calls)
                .as("the committed payment owns the shared-reference hold, so the refused attempt never releases it")
                .containsExactly("reserve", "reserve");
        assertThat(funds.heldReferences).containsExactly(new IdempotencyScope("TPP-001", "IDEMP-001").sha256Hex());
    }

    @Test
    void shouldNotReleaseWhenReserveRejectsAReferenceHeldWithOtherParameters() {
        TestFundsReservation funds = new TestFundsReservation(true);
        funds.reserveFailure = new IllegalStateException("Funds reservation reference conflict");
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                new TestTransactionPort(),
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        assertThatThrownBy(() -> service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null)))
                .isSameAs(funds.reserveFailure);
        assertThat(funds.calls).containsExactly("reserve");
    }

    @Test
    void shouldNotReleaseWhenReserveThrows() {
        TestFundsReservation funds = new TestFundsReservation(true);
        funds.reserveFailure = new FundsReservationUnavailableException("Funds reservation is not configured");
        TestTransactionPort transactionPort = new TestTransactionPort();
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                transactionPort,
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        assertThatThrownBy(() -> service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null)))
                .isSameAs(funds.reserveFailure);
        assertThat(funds.calls)
                .as("a reserve that throws placed no hold, so there is nothing of this attempt's to release")
                .containsExactly("reserve");
        assertThat(transactionPort.saveCount.get()).isZero();
    }

    @Test
    void shouldKeepOriginalFailureWhenReleaseFails() {
        TestFundsReservation funds = new TestFundsReservation(true);
        funds.releaseFailure = new IllegalStateException("release unavailable");
        TestEventPublisher events = new TestEventPublisher();
        events.failure = new IllegalStateException("outbox unavailable");
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                new TestTransactionPort(),
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                events
        );

        assertThatThrownBy(() -> service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null)))
                .isSameAs(events.failure)
                .hasSuppressedException(funds.releaseFailure);
        assertThat(funds.calls).containsExactly("reserve", "release");
    }

    @Test
    void shouldNotReserveForPendingOrRejected() {
        TestFundsReservation pendingFunds = new TestFundsReservation(true);
        TestFundsReservation rejectedFunds = new TestFundsReservation(true);

        PaymentResult pending = service(
                new TestConsentPort(authorizedConsent()), new TestIdempotencyPort(), new TestTransactionPort(),
                pendingFunds, new TestRisk(RiskAssessmentDecision.PASS), new TestSignatureValidation(true),
                new TestPayloadHash(), new TestEventPublisher()
        ).submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", LocalDate.parse("2026-02-14")));
        PaymentResult rejected = service(
                new TestConsentPort(authorizedConsent()), new TestIdempotencyPort(), new TestTransactionPort(),
                rejectedFunds, new TestRisk(RiskAssessmentDecision.REJECT), new TestSignatureValidation(true),
                new TestPayloadHash(), new TestEventPublisher()
        ).submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null));

        assertThat(pending.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(rejected.status()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(pendingFunds.calls).isEmpty();
        assertThat(rejectedFunds.calls).isEmpty();
    }

    @Test
    void shouldUseTheTrimmedScopeForLockLookupAndBinding() {
        TestIdempotencyPort idempotencyPort = new TestIdempotencyPort();
        TestTransactionPort transactionPort = new TestTransactionPort();
        TestFundsReservation funds = new TestFundsReservation(true);
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                idempotencyPort,
                transactionPort,
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        PaymentResult first = service.submitPayment(commandFor(" TPP-001 ", " IDEMP-001 "));
        PaymentResult replay = service.submitPayment(commandFor("TPP-001", "IDEMP-001"));

        assertThat(idempotencyPort.lockedScopes).containsExactly("IDEMP-001|TPP-001", "IDEMP-001|TPP-001");
        assertThat(replay.idempotencyReplay()).isTrue();
        assertThat(replay.paymentId()).isEqualTo(first.paymentId());
        assertThat(transactionPort.saveCount.get()).isOne();
        assertThat(funds.reserveCount.get()).isOne();
    }

    @Test
    void shouldReturnPendingForFutureDatedPaymentWithoutFundsReservation() {
        TestFundsReservation funds = new TestFundsReservation(true);
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                new TestTransactionPort(),
                funds,
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        PaymentResult result = service.submitPayment(validCommand(
                "IDEMP-001",
                "{\"amount\":\"100.00\"}",
                LocalDate.parse("2026-02-10")
        ));

        assertThat(result.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(funds.reserveCount.get()).isZero();
    }

    @Test
    void shouldReturnRejectedWhenRiskEngineRejects() {
        TestFundsReservation funds = new TestFundsReservation(true);
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                new TestTransactionPort(),
                funds,
                new TestRisk(RiskAssessmentDecision.REJECT),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        PaymentResult result = service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null));

        assertThat(result.status()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(funds.reserveCount.get()).isZero();
    }

    @Test
    void shouldGetStoredPaymentStatusById() {
        TestTransactionPort transactionPort = new TestTransactionPort();
        PaymentInitiationService service = service(
                new TestConsentPort(authorizedConsent()),
                new TestIdempotencyPort(),
                transactionPort,
                new TestFundsReservation(true),
                new TestRisk(RiskAssessmentDecision.PASS),
                new TestSignatureValidation(true),
                new TestPayloadHash(),
                new TestEventPublisher()
        );

        PaymentResult created = service.submitPayment(validCommand("IDEMP-001", "{\"amount\":\"100.00\"}", null));
        Optional<PaymentTransaction> loaded = service.getPayment(created.paymentId());

        assertThat(loaded).isPresent();
        assertThat(loaded.orElseThrow().paymentId()).isEqualTo(created.paymentId());
    }

    private static PaymentInitiationService service(
            PaymentConsentPort consentPort,
            PaymentIdempotencyPort idempotencyPort,
            PaymentTransactionPort transactionPort,
            FundsReservationPort fundsReservationPort,
            RiskAssessmentPort riskAssessmentPort,
            JwsSignatureValidationPort signatureValidationPort,
            PayloadHashPort payloadHashPort,
            PaymentEventPort paymentEventPort
    ) {
        return new PaymentInitiationService(
                consentPort,
                idempotencyPort,
                transactionPort,
                fundsReservationPort,
                riskAssessmentPort,
                signatureValidationPort,
                payloadHashPort,
                paymentEventPort,
                new PaymentStatusPolicy(),
                new PaymentSettings(Duration.ofHours(24)),
                CLOCK
        );
    }

    private static SubmitPaymentCommand commandFor(String tppId, String idempotencyKey) {
        SubmitPaymentCommand template = validCommand(idempotencyKey, "{\"amount\":\"100.00\"}", null);
        return new SubmitPaymentCommand(
                tppId,
                idempotencyKey,
                template.consentId(),
                template.initiation(),
                template.interactionId(),
                template.rawPayload(),
                template.jwsSignature()
        );
    }

    private static SubmitPaymentCommand validCommand(String idempotencyKey, String payload, LocalDate executionDate) {
        return new SubmitPaymentCommand(
                "TPP-001",
                idempotencyKey,
                "CONS-001",
                new PaymentInitiation(
                        "INSTR-001",
                        "E2E-001",
                        "ACC-DEBTOR-001",
                        new BigDecimal("100.00"),
                        "AED",
                        "IBAN",
                        "AE120001000000123456789",
                        "Vendor LLC",
                        executionDate
                ),
                "ix-001",
                payload,
                "detached-jws"
        );
    }

    private static PaymentConsent authorizedConsent() {
        return new PaymentConsent(
                "CONS-001",
                PaymentConsentStatus.AUTHORIZED,
                new BigDecimal("500.00"),
                "AED",
                PaymentConsent.hashPayee("AE120001000000123456789"),
                Instant.parse("2026-12-31T00:00:00Z")
        );
    }

    private static final class TestConsentPort implements PaymentConsentPort {
        private final PaymentConsent consent;

        private TestConsentPort(PaymentConsent consent) {
            this.consent = consent;
        }

        @Override
        public Optional<PaymentConsent> findById(String consentId) {
            return Optional.ofNullable(consent != null && consent.consentId().equals(consentId) ? consent : null);
        }
    }

    private static final class TestIdempotencyPort implements PaymentIdempotencyPort {
        private final Map<String, IdempotencyRecord> records = new HashMap<>();
        private final List<String> lockedScopes = new ArrayList<>();
        private RuntimeException saveFailure;

        @Override
        public void acquireProcessingLock(String idempotencyKey, String tppId) {
            lockedScopes.add(idempotencyKey + "|" + tppId);
        }

        @Override
        public Optional<IdempotencyRecord> find(String idempotencyKey, String tppId, Instant now) {
            IdempotencyRecord record = records.get(idempotencyKey + ":" + tppId);
            if (record == null || !record.expiresAt().isAfter(now)) {
                records.remove(idempotencyKey + ":" + tppId);
                return Optional.empty();
            }
            return Optional.of(record);
        }

        @Override
        public void save(IdempotencyRecord record) {
            if (saveFailure != null) {
                throw saveFailure;
            }
            records.put(record.idempotencyKey() + ":" + record.tppId(), record);
        }
    }

    private static final class TestTransactionPort implements PaymentTransactionPort {
        private final Map<String, PaymentTransaction> data = new HashMap<>();
        private final AtomicInteger saveCount = new AtomicInteger();
        private RuntimeException saveFailure;

        @Override
        public PaymentTransaction save(PaymentTransaction transaction) {
            if (saveFailure != null) {
                throw saveFailure;
            }
            saveCount.incrementAndGet();
            data.put(transaction.paymentId(), transaction);
            return transaction;
        }

        @Override
        public Optional<PaymentTransaction> findByPaymentId(String paymentId) {
            return Optional.ofNullable(data.get(paymentId));
        }
    }

    private static final class TestFundsReservation implements FundsReservationPort {
        private final boolean allowed;
        private final AtomicInteger reserveCount = new AtomicInteger();
        private final List<String> reservedReferences = new ArrayList<>();
        private final List<String> releasedReferences = new ArrayList<>();
        private final List<String> heldReferences = new ArrayList<>();
        private final List<String> calls = new ArrayList<>();
        private RuntimeException reserveFailure;
        private RuntimeException releaseFailure;

        private TestFundsReservation(boolean allowed) {
            this.allowed = allowed;
        }

        /** Idempotent per reference, like the port contract: a held reference is reported, not re-held. */
        @Override
        public FundsReservationOutcome reserve(
                String debtorAccountId,
                BigDecimal amount,
                String currency,
                String reservationReference
        ) {
            calls.add("reserve");
            reserveCount.incrementAndGet();
            if (reserveFailure != null) {
                throw reserveFailure;
            }
            if (heldReferences.contains(reservationReference)) {
                return FundsReservationOutcome.EXISTING_HOLD;
            }
            if (!allowed) {
                return FundsReservationOutcome.INSUFFICIENT;
            }
            reservedReferences.add(reservationReference);
            heldReferences.add(reservationReference);
            return FundsReservationOutcome.NEW_HOLD;
        }

        @Override
        public boolean release(String reservationReference) {
            calls.add("release");
            releasedReferences.add(reservationReference);
            if (releaseFailure != null) {
                throw releaseFailure;
            }
            return heldReferences.remove(reservationReference);
        }
    }

    private static final class TestRisk implements RiskAssessmentPort {
        private final RiskAssessmentDecision decision;

        private TestRisk(RiskAssessmentDecision decision) {
            this.decision = decision;
        }

        @Override
        public RiskAssessmentDecision assess(PaymentInitiation initiation, String tppId) {
            return decision;
        }
    }

    private static final class TestSignatureValidation implements JwsSignatureValidationPort {
        private final boolean valid;

        private TestSignatureValidation(boolean valid) {
            this.valid = valid;
        }

        @Override
        public boolean isValid(String detachedJwsSignature, String payload) {
            return valid;
        }
    }

    private static final class TestPayloadHash implements PayloadHashPort {
        @Override
        public String hash(String payload) {
            return Integer.toHexString(payload.hashCode());
        }
    }

    private static final class TestEventPublisher implements PaymentEventPort {
        private final AtomicInteger publishCount = new AtomicInteger();
        private RuntimeException failure;

        @Override
        public void publishSubmitted(PaymentSubmittedEvent event) {
            if (failure != null) {
                throw failure;
            }
            publishCount.incrementAndGet();
        }
    }
}
