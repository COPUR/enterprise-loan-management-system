# Card: ELMS-64 | UseCaseId: UC-CBDC-BACKLOG | FeatureSetId: CBDC-FS-BACKLOG | FeatureId: CBDC-F-64
# WorkflowIdPattern: /cbdc/india-bilateral-bridge-poc/cross-border-cbdc-settlement/mvp-5/uae-india-rbi-corridor/v01/simulate-india-bridge-transfer
@ELMS-64 @kaneo-backlog @UC-CBDC-BACKLOG @CBDC-FS-BACKLOG @CBDC-F-64
Feature: [DDH] Bilateral CBDC bridge proof of concept with India (roadmap)
  As the owner of the CBDC backlog
  I want Kaneo card ELMS-64 delivered as specified
  So that the queued card leaves the backlog with verified behaviour

  @happy
  Scenario: ELMS-64 is implemented as described
    Given the repository COPUR/enterprise-loan-management-system at main
    When the change for "[DDH] Bilateral CBDC bridge proof of concept with India (roadmap)" is applied
    Then the acceptance checks for ELMS-64 pass and a pull request to main is opened

  @negative
  Scenario: Invalid or incomplete input for ELMS-64 fails closed
    Given an input that violates the rules of "[DDH] Bilateral CBDC bridge proof of concept with India (roadmap)"
    When the change handles that input
    Then it is rejected with an explicit error and no partial state is written

  @idempotency
  Scenario: Re-running ELMS-64 does not duplicate effects
    Given the change for ELMS-64 was already applied
    When the same operation runs again
    Then the result is unchanged and no duplicate record, file or pull request is created
