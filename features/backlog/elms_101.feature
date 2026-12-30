# Card: ELMS-101 | UseCaseId: UC-CBDC-BACKLOG | FeatureSetId: CBDC-FS-BACKLOG | FeatureId: CBDC-F-101
# WorkflowIdPattern: /cbdc/jisr-kazakhstan-corridor/multi-cbdc-settlement-governance/mvp-5/nbk-lead-participant/v01/settle-jisr-nbk-corridor
@ELMS-101 @kaneo-backlog @UC-CBDC-BACKLOG @CBDC-FS-BACKLOG @CBDC-F-101
Feature: [DDH] Jisr Kazakhstan corridor (NBK lead participant): multi-CBDC cross-border settlement & governance (upcoming)
  As the owner of the CBDC backlog
  I want Kaneo card ELMS-101 delivered as specified
  So that the queued card leaves the backlog with verified behaviour

  @happy
  Scenario: ELMS-101 is implemented as described
    Given the repository COPUR/enterprise-loan-management-system at main
    When the change for "[DDH] Jisr Kazakhstan corridor (NBK lead participant): multi-CBDC cross-border settlement & governance (upcoming)" is applied
    Then the acceptance checks for ELMS-101 pass and a pull request to main is opened

  @negative
  Scenario: Invalid or incomplete input for ELMS-101 fails closed
    Given an input that violates the rules of "[DDH] Jisr Kazakhstan corridor (NBK lead participant): multi-CBDC cross-border settlement & governance (upcoming)"
    When the change handles that input
    Then it is rejected with an explicit error and no partial state is written

  @idempotency
  Scenario: Re-running ELMS-101 does not duplicate effects
    Given the change for ELMS-101 was already applied
    When the same operation runs again
    Then the result is unchanged and no duplicate record, file or pull request is created
