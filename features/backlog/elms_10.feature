# Card: ELMS-10 | Story: ST-017 | UseCaseId: UC-CBDC-BACKLOG | FeatureSetId: CBDC-FS-BACKLOG | FeatureId: CBDC-F-10
# WorkflowIdPattern: /cbdc/folder-ownership-mapping/repo-hygiene-governance/mvp-1/duplicate-legacy-resolution/v01/validate-folder-ownership-mapping
@ELMS-10 @kaneo-backlog @UC-CBDC-BACKLOG @CBDC-FS-BACKLOG @CBDC-F-10
Feature: [ST-017] Resolve duplicate/legacy folder ownership mapping
  As the owner of the CBDC backlog
  I want Kaneo card ELMS-10 delivered as specified
  So that the queued card leaves the backlog with verified behaviour

  @happy
  Scenario: ELMS-10 is implemented as described
    Given the repository COPUR/enterprise-loan-management-system at main
    When the change for "[ST-017] Resolve duplicate/legacy folder ownership mapping" is applied
    Then the acceptance checks for ELMS-10 pass and a pull request to main is opened

  @negative
  Scenario: Invalid or incomplete input for ELMS-10 fails closed
    Given an input that violates the rules of "[ST-017] Resolve duplicate/legacy folder ownership mapping"
    When the change handles that input
    Then it is rejected with an explicit error and no partial state is written

  @idempotency
  Scenario: Re-running ELMS-10 does not duplicate effects
    Given the change for ELMS-10 was already applied
    When the same operation runs again
    Then the result is unchanged and no duplicate record, file or pull request is created
