@lend @adm @mvp @p0 @regression @UC-ELMS-05 @ELMS-129
Feature: Enterprise ELMS Golden Principles v4.0 BLOCKER and CRITICAL fixes
  As the lending architect
  I want all Golden Principles v4.0 BLOCKER and CRITICAL findings from ELMS-116 remediated
  So that monetary math uses BigDecimal, JPA disables open-in-view, and all Dockerfiles use digest-pinned non-root Java 25 LTS runtimes

  Scenario: Monetary calculations use exact BigDecimal semantics without floating-point arithmetic
    Given HsaApiAdapter and OpenFinanceLoanController handle monetary amounts
    When extractZakatAmount and loan calculations execute
    Then BigDecimal with explicit RoundingMode is used with zero double or Double monetary arithmetic

  Scenario: Bounded-context JPA services disable open-in-view and Dockerfiles enforce digest-pinned non-root Java 25 LTS
    Given all bounded-context application.yml files and service Dockerfiles
    When the Golden Principles compliance suite runs
    Then spring.jpa.open-in-view is set to false
    And every target Dockerfile pins its base image with @sha256: and runs as a non-root USER
