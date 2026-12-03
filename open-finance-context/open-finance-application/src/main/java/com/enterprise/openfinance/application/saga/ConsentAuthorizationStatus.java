package com.enterprise.openfinance.application.saga;

public enum ConsentAuthorizationStatus {
    SUCCESS,
    FAILED,
    REJECTED,
    TIMEOUT,
    AUTHORIZED,
    DENIED,
    INVALID
}
