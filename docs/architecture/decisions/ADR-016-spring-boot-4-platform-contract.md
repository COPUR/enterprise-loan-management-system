# ADR-016: Spring Boot 4 Platform Dependency Contract

## Status

Accepted - 2026-08-03

## Context

The repository targets Spring Boot 4, Spring Framework 7, Hibernate 7, and Java 25 LTS, but dependency ownership was split across convention plugins, parent modules, a version catalog, and alternate build profiles. Several bounded contexts still imported older Spring Boot BOMs. `shared-infrastructure` also exposed versionless Spring dependencies without exporting the platform constraints that resolve them. A consuming context could therefore compile the shared project and later fail while resolving its own runtime classpath.

This ambiguity is unacceptable for a regulated platform because the deployed dependency graph must be deterministic, reviewable, and reproducible across local, CI, container, Kubernetes, and OpenShift builds.

## Decision

1. Java `25` is the source, test, CI, and application runtime baseline. Gradle `9.6.1` is the build baseline.
2. Spring Boot `4.1.0` is the application dependency baseline. Its BOM owns Spring Framework `7.0.8`, Spring Data `2026.0.0` / Spring Data JPA `4.1.0`, Hibernate ORM `7.4.1.Final`, Hibernate Validator `9.1.0.Final`, Spring Security `7.1.0`, Spring Kafka `4.1.0`, Kafka clients `4.2.1`, Flyway `12.4.0`, PostgreSQL JDBC `42.7.11`, Jackson 3 `3.1.4`, JUnit `6.0.3`, and Testcontainers `2.0.5`.
3. Spring Cloud `2025.1.2` is the Boot 4.1-compatible cloud and gateway baseline. Gateway modules use the managed Spring Cloud Gateway `5.0.2` dependency set.
4. Shared infrastructure exports the Spring Boot and Spring Cloud BOMs as `api platform` constraints alongside its transitive runtime dependencies.
5. Active bounded-context parent builds, convention plugins, standalone Open Finance services, templates, compatibility builds, CI workflows, and application container images use the same Java and Boot baselines.
6. Springdoc OpenAPI `3.0.3` is used because the 3.x line supports Spring Boot 4.
7. JUnit `6.0.3` is used by Boot-facing and Spring Framework 7 integration-test modules. Pure domain and convention-plugin architecture tests remain on JUnit `5.10.5` while the ArchUnit JUnit engine depends on JUnit Platform 1.x APIs. Boot-facing modules express architecture rules through ArchUnit's engine-independent core API. Coverage thresholds remain unchanged.
8. Dependency versions managed by the selected BOMs remain versionless at declarations unless a documented compatibility exception requires an explicit constraint.
9. Bounded-context parent builds must not inject `shared-infrastructure` or Boot test starters into domain modules. Data, ACL, and gateway dependencies remain in infrastructure adapters behind domain ports.
10. The Debezium `3.6.0.Final` Kafka Connect worker is the sole Java compatibility exception. Its custom ACL/PII SMT compiles with `--release 21` because that official worker image runs Java 21; the plugin still uses Kafka Connect `4.3.1` and Jackson `2.21.4`. Application services do not inherit this exception.
11. Dependabot monitors the root build, AmanahFi gateway platform, every standalone Open Finance service, and the isolated Kafka Connect SMT build weekly.

## Consequences

Positive:

- Downstream modules resolve transitive shared dependencies with the same platform constraints.
- Local and CI builds use one dependency graph instead of a mixture of Boot 3 and Boot 4 artifacts.
- Security and software-bill-of-materials evidence is reproducible from the checked-in build definition.
- Framework migration failures surface during compilation and tests rather than deployment.
- Data adapters use the Boot-managed JPA, Hibernate, JDBC, migration, and Testcontainers stack without legacy hard pins.
- Kafka Connect can load the ACL plugin without raising the worker image's runtime requirement.

Costs:

- Spring Framework 7 API removals require source changes in affected adapters.
- Boot 4 modular starter names and test APIs must be maintained deliberately.
- Upgrading the platform baseline requires a reviewed ADR update and a full repository gate run.
- Java 25 application images and the Java 21 Connect plugin are built and scanned as distinct runtime contracts.

Rejected alternatives:

- Publishing versionless transitive dependencies without platform constraints.
- Keeping mixed Spring Boot 3 and 4 BOMs by bounded context.
- Adding explicit versions independently to every transitive dependency.
- Relaxing tests or coverage thresholds to make the migration pass.

## Verification

- Run `./gradlew --no-daemon --no-configuration-cache check`.
- Run `bash scripts/verify-open-finance-services.sh`.
- Run `bash tools/validation/validate-repo-governance.sh`.
- Resolve representative downstream test runtime classpaths that consume `shared-infrastructure`.
- Compile and test the data adapter, ACL SMT, and API gateway modules on Java 25.
- Confirm the ACL SMT artifact has Java 21 class-file compatibility before installing it into the Debezium worker.
