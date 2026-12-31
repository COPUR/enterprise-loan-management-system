# Card: ELMS-8 | Story: ST-006 | Epic: EP-002 | UseCaseId: UC-CBDC-BACKLOG | FeatureSetId: CBDC-FS-BACKLOG | FeatureId: CBDC-F-8
# WorkflowIdPattern: /cbdc/dpop-conformance-ci/api-security-fapi2/mvp-5/rfc9449-conformance-suite/v01/validate-dpop-conformance
@ELMS-8 @ST-006 @EP-002 @kaneo-backlog @UC-CBDC-BACKLOG @CBDC-FS-BACKLOG @CBDC-F-8
Feature: [ST-006] Build DPoP conformance test suite in CI
  As the owner of the CBDC backlog
  I want Kaneo card ELMS-8 delivered as specified
  So that the queued card leaves the backlog with verified behaviour

  @happy
  Scenario: ELMS-8 is implemented as described
    Given the repository COPUR/enterprise-loan-management-system at main
    When the change for "[ST-006] Build DPoP conformance test suite in CI" is applied
    Then the acceptance checks for ELMS-8 pass and a pull request to main is opened

  @negative
  Scenario: Invalid or incomplete input for ELMS-8 fails closed
    Given an input that violates the rules of "[ST-006] Build DPoP conformance test suite in CI"
    When the change handles that input
    Then it is rejected with an explicit error and no partial state is written

  @idempotency
  Scenario: Re-running ELMS-8 does not duplicate effects
    Given the change for ELMS-8 was already applied
    When the same operation runs again
    Then the result is unchanged and no duplicate record, file or pull request is created
