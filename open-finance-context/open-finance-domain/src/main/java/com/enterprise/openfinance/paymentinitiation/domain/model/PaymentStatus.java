package com.enterprise.openfinance.paymentinitiation.domain.model;

public enum PaymentStatus {
    PENDING("Pending"),
    ACCEPTED_SETTLEMENT_IN_PROCESS("AcceptedSettlementInProcess"),
    ACCEPTED_SETTLEMENT_COMPLETED("AcceptedSettlementCompleted"),
    REJECTED("Rejected");

    private final String apiValue;

    PaymentStatus(String apiValue) {
        this.apiValue = apiValue;
    }

    public String apiValue() {
        return apiValue;
    }
}
