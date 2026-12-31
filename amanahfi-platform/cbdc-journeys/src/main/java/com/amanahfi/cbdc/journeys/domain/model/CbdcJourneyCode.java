package com.amanahfi.cbdc.journeys.domain.model;

public enum CbdcJourneyCode {
    CB_J1("CB-J1"),
    CB_J2("CB-J2"),
    CB_J2_FUND("CB-J2-FUND"),
    CB_J3("CB-J3"),
    CB_J3_SWEEP("CB-J3-SWEEP"),
    CB_J4("CB-J4"),
    CB_J4_P2P("CB-J4-P2P"),
    MANDATE("MANDATE"),
    HITL("HITL"),
    COMPLIANCE("COMPLIANCE"),
    JISR_KZ("JISR-KZ"),
    TIMEOUT_SWEEP("TIMEOUT-SWEEP"),
    INDIA_BRIDGE("INDIA-BRIDGE"),
    MONTRAN_RTGS("MONTRAN-RTGS");

    private final String wireCode;

    CbdcJourneyCode(String wireCode) {
        this.wireCode = wireCode;
    }

    public String wireCode() {
        return wireCode;
    }

    public static CbdcJourneyCode fromWireCode(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("journeyCode is required");
        }
        String normalized = raw.trim().toUpperCase().replace('_', '-');
        for (CbdcJourneyCode code : values()) {
            if (code.wireCode.equals(normalized)) {
                return code;
            }
        }
        throw new IllegalArgumentException("Unsupported journeyCode: " + raw);
    }
}
