package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcProgrammableEscrow;

import java.util.Optional;

public interface CbdcProgrammableEscrowRepository {
    CbdcProgrammableEscrow save(CbdcProgrammableEscrow escrow);
    Optional<CbdcProgrammableEscrow> findById(String escrowId);
    Optional<CbdcProgrammableEscrow> findByIdForUpdate(String escrowId);
}
