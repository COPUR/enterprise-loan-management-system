package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrCode;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcMerchantQrUnitTest {

    @Test
    void issuesAndVerifiesUnifiedDynamicInStoreAndStaticOnlineQrPayloads() {
        Instant now = Instant.parse("2026-12-12T00:00:00Z");
        Instant exp = now.plusSeconds(600);

        CbdcMerchantQrCode dynamicInStore = CbdcMerchantQrCode.issue(
                "QR-INSTORE-1",
                "w-merchant-1",
                "MERCH-CARREFOUR",
                CbdcMerchantQrCode.Channel.IN_STORE,
                CbdcMerchantQrCode.QrType.DYNAMIC,
                BigInteger.valueOf(12_500L),
                "AED",
                now,
                exp
        );
        var parsedDynamic = CbdcMerchantQrCode.parseAndVerify(dynamicInStore.getQrPayload());
        assertThat(parsedDynamic.qrId()).isEqualTo("QR-INSTORE-1");
        assertThat(parsedDynamic.channel()).isEqualTo(CbdcMerchantQrCode.Channel.IN_STORE);
        assertThat(parsedDynamic.qrType()).isEqualTo(CbdcMerchantQrCode.QrType.DYNAMIC);
        assertThat(parsedDynamic.amountMinor()).isEqualByComparingTo(BigInteger.valueOf(12_500L));

        assertThat(dynamicInStore.resolveAndValidatePayable(null, "AED", now.plusSeconds(30)))
                .isEqualByComparingTo(BigInteger.valueOf(12_500L));

        assertThatThrownBy(() -> dynamicInStore.resolveAndValidatePayable(BigInteger.valueOf(9_999L), "AED", now))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("qr_amount_mismatch");

        dynamicInStore.markSettled();
        assertThatThrownBy(() -> dynamicInStore.resolveAndValidatePayable(BigInteger.valueOf(12_500L), "AED", now))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("qr_already_settled");

        CbdcMerchantQrCode staticOnline = CbdcMerchantQrCode.issue(
                "QR-ONLINE-1",
                "w-merchant-1",
                "MERCH-NOON",
                CbdcMerchantQrCode.Channel.ONLINE,
                CbdcMerchantQrCode.QrType.STATIC,
                null,
                "AED",
                now,
                exp
        );
        assertThat(staticOnline.resolveAndValidatePayable(BigInteger.valueOf(5_000L), "AED", now.plusSeconds(30)))
                .isEqualByComparingTo(BigInteger.valueOf(5_000L));
        // Static online QR remains reusable across multiple checkouts
        staticOnline.markSettled();
        assertThat(staticOnline.getStatus()).isEqualTo(CbdcMerchantQrCode.Status.OPEN);
        assertThat(staticOnline.resolveAndValidatePayable(BigInteger.valueOf(6_000L), "AED", now.plusSeconds(60)))
                .isEqualByComparingTo(BigInteger.valueOf(6_000L));
    }

    @Test
    void rejectsTamperedAndExpiredQrPayloads() {
        Instant now = Instant.parse("2026-12-12T00:00:00Z");
        CbdcMerchantQrCode qr = CbdcMerchantQrCode.issue(
                "QR-EX-1",
                "w-merchant-2",
                "MERCH-DEWA",
                CbdcMerchantQrCode.Channel.ONLINE,
                CbdcMerchantQrCode.QrType.DYNAMIC,
                BigInteger.valueOf(4_500L),
                "AED",
                now,
                now.plusSeconds(120)
        );
        String tampered = qr.getQrPayload().replace("MERCH-DEWA", "MERCH-EVIL");
        assertThatThrownBy(() -> CbdcMerchantQrCode.parseAndVerify(tampered))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_qr_payload");

        assertThatThrownBy(() -> qr.resolveAndValidatePayable(BigInteger.valueOf(4_500L), "AED", now.plusSeconds(120)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("qr_expired");

        assertThatThrownBy(() -> qr.resolveAndValidatePayable(BigInteger.valueOf(4_500L), "USD", now.plusSeconds(10)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("currency_mismatch");

        CbdcMerchantQrCode staticQr = CbdcMerchantQrCode.issue(
                "QR-ST-ERR", "w-merchant-2", "MERCH-DEWA",
                CbdcMerchantQrCode.Channel.IN_STORE, CbdcMerchantQrCode.QrType.STATIC,
                null, "AED", now, now.plusSeconds(120));
        assertThatThrownBy(() -> staticQr.resolveAndValidatePayable(null, "AED", now.plusSeconds(10)))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_amount");

        assertThatThrownBy(() -> CbdcMerchantQrCode.parseAndVerify("bad"))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_qr_payload");
        assertThatThrownBy(() -> CbdcMerchantQrCode.parseAndVerify("00002016300800000000"))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_qr_payload");
        assertThatThrownBy(() -> CbdcMerchantQrCode.parseAndVerify("0002X016300800000000"))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_qr_payload");
        assertThatThrownBy(() -> CbdcMerchantQrCode.issue(
                "", "w-merchant-2", "MERCH-DEWA",
                CbdcMerchantQrCode.Channel.IN_STORE, CbdcMerchantQrCode.QrType.DYNAMIC,
                BigInteger.TEN, "AED", now, now.plusSeconds(60)))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_request");
        assertThatThrownBy(() -> CbdcMerchantQrCode.issue(
                "QR-DY-ZERO", "w-merchant-2", "MERCH-DEWA",
                CbdcMerchantQrCode.Channel.IN_STORE, CbdcMerchantQrCode.QrType.DYNAMIC,
                BigInteger.ZERO, "AED", now, now.plusSeconds(60)))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_amount");

        CbdcMerchantQrCode embeddedMarker = CbdcMerchantQrCode.issue(
                "QR-63008-EDGE", "w-merchant-2", "MERCH-63008",
                CbdcMerchantQrCode.Channel.IN_STORE, CbdcMerchantQrCode.QrType.STATIC,
                BigInteger.valueOf(2_500L), "AED", now, now.plusSeconds(120));
        assertThat(CbdcMerchantQrCode.parseAndVerify(embeddedMarker.getQrPayload()).merchantId())
                .isEqualTo("MERCH-63008");
        assertThatThrownBy(() -> CbdcMerchantQrCode.parseAndVerify(embeddedMarker.getQrPayload() + "99001A"))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_qr_payload");
    }
}
