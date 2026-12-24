# ADR-021: Amount-Bearing LoanFullyPaidEvent Contract for Asynchronous Credit Release

- **Status:** Accepted
- **Date:** 2026-12-12
- **Story / Task:** ELMS-43 (`LN-J1..J4` Nightly Journey Regression Suite)

## Context
During end-to-end `LN-J3` verification (`evt.ln.loan.fully-paid.v1` emitted from `loan-context` to `customer-context`), `CustomerCreditSaga.handleLoanFullyPaid` previously logged only a placeholder because `LoanFullyPaidEvent` lacked the principal amount required to release reserved customer credit asynchronously. Consequently, test harnesses either bypassed Kafka choreography or could not observe asynchronous credit release after full loan repayment.

## Decision
Extend `com.bank.shared.kernel.event.LoanFullyPaidEvent` and `com.bank.loan.domain.LoanFullyPaidEvent` with an optional, backward-compatible `Money releasedAmount` field:
1. Retain existing two-argument constructors (`releasedAmount = null`) so all existing producers, serialization fixtures, and consumers remain source- and payload-compatible.
2. Emit `releasedAmount = principalAmount` when a loan reaches `FULLY_PAID` inside `Loan.publishPaymentEvents`.
3. Deserialize optional `releasedAmount` in `CustomerCrossContextEventConsumer.onLoanFullyPaid` and execute `CustomerCreditSaga.handleLoanFullyPaid` to release reserved credit asynchronously via Kafka rather than synchronous cross-context calls.

## Consequences
- `loan-context` and `customer-context` communicate strictly over the versioned `evt.ln.loan.fully-paid.v1` contract without synchronous cross-context mutation calls.
- Consumers receiving legacy payloads without `releasedAmount` remain non-breaking while new payloads trigger deterministic credit release.
