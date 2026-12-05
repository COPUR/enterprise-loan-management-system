package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Set;

public class CbdcJourneyMandate {

    public enum Status {
        ACTIVE,
        REVOKED,
        EXPIRED
    }

    private final String mandateId;
    private final String agentId;
    private final String holderWalletId;
    private Status status;
    private final String currency;
    private final BigInteger perTxCapMinor;
    private final BigInteger dailyCapMinor;
    private BigInteger dailySpentMinor;
    private LocalDate dailyWindowUtcDate;
    private final BigInteger hitlThresholdMinor;
    private final Set<CbdcJourneyCode> allowedJourneys;
    private final Set<String> allowedCounterparties;
    private final Set<String> allowedCorridors;
    private final Instant expiresAt;
    private Instant revokedAt;
    private String revocationReason;
    private Long version;

    public CbdcJourneyMandate(
            String mandateId,
            String agentId,
            String holderWalletId,
            Status status,
            String currency,
            BigInteger perTxCapMinor,
            BigInteger dailyCapMinor,
            BigInteger dailySpentMinor,
            LocalDate dailyWindowUtcDate,
            BigInteger hitlThresholdMinor,
            Set<CbdcJourneyCode> allowedJourneys,
            Set<String> allowedCounterparties,
            Set<String> allowedCorridors,
            Instant expiresAt,
            Instant revokedAt,
            String revocationReason,
            Long version
    ) {
        this.mandateId = mandateId;
        this.agentId = agentId;
        this.holderWalletId = holderWalletId;
        this.status = status;
        this.currency = currency;
        this.perTxCapMinor = perTxCapMinor;
        this.dailyCapMinor = dailyCapMinor;
        this.dailySpentMinor = dailySpentMinor;
        this.dailyWindowUtcDate = dailyWindowUtcDate;
        this.hitlThresholdMinor = hitlThresholdMinor;
        this.allowedJourneys = Set.copyOf(allowedJourneys);
        this.allowedCounterparties = Set.copyOf(allowedCounterparties);
        this.allowedCorridors = Set.copyOf(allowedCorridors);
        this.expiresAt = expiresAt;
        this.revokedAt = revokedAt;
        this.revocationReason = revocationReason;
        this.version = version;
    }

    public Status effectiveStatus(Instant now) {
        if (status == Status.REVOKED) {
            return Status.REVOKED;
        }
        if (!now.isBefore(expiresAt)) {
            return Status.EXPIRED;
        }
        return status;
    }

    public void assertOwnedBy(String callerSubject) {
        if (callerSubject == null || !callerSubject.equals(this.agentId)) {
            throw new CbdcJourneyDeniedException(403, "mandate_ownership_violation",
                    "Authenticated caller does not own CBDC mandate");
        }
    }

    public void assertWalletMatches(String walletId) {
        if (walletId == null || !this.holderWalletId.equals(walletId)) {
            throw new CbdcJourneyDeniedException(422, "wallet_not_bound_to_mandate",
                    "Wallet does not match mandate holderWalletId: " + walletId);
        }
    }

    public void assertCurrencyMatches(String requestCurrency) {
        if (requestCurrency == null || !this.currency.equalsIgnoreCase(requestCurrency)) {
            throw new CbdcJourneyDeniedException(422, "currency_mismatch",
                    "Request currency " + requestCurrency + " does not match mandate currency " + this.currency);
        }
    }

    public void assertActiveStatus(Instant now) {
        Status eff = effectiveStatus(now);
        if (eff == Status.REVOKED) {
            throw new CbdcJourneyDeniedException(422, "mandate_revoked", "CBDC agent mandate is revoked");
        }
        if (eff == Status.EXPIRED) {
            throw new CbdcJourneyDeniedException(422, "mandate_expired", "CBDC agent mandate is expired");
        }
    }

    public void assertCounterpartyAllowed(String targetCounterparty) {
        if (targetCounterparty != null && !allowedCounterparties.contains("*")
                && !allowedCounterparties.contains(targetCounterparty)) {
            throw new CbdcJourneyDeniedException(422, "counterparty_not_allowed",
                    "Counterparty not on mandate allow-list: " + targetCounterparty);
        }
    }

    public void assertUsable(
            CbdcJourneyCode journeyCode,
            String targetCounterparty,
            String corridor,
            BigInteger amountMinor,
            Instant now
    ) {
        assertActiveStatus(now);
        if (!allowedJourneys.contains(journeyCode)) {
            throw new CbdcJourneyDeniedException(422, "journey_not_in_mandate_scope",
                    "Mandate does not permit journey " + journeyCode.wireCode());
        }
        assertCounterpartyAllowed(targetCounterparty);
        if (corridor != null && !allowedCorridors.contains("*")
                && !allowedCorridors.contains(corridor)) {
            throw new CbdcJourneyDeniedException(422, "corridor_not_allowed",
                    "Corridor not on mandate allow-list: " + corridor);
        }
        rollDailyWindow(now);
        if (amountMinor != null && amountMinor.compareTo(BigInteger.ZERO) > 0) {
            if (amountMinor.compareTo(perTxCapMinor) > 0) {
                throw new CbdcJourneyDeniedException(422, "per_tx_cap_exceeded",
                        "Amount exceeds mandate perTxCapMinor");
            }
            if (dailySpentMinor.add(amountMinor).compareTo(dailyCapMinor) > 0) {
                throw new CbdcJourneyDeniedException(422, "daily_cap_exceeded",
                        "Amount exceeds mandate dailyCapMinor");
            }
        }
    }

    public void consumeDailySpend(BigInteger amountMinor, Instant now) {
        rollDailyWindow(now);
        dailySpentMinor = dailySpentMinor.add(amountMinor);
    }

    public boolean requiresHitl(BigInteger amountMinor) {
        return amountMinor != null && amountMinor.compareTo(hitlThresholdMinor) > 0;
    }

    public void revoke(String reason, Instant now) {
        if (this.status == Status.REVOKED) {
            throw new CbdcJourneyDeniedException(409, "mandate_already_revoked",
                    "CBDC agent mandate is already revoked");
        }
        this.status = Status.REVOKED;
        this.revokedAt = now;
        this.revocationReason = reason;
    }

    private void rollDailyWindow(Instant now) {
        LocalDate today = now.atZone(ZoneOffset.UTC).toLocalDate();
        if (!today.equals(dailyWindowUtcDate)) {
            this.dailyWindowUtcDate = today;
            this.dailySpentMinor = BigInteger.ZERO;
        }
    }

    public String getMandateId() { return mandateId; }
    public String getAgentId() { return agentId; }
    public String getHolderWalletId() { return holderWalletId; }
    public Status getStatus() { return status; }
    public String getCurrency() { return currency; }
    public BigInteger getPerTxCapMinor() { return perTxCapMinor; }
    public BigInteger getDailyCapMinor() { return dailyCapMinor; }
    public BigInteger getDailySpentMinor() { return dailySpentMinor; }
    public LocalDate getDailyWindowUtcDate() { return dailyWindowUtcDate; }
    public BigInteger getHitlThresholdMinor() { return hitlThresholdMinor; }
    public Set<CbdcJourneyCode> getAllowedJourneys() { return allowedJourneys; }
    public Set<String> getAllowedCounterparties() { return allowedCounterparties; }
    public Set<String> getAllowedCorridors() { return allowedCorridors; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public String getRevocationReason() { return revocationReason; }
    public Long getVersion() { return version; }
}
