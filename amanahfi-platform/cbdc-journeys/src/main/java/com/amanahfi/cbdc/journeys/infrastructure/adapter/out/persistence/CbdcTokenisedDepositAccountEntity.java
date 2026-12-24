package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_tokenised_deposit_accounts",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_tok_dep_wallet_issuer_curr",
                        columnNames = {"wallet_id", "issuer_bank_code", "currency"}
                )
        }
)
public class CbdcTokenisedDepositAccountEntity {

    @Id
    @Column(name = "token_account_id", length = 128)
    private String tokenAccountId;

    @Column(name = "wallet_id", nullable = false, length = 128)
    private String walletId;

    @Column(name = "issuer_bank_code", nullable = false, length = 64)
    private String issuerBankCode;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "tokenised_balance_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger tokenisedBalanceMinor;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public static CbdcTokenisedDepositAccountEntity fromDomain(CbdcTokenisedDepositAccount d) {
        CbdcTokenisedDepositAccountEntity e = new CbdcTokenisedDepositAccountEntity();
        e.tokenAccountId = d.getTokenAccountId();
        e.walletId = d.getWalletId();
        e.issuerBankCode = d.getIssuerBankCode();
        e.currency = d.getCurrency();
        e.tokenisedBalanceMinor = d.getTokenisedBalanceMinor();
        e.createdAt = d.getCreatedAt();
        e.updatedAt = d.getUpdatedAt();
        e.version = d.getVersion();
        return e;
    }

    public CbdcTokenisedDepositAccount toDomain() {
        return new CbdcTokenisedDepositAccount(
                tokenAccountId,
                walletId,
                issuerBankCode,
                currency,
                tokenisedBalanceMinor,
                createdAt,
                updatedAt,
                version
        );
    }
}
