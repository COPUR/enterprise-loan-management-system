# Card: ELMS-103 | UseCaseId: UC-CBDC-BACKLOG | FeatureSetId: CBDC-FS-BACKLOG | FeatureId: CBDC-F-103
# WorkflowIdPattern: /cbdc/montran-rtgs-readiness/dd01-mint-burn-settlement/mvp-5/cbuae-montran-rtgs/v01/execute-rtgs-mint-burn
@ELMS-103 @kaneo-backlog @UC-CBDC-BACKLOG @CBDC-FS-BACKLOG @CBDC-F-103
Feature: [DDH] Next-generation RTGS integration (Montran): high-value settlement & CBDC mint/burn readiness (upcoming)
  As the owner of the CBDC backlog
  I want Kaneo card ELMS-103 delivered as specified
  So that the queued card leaves the backlog with verified behaviour

  @happy
  Scenario: ELMS-103 is implemented as described
    Given the repository COPUR/enterprise-loan-management-system at main
    When the change for "[DDH] Next-generation RTGS integration (Montran): high-value settlement & CBDC mint/burn readiness (upcoming)" is applied
    Then the acceptance checks for ELMS-103 pass and a pull request to main is opened

  @negative
  Scenario: Invalid or incomplete input for ELMS-103 fails closed
    Given an input that violates the rules of "[DDH] Next-generation RTGS integration (Montran): high-value settlement & CBDC mint/burn readiness (upcoming)"
    When the change handles that input
    Then it is rejected with an explicit error and no partial state is written

  @idempotency
  Scenario: Re-running ELMS-103 does not duplicate effects
    Given the change for ELMS-103 was already applied
    When the same operation runs again
    Then the result is unchanged and no duplicate record, file or pull request is created
