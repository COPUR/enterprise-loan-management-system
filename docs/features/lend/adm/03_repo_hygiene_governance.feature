@UC-ELMS-01 @ELMS-FS-GOV-01 @ELMS-F-GOV-01 @ELMS-9 @ST-016 @mvp-1
Feature: Repository Structure Policy and Naming Standards Governance (ELMS-9 / ST-016)
  As a Platform Engineering and Architecture Governance team
  I want to publish a machine-enforceable Repository Structure Policy and Naming Standards
  So that new modules follow consistent conventions, legacy/duplicate folders are explicitly tracked for ST-017, and CI blocks structure regressions

  # WorkflowIdPattern: /lend/repo-structure-policy/repo-hygiene-governance/mvp-1/naming-standards/v01/validate-repo-structure

  Background:
    Given the repository structure policy document exists at "docs/governance/REPO_STRUCTURE_POLICY.md"
    And the machine-readable policy manifest exists at "governance/repo-structure-policy.yaml"

  Scenario: Current repository structure passes policy validation with legacy folders explicitly registered for ST-017
    When the repository structure policy validator runs against the repository root
    Then validation succeeds with 0 violations
    And all grandfathered legacy or duplicate directories are mapped to resolution story "ST-017"

  Scenario: Unapproved top-level directory is rejected by the structure validator
    Given a repository containing an unapproved top-level directory "rogue-scratch-folder"
    When the repository structure policy validator runs against that repository
    Then validation fails with a violation for unapproved top-level directory "rogue-scratch-folder"

  Scenario: Top-level directory violating kebab-case naming standards is rejected
    Given a repository containing a top-level directory "Bad_UpperCase Dir"
    When the repository structure policy validator runs against that repository
    Then validation fails with a naming standard violation for "Bad_UpperCase Dir"

  Scenario: Prohibited root files are rejected by the structure validator
    Given a repository containing a prohibited root file "temp-backup.bak"
    When the repository structure policy validator runs against that repository
    Then validation fails with a prohibited root file violation for "temp-backup.bak"

  Scenario: CI workflow enforces the repository structure policy gate
    Given the GitHub Actions CI workflow ".github/workflows/ci.yml"
    When the validator checks CI enforcement wiring
    Then the workflow defines a "repository-governance" job invoking "test:governance:coverage --prefix tools/validation-node"
