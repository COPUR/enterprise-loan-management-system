package com.amanahfi.cbdc.journeys.application.iam;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;

/** Authorization denial (403) raised by the authorization port. */
public class CbdcAccessDeniedException extends CbdcJourneyDeniedException {
    public CbdcAccessDeniedException(int httpStatus, String code, String message) {
        super(httpStatus, code, message);
    }
}
