# Enterprise Loan Management System — API & Event Contracts (`api-contracts/`)

Canonical machine-readable API and event contracts for `COPUR/enterprise-loan-management-system`, validated automatically in CI (`repository-governance` -> `tools/validation-node/test/elms-122-hygiene-contracts-locked.test.mjs`).

## Contract Index

| Contract | Spec Version | Path | BIAN Service Domain |
| --- | --- | --- | --- |
| Core Lending & FAPI 2.0 DPoP API | OpenAPI `3.1.0` | [`openapi/elms-core-lending-openapi.yaml`](openapi/elms-core-lending-openapi.yaml) | Consumer Loan, Payment Execution, Party Authentication |
| Domain & Security Audit Events | AsyncAPI `3.0.0` | [`asyncapi/elms-domain-events-asyncapi.yaml`](asyncapi/elms-domain-events-asyncapi.yaml) | Consumer Loan, Payment Execution, Security Advisory |
