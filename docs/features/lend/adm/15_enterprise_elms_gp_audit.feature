@UC-ELMS-05 @ELMS-FS-GP-01 @ELMS-F-GP-08 @ELMS-116 @mvp-1
Feature: Enterprise ELMS Golden Principles v4.0 Conformance Audit (ELMS-116)
  As an Architecture Governance and Platform Engineering team
  I want a read-only Golden Principles v4.0, banking-rules, Java 25 LTS / Dockerfile digest, and master CI red audit of COPUR/enterprise-loan-management-system at master (2f2eb2db)
  So that every BLOCKER, CRITICAL, and STANDARD finding is mapped to actionable fix areas separated from Dispatch 11 without touching parked ELMS-99 or open PRs

  # WorkflowIdPattern: /lend/enterprise-elms-gp/golden-principles-conformance/mvp-1/ent-elms-gp-audit/v01/audit-scorecard

  Background:
    Given the target repository is "COPUR/enterprise-loan-management-system" at baseline master commit "2f2eb2db"
    And parked ELMS-99 scope and all 47 open PRs are left untouched

  Scenario: Read-only audit evaluates Golden Principles v4.0, banking rules, and Java 25 / Dockerfile digest posture
    When the auditor inspects bounded contexts, services, platform modules, and Dockerfiles
    Then every finding is emitted in "[SEVERITY][RULE-ID] file:line" format
    And any open BLOCKER keeps the conformance gate red

  Scenario: Master CI red causes (Trivy, 165 alerts, CodeQL exit 32 OOM) are diagnosed with evidence
    When the auditor inspects CI failure evidence on master
    Then CodeQL exit 32 is traced to ODASA Javac SIGKILL (exit 137) on the 3g self-hosted runner
    And per-area fix proposals are separated from Dispatch 11 dependency modernization
