# Appendix A to ADR-019: COPUR repositories, authN/authZ state and baseline adoption

Method (heuristic, read-only, 9 Dec 2026): `gh repo list COPUR` plus a scan of each default branch's file tree and up to 8 build manifests through the GitHub API. No repo was cloned or changed.
- **none**: application code but no authN dependency or security code found.
- **partial**: authN dependency or security files, but no role or policy layer found.
- **ok\***: authN plus role, permission or policy files found. The asterisk means only signals were found; nothing was verified.
- **n/a**: empty, or no application code (docs, config, notebooks).

Effort sizes: S is under 1 day, M is 1 to 3 days per service, assuming the realm template and resource-server pieces from ADR-019 are reused.

## Summary

| Scope | none | partial | ok* | n/a | Total |
|---|---|---|---|---|---|
| All COPUR repos | 64 | 18 | 68 | 41 | 191 |
| Public | 46 | 8 | 39 | 31 | 124 |
| Private (names withheld) | 18 | 10 | 29 | 10 | 67 |

This repository is public, so this appendix names **public repositories only**. Private repositories are counted in the summary; their per-repo list is kept outside git for the owner.

## Public repositories

| Repo | Language | State | AuthN signals | What adopting the baseline would take |
|---|---|---|---|---|
| AGAP-Agentic-Architecture-Platform | Gherkin | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| agent-orchestrator | TypeScript | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| agents | Python | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| ai-agent-protocols | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| ai-compliance-auditor | Python | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| ai-governance-framework | Python | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| ai-resume-ranking | Python | partial | cognito | Has authN only: point issuer/JWKS at the baseline realm, add role converter + authorization port + negative RBAC tests (S-M) |
| architecture-as-code | TypeScript | ok* | keycloak, oidc | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| awesome-agent-skills | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| awesome-claude-code-subagents | Shell | n/a | - | No runtime code: nothing to adopt until a service is added |
| awesome-devsecops | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| awesome-ev-charging | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| awesome-microservices | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| awesome-open-finance | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| awesome-sre | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| awesome-sre-agents | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| axios-supply-chain-incident-response | JavaScript | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| banknext_ACS | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| camunda8-banking-poc | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| CANBUS-Analyzer | C# | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| claude-ai-spring-boot | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| claude-code-subagents | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| coder-eadible-stuff | SCSS | n/a | - | No runtime code: nothing to adopt until a service is added |
| common-cloud-controls | Go | ok* | golang-jwt, jose, oidc | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| common-domain-model | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| Context-Engineering | Python | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| COPUR | Python | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| COPUR.github.io | HTML | n/a | - | No runtime code: nothing to adopt until a service is added |
| cvedetector | Go | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| dashboard-service | JavaScript | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| dashcam | HTML | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| demo-camunda-k8s | Java | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| devops-roadmap | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| DevSecOps | Just | n/a | - | No runtime code: nothing to adopt until a service is added |
| DevSecOps-project | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| enterprise-loan-management-system | Java | ok* | oauth2-client, oauth2-resource-server, spring-boot-starter-security, spring-security | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| envoy | C++ | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| EV_PnC_Consent_contracts | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PnC_Consent_decision | Java | ok* | nimbus-jose | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| EV_PnC_Consent_docs | Go | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PnC_Consent_infra | HCL | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PnC_Consent_registry | Java | ok* | nimbus-jose | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| EV_PnC_Consent_testkit | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PNC_docs | Go | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PNC_hub-contracts | Gherkin | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PNC_hub-gateway | Java | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| EV_PNC_infra-modules | Go | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PNC_invoicing | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PNC_loyalty | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PNC_ocpi-emsp | Java | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| EV_PNC_ocpi-model | Java | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| EV_PNC_payments | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PNC_pilot-analytics | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PNC_planner | Go | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PNC_simulator | Go | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| EV_PNC_telemetry | Go | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| FDC3 | TypeScript | ok* | "jose" | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| fintechbankx-customer-profile-kyc-core | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| fintechbankx-governance-api-contracts-asyncapi-catalog | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| fintechbankx-governance-api-contracts-openapi-catalog | Shell | n/a | - | No runtime code: nothing to adopt until a service is added |
| fintechbankx-governance-api-contracts-schema-registry | PLpgSQL | n/a | - | No runtime code: nothing to adopt until a service is added |
| fintechbankx-governance-architecture-enablement-adr-runbooks | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| fintechbankx-lendingpayments-loan-lifecycle-core | Java | ok* | nimbus-jose, spring-boot-starter-security, spring-security | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration | Java | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| fintechbankx-lendingpayments-payment-orchestration-recurring-mandates | Java | ok* | nimbus-jose, oauth2-resource-server, spring-boot-starter-security, spring-security | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| fintechbankx-lendingpayments-payment-orchestration-request-to-pay | Java | ok* | nimbus-jose, oauth2-resource-server, spring-security | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| fintechbankx-openfinance-open-data-atm-directory | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| fintechbankx-openfinance-open-data-products-catalog | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| fintechbankx-openfinance-payee-metadata-payee-verification | Java | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| fintechbankx-platform-delivery-iac-cicd-templates | JavaScript | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| fintechbankx-platform-delivery-iac-terraform-modules | HCL | n/a | - | No runtime code: nothing to adopt until a service is added |
| fintechbankx-platform-event-streaming-kafka | JavaScript | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| fintechbankx-platform-identity-iam-keycloak-ldap | JavaScript | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| fintechbankx-platform-mesh-security-service-mesh | JavaScript | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| fintechbankx-riskcompliance-compliance-evidence-core | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| fintechbankx-riskcompliance-risk-decisioning-core | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| flipper-tesla-fsd | C | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| ftgo-application | Java | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| java-design-patterns | Java | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| jeff | Python | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| k8s-dashboard | Go | ok* | golang-jwt | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| k8s-headlamp | TypeScript | ok* | coreos/go-oidc, jose | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| kafka-ui | TypeScript | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| kaneo | TypeScript | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| MasruFi_Framework | Java | ok* | spring-boot-starter-security, spring-security | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| mcp_rea | TypeScript | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| microservices-design-patterns | Java | ok* | auth0, golang-jwt, jose, lestrrat-go/jwx | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| ml-intern | Python | partial | - | Has authN only: point issuer/JWKS at the baseline realm, add role converter + authorization port + negative RBAC tests (S-M) |
| mock | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| n8n-mcp | TypeScript | partial | - | Has authN only: point issuer/JWKS at the baseline realm, add role converter + authorization port + negative RBAC tests (S-M) |
| nebras-api-specs | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| neo-fintechbankx-bpo-process-orchestration | Java | ok* | oauth2-resource-server, spring-boot-starter-security, spring-security | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| neo-fintechbankx-corebanking-accounts-ledger-service | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| neo-fintechbankx-islamicfinance-financing-service | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| neo-fintechbankx-openfinance-fx-quotes-service | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| neo-fintechbankx-openfinance-insurance-data-quotes | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| neuralscreen | Python | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| OBP-API | Scala | ok* | nimbus-jose, oidc | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| ocpi | Perl | n/a | - | No runtime code: nothing to adopt until a service is added |
| ollama | Go | partial | - | Has authN only: point issuer/JWKS at the baseline realm, add role converter + authorization port + negative RBAC tests (S-M) |
| open-notebook | TypeScript | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| openAIAsssist | TypeScript | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| OPF-Agentive-Platform | Java | ok* | jose, oauth2-resource-server, spring-boot-starter-security | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| OPF_Agentive_Platform_V4 | Java | ok* | jose, oauth2-resource-server, spring-boot-starter-security, spring-security | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| OwnPilot | TypeScript | ok* | "jose" | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| piggymetrics | Java | ok* | spring-boot-starter-security | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| plfm_radar | PLSQL | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| PreFlight_PDI | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| project-nomad | TypeScript | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| prompts.chat | MDX | partial | @auth/, next-auth | Has authN only: point issuer/JWKS at the baseline realm, add role converter + authorization port + negative RBAC tests (S-M) |
| quarkus-quickstarts | Java | partial | - | Has authN only: point issuer/JWKS at the baseline realm, add role converter + authorization port + negative RBAC tests (S-M) |
| security-audit-skill | JavaScript | n/a | - | No runtime code: nothing to adopt until a service is added |
| spring-amqp | Java | partial | - | Has authN only: point issuer/JWKS at the baseline realm, add role converter + authorization port + negative RBAC tests (S-M) |
| spring-analytics | Java | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| spring-boot-keycloak-sso | Java | ok* | keycloak, oauth2-client, oauth2-resource-server, spring-boot-starter-security | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| tesla-can-explorer | JavaScript | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| tesla-can-mod | C++ | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| tesla-fsd-can-mod | C++ | n/a | - | No runtime code: nothing to adopt until a service is added |
| tesla-open-can-mod | C++ | none | - | Full baseline: import realm template, add resource server (issuer+audience), role converter, authorization port, deny-by-default tests (M) |
| Tesla-Self-PDI | TypeScript | partial | passport | Has authN only: point issuer/JWKS at the baseline realm, add role converter + authorization port + negative RBAC tests (S-M) |
| tesla_can_signals | - | n/a | - | No runtime code: nothing to adopt until a service is added |
| tracdap | Java | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| tutorials | Java | ok* | - | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
| waltz | Java | ok* | auth0, java-jwt | Signals present (unverified): map existing roles to the baseline model, switch issuer to Keycloak, add config loader + RBAC tests (S) |
