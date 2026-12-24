package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcProgrammableEscrow;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcProgrammableAndG2pUnitTest {

    @Test
    void enforcesEscrowConditionCategoryExpiryAndRefundStateTransitions() {
        Instant now = Instant.parse("2026-12-12T01:00:00Z");
        Instant exp = now.plusSeconds(3600);

        CbdcProgrammableEscrow escrow = CbdcProgrammableEscrow.createLocked(
                "ESC-1",
                "w-gov-1",
                "w-merchant-1",
                CbdcProgrammableEscrow.ProgramKind.PREPAID_VOUCHER,
                "DELIVERY_AND_MCC",
                "EDUCATION",
                BigInteger.valueOf(5_000L),
                "AED",
                now,
                exp
        );
        assertThat(escrow.getStatus()).isEqualTo(CbdcProgrammableEscrow.Status.LOCKED);

        assertThatThrownBy(() -> escrow.release(false, "EDUCATION", now.plusSeconds(60)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("escrow_condition_not_met");

        assertThatThrownBy(() -> escrow.release(true, "LUXURY", now.plusSeconds(60)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("voucher_category_mismatch");

        assertThatThrownBy(() -> escrow.release(true, "EDUCATION", exp))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("escrow_expired");

        escrow.release(true, "EDUCATION", now.plusSeconds(120));
        assertThat(escrow.getStatus()).isEqualTo(CbdcProgrammableEscrow.Status.RELEASED);

        assertThatThrownBy(() -> escrow.refund(now.plusSeconds(180)))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("escrow_already_settled");

        CbdcProgrammableEscrow refundable = CbdcProgrammableEscrow.createLocked(
                "ESC-2",
                "w-payer-1",
                "w-payee-2",
                CbdcProgrammableEscrow.ProgramKind.ESCROW,
                "MILESTONE_ORACLE",
                null,
                BigInteger.valueOf(3_000L),
                "AED",
                now,
                exp
        );
        refundable.refund(now.plusSeconds(60));
        assertThat(refundable.getStatus()).isEqualTo(CbdcProgrammableEscrow.Status.REFUNDED);

        assertThatThrownBy(() -> refundable.release(true, null, now.plusSeconds(90)))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("escrow_already_settled");

        assertThatThrownBy(() -> CbdcProgrammableEscrow.createLocked(
                "ESC-SELF", "w-1", "w-1", CbdcProgrammableEscrow.ProgramKind.ESCROW,
                "ORACLE", null, BigInteger.TEN, "AED", now, exp))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("self_transfer_not_allowed");

        assertThatThrownBy(() -> CbdcProgrammableEscrow.createLocked(
                "ESC-NOCAT", "w-1", "w-2", CbdcProgrammableEscrow.ProgramKind.PREPAID_VOUCHER,
                "MCC", null, BigInteger.TEN, "AED", now, exp))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_request");

        var res = new com.amanahfi.cbdc.journeys.domain.model.CbdcProgrammableEscrowResult(
                "ESC-1", "exec-1", "w-1", "w-2", CbdcProgrammableEscrow.ProgramKind.ESCROW,
                "ORACLE", null, BigInteger.TEN, BigInteger.ZERO, "AED",
                CbdcProgrammableEscrow.Status.LOCKED, BigInteger.TEN, BigInteger.ZERO,
                "aud-1", null, "00-1", false, now);
        assertThat(res.asReplay().idempotentReplay()).isTrue();
        var g2p = new com.amanahfi.cbdc.journeys.domain.model.CbdcG2pDisbursement.Result(
                "B-1", "exec-2", "w-1", com.amanahfi.cbdc.journeys.domain.model.CbdcG2pDisbursement.ProgramType.SALARY,
                1, BigInteger.TEN, BigInteger.ZERO, BigInteger.ZERO, "AED", "DISBURSED",
                java.util.List.of(), "aud-2", "evt-2", "00-2", false, now);
        assertThat(g2p.asReplay().idempotentReplay()).isTrue();
    }
}
