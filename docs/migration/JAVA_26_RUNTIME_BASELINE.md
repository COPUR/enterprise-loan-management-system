# Java 26 Runtime Baseline

## Decision

Java 26 is the repository build and service runtime baseline. Gradle 9.6.1 is
the governed wrapper version. Gradle 9.4 introduced Java 26 support; 9.6.1
retains that support and supplies the current stable build fixes.

This decision covers:

- root and bounded-context Gradle compilation;
- extracted Open Finance Spring Boot services;
- CI, CodeQL, release, and microservice pipeline templates;
- application OCI runtime images; and
- local development through `.java-version`.

## Compatibility Exception

The Kafka Connect Open Finance SMT is compiled by the Java 26 toolchain with
`--release 21`. Its bytecode runs inside the Debezium Kafka Connect worker,
whose JVM lifecycle is controlled independently. Raising that bytecode target
requires a separately tested Connect worker upgrade and is not part of the
application runtime migration.

## Operational Controls

- Treat Java 26 as a feature release, not an LTS release.
- Apply CPU, memory, latency, GC, and virtual-thread regression gates before
  promoting each service environment.
- Rebuild OCI images for every Java 26 CPU/security update; do not rely on a
  mutable tag alone for production provenance.
- Retain SBOM, image digest, test, coverage, and rollback evidence per service.
- Roll back by service image digest. Do not mix Java 26-compiled application
  artifacts with an older application JVM.

## Verification

Run with a Java 26 JDK:

```bash
java -version
./gradlew --version
./gradlew --no-daemon clean check
bash scripts/verify-open-finance-k8s-ocp.sh
bash scripts/verify-open-finance-services.sh
```

Coverage thresholds, architecture checks, outbox/inbox guarantees, contract
tests, and security gates remain unchanged by this runtime migration.

The complete framework, data, integration, and container matrix is maintained
in `COMPONENT_BASELINE_2026.md`.
