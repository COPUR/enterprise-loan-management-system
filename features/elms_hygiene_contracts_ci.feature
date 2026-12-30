# Card: ELMS-180 | FeatureSetId: ELMS-FS-180 | FeatureId: ELMS-F-180
@ELMS-180 @UC-ELMS-180 @ELMS-FS-180 @ELMS-F-180
Feature: Fix Build and Test CI failure on PR #210 (ELMS-122 hygiene, API contracts, README)
  As the owner
  I want PR #210 on enterprise-loan-management-system to pass Build and Test CI cleanly
  So that the repository hygiene, canonical OpenAPI/AsyncAPI contracts, and README showcase can merge

  Scenario: Build and Test passes cleanly
    Given PR #210 currently fails Build and Test
    When the root cause is fixed with red-first TDD
    Then Build and Test and all contract/coverage checks pass
    And zero tests are deleted or skipped

  Scenario: API contracts remain valid
    Given canonical OpenAPI 3.1 and AsyncAPI 3.0 files are checked
    When contract validation runs
    Then all schemas validate cleanly
    And compatibility checks pass

  Scenario: ELMS-99 scope remains untouched
    Given PR #210 is updated
    When the diff is inspected
    Then no ELMS-99 audit files are modified
    And PR #210 remains clean against master
