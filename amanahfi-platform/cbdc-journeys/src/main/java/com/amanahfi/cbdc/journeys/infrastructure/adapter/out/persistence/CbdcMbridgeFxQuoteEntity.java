package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgeFxQuote;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_mbridge_fx_quotes",
        indexes = {
                @Index(name = "idx_cbdc_fxq_wallet_time", columnList = "wallet_id,created_at")
        }
)
public class CbdcMbridgeFxQuoteEntity {

    @Id
    @Column(name = "quote_id", length = 128)
    private String quoteId;

    @Column(name = "wallet_id", nullable = false, length = 128)
    private String walletId;

    @Column(name = "corridor", nullable = false, length = 32)
    private String corridor;

    @Column(name = "source_currency", nullable = false, length = 3)
    private String sourceCurrency;

    @Column(name = "target_currency", nullable = false, length = 3)
    private String targetCurrency;

    @Column(name = "source_amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sourceAmountMinor;

    @Column(name = "fx_rate_bps", nullable = false)
    private long fxRateBps;

    @Column(name = "target_amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger targetAmountMinor;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public static CbdcMbridgeFxQuoteEntity fromDomain(CbdcMbridgeFxQuote d) {
        CbdcMbridgeFxQuoteEntity e = new CbdcMbridgeFxQuoteEntity();
        e.quoteId = d.getQuoteId();
        e.walletId = d.getWalletId();
        e.corridor = d.getCorridor();
        e.sourceCurrency = d.getSourceCurrency();
        e.targetCurrency = d.getTargetCurrency();
        e.sourceAmountMinor = d.getSourceAmountMinor();
        e.fxRateBps = d.getFxRateBps();
        e.targetAmountMinor = d.getTargetAmountMinor();
        e.status = d.getStatus().name();
        e.createdAt = d.getCreatedAt();
        e.expiresAt = d.getExpiresAt();
        e.settledAt = d.getSettledAt();
        e.version = d.getVersion();
        return e;
    }

    public CbdcMbridgeFxQuote toDomain() {
        return new CbdcMbridgeFxQuote(
                quoteId,
                walletId,
                corridor,
                sourceCurrency,
                targetCurrency,
                sourceAmountMinor,
                fxRateBps,
                targetAmountMinor,
                CbdcMbridgeFxQuote.Status.valueOf(status),
                createdAt,
                expiresAt,
                settledAt,
                version
        );
    }
}
