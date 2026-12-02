# AI Coding Agent Guidelines

## Architecture Overview

This is a **hexagonal architecture** enterprise banking system built with **Domain-Driven Design (DDD)** principles. The system is organized into **bounded contexts** as independent Gradle modules, each following a strict layered architecture:

- **Domain Layer**: Pure business logic, aggregates, value objects, domain events
- **Application Layer**: Use case implementations orchestrating domain logic  
- **Infrastructure Layer**: Adapters for external concerns (persistence, web, messaging)

### Bounded Contexts
- `customer-context`: Customer management, credit profiles
- `loan-context`: Loan origination and lifecycle
- `payment-context`: Payment processing
- `risk-context`: Risk assessment
- `compliance-context`: Regulatory compliance
- `open-finance-context`: Open banking APIs
- `amanahfi-platform`: Islamic finance modules

### Key Architectural Patterns

#### Hexagonal Architecture Structure
```
bounded-context/
├── domain/
│   ├── model/          # Aggregates, Entities, Value Objects
│   ├── event/          # Domain Events
│   ├── service/        # Domain Services
│   ├── port/
│   │   ├── in/         # Use Case Interfaces (Input Ports)
│   │   └── out/        # Repository Interfaces (Output Ports)
├── application/
│   ├── service/        # Use Case Implementations
│   ├── dto/            # Data Transfer Objects
│   └── mapper/         # Domain ↔ DTO Mapping
└── infrastructure/
    └── adapter/
        ├── in/web/     # REST Controllers
        └── out/
            ├── persistence/  # JPA Repositories & Entities
            └── external/     # External API Clients
```

#### Domain Modeling
- **Aggregates**: Pure business objects extending `AggregateRoot<ID>`
- **Value Objects**: Immutable objects like `Money`, `CustomerId`
- **Domain Events**: Published on state changes (e.g., `CustomerCreatedEvent`)
- **Business Rules**: Encapsulated in domain methods, not application services

Example domain aggregate:
```java
public class Customer extends AggregateRoot<CustomerId> {
    public void reserveCredit(Money amount) {
        if (!canBorrowAmount(amount)) {
            throw new InsufficientCreditException(customerId, amount);
        }
        this.usedCredit = this.usedCredit.add(amount);
        addDomainEvent(new CreditReservedEvent(customerId, amount));
    }
}
```

#### Repository Pattern (`ADR-0012` Aligned)
- **Domain Interfaces**: Define framework-free contracts in `domain/port/out/` (zero framework imports under `domain/**`)
- **Aggregate Write Persistence**: Prefer **Spring Data JDBC** in `infrastructure/adapter/out/persistence/` on PostgreSQL
- **Read Models & Projections**: Use **`JdbcClient`** or **jOOQ** for query/read-model projections
- **JPA/Hibernate Exception Policy**: Do not introduce JPA/Hibernate by default; use JPA only with written architectural justification, and always separate persistence entities from domain models

Example repository interface:
```java
public interface CustomerRepository {
    Customer save(Customer customer);
    Optional<Customer> findById(CustomerId customerId);
}
```

#### Use Case Pattern
- **Input Ports**: Interfaces in `domain/port/in/` defining use cases
- **Application Services**: Implement ports, orchestrate domain logic
- **Commands/Queries**: Immutable DTOs for use case inputs

## Development Workflows

### Building & Running

**Build Application:**
```bash
./gradlew clean bootJar
```

**Run Tests:**
```bash
./gradlew test                    # Unit tests
./gradlew integrationTest         # Integration tests  
./gradlew archTest               # Architecture compliance tests
./gradlew useCaseTests           # Use case tests
```

**Start Infrastructure:**
```bash
docker-compose -f docker-compose.yml up -d postgres redis kafka keycloak
```

**Run Application:**
```bash
java -jar build/libs/*.jar
```

### Testing Strategy

- **Domain Tests**: Pure unit tests for business logic (no infrastructure)
- **Integration Tests**: Test adapters with real databases via Testcontainers
- **Architecture Tests**: ArchUnit rules enforce hexagonal boundaries
- **Contract Tests**: Verify API contracts between contexts

### Code Quality Gates

- **Architecture Enforcement**: ArchUnit tests prevent domain/infrastructure mixing
- **Static Analysis**: Checkstyle, SpotBugs, SonarQube
- **Security Scanning**: OWASP dependency checks
- **Performance Testing**: Load tests for critical paths

## Project-Specific Conventions

### Package Naming
- `com.bank.{context}.domain.*` - Business logic only
- `com.bank.{context}.application.*` - Use case orchestration
- `com.bank.{context}.infrastructure.*` - External adapters

### Forbidden Practices
- **No JPA in Domain**: Domain models must be free of `@Entity`, `@Column`, etc.
- **No Spring in Domain**: No `@Service`, `@Autowired` in domain layer
- **No Business Logic in Application Services**: Logic belongs in domain aggregates
- **No Direct Infrastructure Dependencies**: Always depend on domain interfaces

### Value Object Usage
Always use domain value objects instead of primitives:
```java
// ❌ Wrong
private BigDecimal amount;

// ✅ Correct  
private Money amount;
```

### Error Handling
- **Domain Exceptions**: Business rule violations (e.g., `InsufficientCreditException`)
- **Application Exceptions**: Orchestration failures
- **Infrastructure Exceptions**: Translated to domain exceptions in adapters

### Event-Driven Architecture
- **Domain Events**: Published on aggregate state changes
- **Event Sourcing**: Considered for audit trails
- **Saga Pattern**: For distributed transactions across contexts

## Integration Points

### External Dependencies
- **Database**: PostgreSQL with JPA/Hibernate
- **Cache**: Redis for session/data caching
- **Messaging**: Kafka for event streaming
- **Identity**: Keycloak for OAuth 2.1 / FAPI 2.0
- **Monitoring**: Prometheus + Grafana
- **Security**: mTLS, DPoP, PCI-DSS compliance

### Cross-Context Communication
- **Events**: Async communication via Kafka
- **APIs**: Synchronous calls for real-time needs
- **Shared Kernel**: Common domain objects in `shared-kernel`

### Configuration Management
- **Environment Variables**: Runtime configuration (12-factor)
- **Secrets**: External vault injection, never in code/config
- **Profiles**: `production`, `docker`, `test`

## Key Files & Directories

- `docs/HEXAGONAL_ARCHITECTURE_GUARDRAILS.md` - Architecture standards
- `docs/ARCHITECTURAL_DECISIONS_EXPLANATION.md` - Design rationale
- `shared-kernel/` - Common domain infrastructure
- `customer-context/` - Example bounded context implementation
- `docker-compose.yml` - Local development infrastructure
- `build.gradle` - Root build configuration

## Getting Started

1. **Setup Infrastructure**: `docker-compose up -d`
2. **Build Project**: `./gradlew clean build`
3. **Run Tests**: `./gradlew test archTest`
4. **Start App**: `./gradlew bootRun`
5. **Explore APIs**: Check Swagger at `http://localhost:8080/swagger-ui.html`

Focus on domain modeling first - understand the business rules and aggregate boundaries before implementing infrastructure adapters.
