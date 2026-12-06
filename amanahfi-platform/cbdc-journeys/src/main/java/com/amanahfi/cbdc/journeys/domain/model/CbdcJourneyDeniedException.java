package com.amanahfi.cbdc.journeys.domain.model;

public class CbdcJourneyDeniedException extends CbdcJourneyException {

    public CbdcJourneyDeniedException(int httpStatus, String code, String message) {
        super(httpStatus, code, message);
    }
}
