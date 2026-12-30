@UC-ELMS-02 @ELMS-FS-DEP-01 @ELMS-F-DEP-05 @ELMS-118 @mvp-1
Feature: Enterprise ELMS Dependency Modernization & Catalog Convergence (ELMS-118)
  As a Platform Engineering and Security team
  I want to converge gradle/libs.versions.toml, amanahfi-platform, and all modules to Spring Boot 4.2.1, Spring Cloud 2025.1.6, Kafka 4.4.0, Flyway 13.15.0, Springdoc 3.3.1, and Gradle 9.9.4 on Java 25 LTS
  So that Dependabot lines and critical/high CVEs are converged cleanly while every version change passes RULE-GATE-04

  # WorkflowIdPattern: /lend/enterprise-elms-dep/dependency-modernization/mvp-1/ent-elms-upgrades/v01/converge-catalog

  Background:
    Given the locked test tools/validation-node/test/elms-118-dep-upgrades-locked.test.mjs is committed read-only (chmod 444) before any catalog or build edits
    And parked ELMS-99 scope is left untouched

  Scenario: Version catalog and Gradle wrappers converge to Spring Boot 4.2.1 and Gradle 9.9.4 on Java 25 LTS
    When gradle/libs.versions.toml and both gradle-wrapper.properties files are validated
    Then Spring Boot 4.2.1, Spring Cloud 2025.1.6, Kafka 4.4.0, Spring Kafka 4.2.1, Flyway 13.15.0, Jackson 2.23.1, Guava 33.8.0-jre, Rest-Assured 7.0.0, and Gradle 9.9.4 are declared

  Scenario: Every version upgrade passes the RULE-GATE-04 feature-adoption gate
    When docs/audit/ELMS-118-FEATURE-ADOPTION.md is inspected
    Then every upgraded library records its release-notes diff and adoption or no-adoption decision
