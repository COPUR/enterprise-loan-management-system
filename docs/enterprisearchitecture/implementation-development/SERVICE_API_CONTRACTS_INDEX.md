# Service API Contracts Index

Each bounded context service must publish an OpenAPI contract. These initial contracts are **stubs** to remove implicit coupling and enforce API‑first design.

## Contract Maturity Scale

- `Stub`: endpoint and schema skeleton exists; runtime parity is not yet complete.
- `Draft`: endpoint set is materially defined; compatibility and provider-consumer checks are being hardened.
- `Beta`: runtime-route and contract validators are green in CI.
- `Stable`: compatibility/versioning policy and backward-compatibility gates are continuously enforced.

| Bounded Context Service | OpenAPI File | Status |
| --- | --- | --- |
| Open Finance Context Service | `api/openapi/open-finance-context.yaml` | Stub |
| Payment Context Service | `api/openapi/payment-context.yaml` | Stub |
| Loan Context Service | `api/openapi/loan-context.yaml` | Stub |
| Risk Context Service | `api/openapi/risk-context.yaml` | Stub |
| Customer Context Service | `api/openapi/customer-context.yaml` | Stub |
| Compliance Context Service | `api/openapi/compliance-context.yaml` | Stub |

## Use Case Service Contracts

| Service | OpenAPI File | Status |
| --- | --- | --- |
| Confirmation of Payee Verification Service | `api/openapi/confirmation-of-payee-service.yaml` | Draft |
| Open Products Catalog Service | `api/openapi/open-products-service.yaml` | Draft |
| ATM Directory Service | `api/openapi/atm-directory-service.yaml` | Draft |
| Consent and Authorization Service | `api/openapi/consent-authorization-service.yaml` | Draft |
| Personal Financial Data Service | `api/openapi/personal-financial-data-service.yaml` | Draft |
| Business Financial Data Service | `api/openapi/business-financial-data-service.yaml` | Draft |
| Banking Metadata Enrichment Service | `api/openapi/banking-metadata-service.yaml` | Draft |

## Contract Rules
- All endpoints must be versioned (e.g., `/v1/...`).
- Authentication and token type must be explicit (Bearer/DPoP).
- Error schema must be documented and consistent.
