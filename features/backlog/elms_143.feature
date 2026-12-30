# Card: ELMS-143 | UseCaseId: UC-CB-03 | FeatureSetId: ELMS-FS-23 | FeatureId: ELMS-F23
# Backlog Mapping: UseCaseId=UC-CBDC-BACKLOG | FeatureSetId=CBDC-FS-BACKLOG | FeatureId=CBDC-F-143
# WorkflowIdPattern: /cbdc/settlement-timeout/escrow-sweep-back/mvp-5/reconciliation/v01/sweep-back-and-reconcile
@ELMS-143 @kaneo-backlog @UC-CB-03 @ELMS-FS-23 @ELMS-F23
Feature: CBDC settlement timeout sweep-back and reconciliation
  As the owner of the CBDC backlog
  I want Kaneo card ELMS-143 delivered as specified
  So that the queued card leaves the backlog with verified behaviour

  @happy
  Scenario: ELMS-143 is implemented as described
    Given the repository COPUR/enterprise-loan-management-system at main
    When the change for "CBDC settlement timeout sweep-back and reconciliation" is applied
    Then the acceptance checks for ELMS-143 pass and a pull request to main is opened

  @negative
  Scenario: Invalid or incomplete input for ELMS-143 fails closed
    Given an input that violates the rules of "CBDC settlement timeout sweep-back and reconciliation"
    When the change handles that input
    Then it is rejected with an explicit error and no partial state is written

  @idempotency
  Scenario: Re-running ELMS-143 does not duplicate effects
    Given the change for ELMS-143 was already applied
    When the same operation runs again
    Then the result is unchanged and no duplicate record, file or pull request is created
