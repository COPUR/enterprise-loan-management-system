@cbdc @mvp @mvp5 @UC-ELMS-23 @ELMS-FS-23 @ELMS-F23 @p0 @regression
Feature: Enterprise loan and CBDC golden principles additions
  Scenario: FORCE RLS, composite schema, pooling, TLS, audit, and tenant resolution apply
    Given cbdc-journeys migrations, security/database SQL, Vault configs, and security filters
    When governance checks run
    Then NOSUPERUSER NOBYPASSRLS, FORCE RLS, zero USING (true), set_config, verify-full, prepareThreshold=0, pool_mode=transaction, audit hooks, and 403 fail-closed tenant resolution with finally cleanup apply
