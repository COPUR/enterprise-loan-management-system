@cbdc @mvp @mvp4 @CB-16 @CB-FS-16 @CB-F16-02 @p0 @regression
Feature: CBDC per-module JaCoCo line coverage print and >= 85% CI gate
  As the CBDC engineering lead
  I want CI to print per-module JaCoCo line coverage for every production Java module in job logs and GITHUB_STEP_SUMMARY
  So that any module below 85.00% or missing its JaCoCo XML report fails the pipeline closed

  Scenario: Per-module coverage gate prints XX.XX% line coverage and enforces >= 85% minimum
    Given all production Java modules are discovered from settings.gradle
    When validate-coverage-gates.sh runs in --report-only mode with COVERAGE_THRESHOLD 0.85
    Then every module line coverage percentage is printed to the job log and GITHUB_STEP_SUMMARY
    And any module below 85.00% or missing jacocoTestReport.xml fails the gate
