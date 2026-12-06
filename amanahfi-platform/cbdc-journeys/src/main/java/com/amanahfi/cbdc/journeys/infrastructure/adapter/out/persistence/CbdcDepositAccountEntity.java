package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDepositAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigInteger;

@Entity
@Table(
        name = "cbdc_deposit_accounts",
        indexes = {
                @Index(name = "idx_cbdc_deposit_lfi", columnList = "lfi_code")
        }
)
public class CbdcDepositAccountEntity {

    @Id
    @Column(name = "deposit_account_id", length = 128)
    private String depositAccountId;

    @Column(name = "lfi_code", nullable = false, length = 64)
    private String lfiCode;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "balance_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger balanceMinor;

    @Column(name = "debit_count", nullable = false)
    private long debitCount;

    @Version
    private Long version;

    protected CbdcDepositAccountEntity() {
    }

    public static CbdcDepositAccountEntity fromDomain(CbdcDepositAccount account) {
        CbdcDepositAccountEntity e = new CbdcDepositAccountEntity();
        e.depositAccountId = account.getDepositAccountId();
        e.lfiCode = account.getLfiCode();
        e.currency = account.getCurrency();
        e.balanceMinor = account.getBalanceMinor();
        e.debitCount = account.getDebitCount();
        e.version = account.getVersion();
        return e;
    }

    public CbdcDepositAccount toDomain() {
        return new CbdcDepositAccount(
                depositAccountId,
                lfiCode,
                currency,
                balanceMinor,
                debitCount,
                version
        );
    }
}
