package com.bank.loan.domain;

/**
 * Collections and dunning progression actions for overdue loans (LN-13).
 */
public enum DunningAction {
    REMINDER,
    FINAL_NOTICE,
    DEFAULT_ESCALATION
}
