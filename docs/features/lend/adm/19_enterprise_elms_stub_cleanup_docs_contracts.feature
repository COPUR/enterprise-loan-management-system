@UC-ELMS-06 @ELMS-FS-HYG-01 @ELMS-F-HYG-01 @ELMS-122 @mvp-1
Feature: Enterprise ELMS Repo Hygiene, API Contracts & README Showcase (ELMS-122)
  As a Platform Architecture and Developer Experience team
  I want an evidence-based hygiene inventory, safe cleanup with RULE-GATE-04 removal records, canonical OpenAPI/AsyncAPI contracts under api-contracts/, and a README showcase section
  So that repository structure is clean, API/event contracts are CI-validated, and ELMS-99 and all existing tests remain untouched

  # WorkflowIdPattern: /lend/enterprise-elms-hygiene/repo-structure-docs-contracts/mvp-1/ent-elms-stub-cleanup/v01/hygiene-contracts-readme

  Background:
    Given the locked test tools/validation-node/test/elms-122-hygiene-contracts-locked.test.mjs is committed read-only (chmod 444) before any cleanup or docs edits
    And parked ELMS-99 scope and all existing tests are left untouched

  Scenario: Evidence-based inventory, overlap check, and safe cleanup are recorded under RULE-GATE-04
    When docs/audit/ELMS-122-INVENTORY-AND-REMOVAL-RECORDS.md is inspected
    Then overlap with open PRs (ELMS-116, ELMS-118) is documented and ELMS-99 is untouched
    And duplicate root file "readme 2.md" is removed with a RULE-GATE-04 removal record

  Scenario: Canonical OpenAPI and AsyncAPI contracts exist under api-contracts/ and parse cleanly in CI
    When api-contracts/README.md, api-contracts/openapi/elms-core-lending-openapi.yaml, and api-contracts/asyncapi/elms-domain-events-asyncapi.yaml are validated
    Then all contract documents parse cleanly as valid OpenAPI 3.1 and AsyncAPI 3.0 YAML

  Scenario: README showcase end section documents modules, BIAN domains, Mermaid architecture, and contracts
    When readme.md is inspected
    Then it includes the Enterprise Architecture Showcase section with BIAN mapping, Mermaid diagram, api-contracts/ links, and inventory summary
