package com.amanahfi.payments.acceptance.support;

import com.amanahfi.payments.cbdc.domain.CbdcMoneyFormat;
import com.amanahfi.payments.cbdc.domain.CbdcWallet;
import com.amanahfi.payments.cbdc.domain.CbdcWalletStatus;
import com.amanahfi.payments.cbdc.port.out.CbdcCachePort;
import com.amanahfi.payments.cbdc.port.out.CbdcWalletStorePort;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

public final class WalletBuilder {

    private String walletId = "W-100";
    private String ownerId = "u-100";
    private String lfiId = "lfi-demo";
    private BigInteger balanceMinor = BigInteger.ZERO;
    private CbdcWalletStatus status = CbdcWalletStatus.ACTIVE;
    private Clock clock = Clock.fixed(CbdcCucumberSpringConfiguration.FIXED_INSTANT, ZoneOffset.UTC);

    public static WalletBuilder aWallet() {
        return new WalletBuilder();
    }

    public WalletBuilder clock(Clock clock) {
        this.clock = clock;
        return this;
    }

    public WalletBuilder walletId(String walletId) {
        this.walletId = walletId;
        return this;
    }

    public WalletBuilder ownerId(String ownerId) {
        this.ownerId = ownerId;
        return this;
    }

    public WalletBuilder lfiId(String lfiId) {
        this.lfiId = lfiId;
        return this;
    }

    public WalletBuilder balance(String decimalAmount) {
        this.balanceMinor = CbdcMoneyFormat.parseMinorUnits(decimalAmount);
        return this;
    }

    public WalletBuilder status(CbdcWalletStatus status) {
        this.status = status;
        return this;
    }

    public CbdcWallet build() {
        Instant timestamp = clock.instant();
        return CbdcWallet.reconstitute(
            walletId,
            ownerId,
            lfiId,
            "AED",
            balanceMinor,
            status,
            null,
            timestamp,
            timestamp,
            null
        );
    }

    public CbdcWallet persist(CbdcWalletStorePort walletStore, CbdcCachePort cachePort) {
        CbdcWallet saved = walletStore.saveAndFlush(build());
        cachePort.putWallet(saved);
        return saved;
    }
}
