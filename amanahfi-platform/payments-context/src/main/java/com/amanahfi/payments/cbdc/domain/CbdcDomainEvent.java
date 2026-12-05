package com.amanahfi.payments.cbdc.domain;

import java.math.BigInteger;
import java.time.Instant;

public sealed interface CbdcDomainEvent {

    String eventId();

    String aggregateId();

    String eventName();

    String ceType();

    String topic();

    String mandateId();

    Instant occurredAt();

    record DigitalDirhamCreatedEvent(
        String eventId,
        String walletId,
        String ownerId,
        String lfiId,
        BigInteger balanceMinor,
        String mandateId,
        Instant occurredAt
    ) implements CbdcDomainEvent {

        @Override
        public String aggregateId() {
            return walletId;
        }

        @Override
        public String eventName() {
            return "DigitalDirhamCreatedEvent";
        }

        @Override
        public String ceType() {
            return "ae.amanahfi.cbdc.wallet.created.v1";
        }

        @Override
        public String topic() {
            return "amanahfi.cbdc.wallet.events.v1";
        }
    }

    record DigitalDirhamTransactionConfirmedEvent(
        String eventId,
        String transferId,
        String idempotencyKey,
        String fromWalletId,
        String toWalletId,
        BigInteger amountMinor,
        String mandateId,
        Instant occurredAt
    ) implements CbdcDomainEvent {

        @Override
        public String aggregateId() {
            return fromWalletId;
        }

        @Override
        public String eventName() {
            return "DigitalDirhamTransactionConfirmedEvent";
        }

        @Override
        public String ceType() {
            return "ae.amanahfi.cbdc.transfer.confirmed.v1";
        }

        @Override
        public String topic() {
            return "amanahfi.cbdc.transfer.events.v1";
        }
    }

    record DigitalDirhamFrozenEvent(
        String eventId,
        String walletId,
        String reason,
        String mandateId,
        Instant occurredAt
    ) implements CbdcDomainEvent {

        @Override
        public String aggregateId() {
            return walletId;
        }

        @Override
        public String eventName() {
            return "DigitalDirhamFrozenEvent";
        }

        @Override
        public String ceType() {
            return "ae.amanahfi.cbdc.wallet.frozen.v1";
        }

        @Override
        public String topic() {
            return "amanahfi.cbdc.wallet.events.v1";
        }
    }
}
