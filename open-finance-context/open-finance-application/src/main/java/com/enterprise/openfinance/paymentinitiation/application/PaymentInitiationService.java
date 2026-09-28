package com.enterprise.openfinance.paymentinitiation.application;

import com.enterprise.openfinance.paymentinitiation.domain.command.SubmitPaymentCommand;
import com.enterprise.openfinance.paymentinitiation.domain.exception.IdempotencyConflictException;
import com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyScope;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentSettings;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.port.in.PaymentInitiationUseCase;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.JwsSignatureValidationPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentConsentPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentEventPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentIdempotencyPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PayloadHashPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.RiskAssessmentPort;
import com.enterprise.openfinance.paymentinitiation.domain.service.PaymentStatusPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

@Service
public class PaymentInitiationService implements PaymentInitiationUseCase {

    private final PaymentConsentPort paymentConsentPort;
    private final PaymentIdempotencyPort paymentIdempotencyPort;
    private final PaymentTransactionPort paymentTransactionPort;
    private final FundsReservationPort fundsReservationPort;
    private final RiskAssessmentPort riskAssessmentPort;
    private final JwsSignatureValidationPort jwsSignatureValidationPort;
    private final PayloadHashPort payloadHashPort;
    private final PaymentEventPort paymentEventPort;
    private final PaymentStatusPolicy paymentStatusPolicy;
    private final PaymentSettings paymentSettings;
    private final Clock clock;

    public PaymentInitiationService(
            PaymentConsentPort paymentConsentPort,
            PaymentIdempotencyPort paymentIdempotencyPort,
            PaymentTransactionPort paymentTransactionPort,
            FundsReservationPort fundsReservationPort,
            RiskAssessmentPort riskAssessmentPort,
            JwsSignatureValidationPort jwsSignatureValidationPort,
            PayloadHashPort payloadHashPort,
            PaymentEventPort paymentEventPort,
            PaymentStatusPolicy paymentStatusPolicy,
            PaymentSettings paymentSettings,
            Clock clock
    ) {
        this.paymentConsentPort = paymentConsentPort;
        this.paymentIdempotencyPort = paymentIdempotencyPort;
        this.paymentTransactionPort = paymentTransactionPort;
        this.fundsReservationPort = fundsReservationPort;
        this.riskAssessmentPort = riskAssessmentPort;
        this.jwsSignatureValidationPort = jwsSignatureValidationPort;
        this.payloadHashPort = payloadHashPort;
        this.paymentEventPort = paymentEventPort;
        this.paymentStatusPolicy = paymentStatusPolicy;
        this.paymentSettings = paymentSettings;
        this.clock = clock;
    }

    @Override
    @Transactional
    public PaymentResult submitPayment(SubmitPaymentCommand command) {
        if (!jwsSignatureValidationPort.isValid(command.jwsSignature(), command.rawPayload())) {
            throw new IllegalArgumentException("Signature Invalid");
        }

        Instant now = Instant.now(clock);
        String requestHash = payloadHashPort.hash(command.rawPayload());
        IdempotencyScope scope = new IdempotencyScope(command.tppId(), command.idempotencyKey());

        paymentIdempotencyPort.acquireProcessingLock(scope.idempotencyKey(), scope.tppId());
        Optional<IdempotencyRecord> existingRecord = paymentIdempotencyPort.find(scope.idempotencyKey(), scope.tppId(), now);
        if (existingRecord.isPresent()) {
            IdempotencyRecord record = existingRecord.orElseThrow();
            if (!record.requestHash().equals(requestHash)) {
                throw new IdempotencyConflictException();
            }
            return record.result().asReplay();
        }

        var consent = paymentConsentPort.findById(command.consentId())
                .orElseThrow(() -> new IllegalArgumentException("Consent not found"));
        if (!consent.canInitiate(command.initiation(), now)) {
            throw new IllegalStateException("Consent binding validation failed");
        }

        LocalDate processingDate = LocalDate.now(clock);
        var riskDecision = riskAssessmentPort.assess(command.initiation(), command.tppId());
        PaymentStatus status = paymentStatusPolicy.decide(processingDate, command.initiation().requestedExecutionDate(), riskDecision);

        PaymentTransaction transaction = PaymentTransaction.create(
                command.consentId(),
                scope.tppId(),
                scope.idempotencyKey(),
                status,
                command.initiation(),
                now
        );
        if (!transaction.requiresFundsReservation()) {
            return persist(transaction, scope, requestHash, command.interactionId(), now);
        }
        return reserveAndPersist(transaction, scope, requestHash, command.interactionId(), now);
    }

    /**
     * Saga step with compensation. The hold is keyed by the TPP-scoped command key, so a retry
     * never places a second hold. Compensation undoes only this attempt's own action: a new hold
     * is released if any later step fails. An existing hold belongs to an earlier attempt of the
     * same command, possibly a committed payment whose binding this attempt then collides with,
     * and a reserve that throws placed no hold, so neither is ever released here.
     */
    private PaymentResult reserveAndPersist(
            PaymentTransaction transaction,
            IdempotencyScope scope,
            String requestHash,
            String interactionId,
            Instant now
    ) {
        String reservationReference = scope.sha256Hex();
        FundsReservationOutcome outcome = fundsReservationPort.reserve(
                transaction.debtorAccountId(),
                transaction.amount(),
                transaction.currency(),
                reservationReference
        );
        if (!outcome.isHeld()) {
            throw new IllegalStateException("Insufficient funds");
        }
        if (outcome != FundsReservationOutcome.NEW_HOLD) {
            return persist(transaction, scope, requestHash, interactionId, now);
        }
        try {
            return persist(transaction, scope, requestHash, interactionId, now);
        } catch (RuntimeException failure) {
            release(reservationReference, failure);
            throw failure;
        }
    }

    private PaymentResult persist(
            PaymentTransaction transaction,
            IdempotencyScope scope,
            String requestHash,
            String interactionId,
            Instant now
    ) {
        PaymentTransaction saved = paymentTransactionPort.save(transaction);
        paymentEventPort.publishSubmitted(saved.submittedEvent());

        PaymentResult result = PaymentResult.from(saved, interactionId);
        paymentIdempotencyPort.save(new IdempotencyRecord(
                scope.idempotencyKey(),
                scope.tppId(),
                requestHash,
                result,
                now,
                now.plus(paymentSettings.idempotencyTtl())
        ));
        return result;
    }

    private void release(String reservationReference, RuntimeException failure) {
        try {
            fundsReservationPort.release(reservationReference);
        } catch (RuntimeException releaseFailure) {
            failure.addSuppressed(releaseFailure);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PaymentTransaction> getPayment(String paymentId) {
        return paymentTransactionPort.findByPaymentId(paymentId);
    }
}
