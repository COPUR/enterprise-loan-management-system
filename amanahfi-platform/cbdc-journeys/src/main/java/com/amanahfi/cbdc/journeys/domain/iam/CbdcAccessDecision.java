package com.amanahfi.cbdc.journeys.domain.iam;

/** Outcome of a policy decision. 401 means "step up authentication", 403 means "not permitted". */
public record CbdcAccessDecision(boolean allowed, int httpStatus, String code, String reason) {

    public static final String STEP_UP_CODE = "insufficient_user_authentication";

    public static CbdcAccessDecision allow() {
        return new CbdcAccessDecision(true, 200, "allowed", "allowed");
    }

    public static CbdcAccessDecision deny(String code, String reason) {
        return new CbdcAccessDecision(false, 403, code, reason);
    }

    public static CbdcAccessDecision stepUp(String reason) {
        return new CbdcAccessDecision(false, 401, STEP_UP_CODE, reason);
    }

    public boolean stepUpRequired() {
        return httpStatus == 401;
    }
}
