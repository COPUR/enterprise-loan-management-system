package com.amanahfi.cbdc.journeys.domain.model;

public enum CbdcJourneyCode {
    CB_J1("CB-J1"),
    CB_J2("CB-J2"),
    CB_J2_FUND("CB-J2-FUND"),
    CB_J3("CB-J3"),
    CB_J3_SWEEP("CB-J3-SWEEP"),
    CB_J4("CB-J4"),
    CB_J4_P2P("CB-J4-P2P"),
    CB_05("CB-05"),
    CB_06("CB-06"),
    CB_07("CB-07"),
    CB_08("CB-08"),
    CB_09("CB-09"),
    CB_10("CB-10"),
    CB_11("CB-11"),
    CB_13("CB-13"),
    CB_14("CB-14"),
    CB_15("CB-15"),
    CB_16("CB-16"),
    CB_17("CB-17"),
    MANDATE("MANDATE"),
    HITL("HITL"),
    COMPLIANCE("COMPLIANCE");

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
