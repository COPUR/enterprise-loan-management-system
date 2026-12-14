# Enterprise Loan Management System

A domain-driven loan lifecycle platform for regulated banking: hexagonal bounded contexts, FAPI-oriented API design, and 12-factor delivery on Java 26 and Spring Boot 4.

This repository is a brownfield reference baseline. It documents a real enterprise architecture and is not always drop-in runnable in a fresh environment.

## Overview

The system covers loan origination through servicing, payments, customer/KYC, risk, compliance, Open Finance APIs, and Sharia-compliant financing (AmanahFi / MasruFi). Bounded contexts are independent Gradle modules. A documentation hub and TOGAF ADM pack live under `docs/`.

**Current baseline:** Gradle 9.6.1, OpenJDK 26, Spring Boot 4.1.0, Spring Cloud 2025.1.2, PostgreSQL, Kafka, Redis, Kubernetes.

## Architecture

Hexagonal / DDD layers in each bounded context:

- **Domain** — aggregates, value objects, domain events, ports
- **Application** — use cases and DTO mapping
- **Infrastructure** — persistence, REST, messaging, and external adapters

Bounded contexts include `customer-context`, `loan-context`, `payment-context`, `risk-context`, `compliance-context`, `open-finance-context`, and `amanahfi-platform`. Architecture diagrams and the capability map are indexed in [DOCUMENTATION_INDEX.md](DOCUMENTATION_INDEX.md).

## How to run

**Build:**

```bash
./gradlew clean bootJar
```

**Tests:**

```bash
./gradlew test
./gradlew integrationTest
./gradlew archTest
```

**Infrastructure (local):**

```bash
docker compose -f docker-compose.yml up -d postgres redis kafka keycloak
```

**Application:**

```bash
java -jar build/libs/*.jar
```

Exact module artifact names and profiles may vary; see the docs hub if a local boot fails. CI lives in `.github/workflows/` (including `ci.yml` and CodeQL).

## Documentation

- [Documentation hub](DOCUMENTATION_INDEX.md)
- [TOGAF enterprise architecture](docs/enterprisearchitecture/README.md)
- [Component baseline (2026)](docs/migration/COMPONENT_BASELINE_2026.md)
- [Contributing](CONTRIBUTING.md)
- [Changelog](CHANGELOG.md)

License: [MIT](LICENSE)
