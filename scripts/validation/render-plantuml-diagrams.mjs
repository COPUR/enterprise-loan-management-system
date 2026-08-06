#!/usr/bin/env node

import { execFileSync } from "node:child_process";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const command = process.env.PLANTUML_COMMAND ?? "plantuml";
const checkOnly = process.argv.includes("--check");

const diagrams = [
  ["docs/architecture/system-context.puml", "docs/images/c4/system-context.svg"],
  ["docs/architecture/container-diagram.puml", "docs/images/c4/container-diagram.svg"],
  ["docs/architecture/component-diagram.puml", "docs/images/c4/component-diagram.svg"],
  ["docs/architecture/hexagonal-architecture.puml", "docs/images/c4/hexagonal-architecture.svg"],
  ["docs/architecture/deployment-diagram.puml", "docs/images/c4/deployment-diagram.svg"],
  ["docs/architecture/oauth2-simple.puml", "docs/images/architecture/oauth2-simple.svg"],
  ["docs/architecture/security-architecture.puml", "docs/images/architecture/security-architecture.svg"],
  ["docs/architecture/security-request-flow.uml", "docs/images/architecture/security-request-flow.svg"],
  ["docs/puml/amanahfi-platform/bounded-context-integration.puml", "docs/images/security/bounded-context-integration.svg"],
  ["docs/puml/amanahfi-platform/cbdc-payment-flow.puml", "docs/images/security/cbdc-payment-flow.svg"],
  ["docs/puml/amanahfi-platform/islamic-banking-architecture.puml", "docs/images/security/islamic-banking-architecture.svg"],
  ["docs/puml/amanahfi-platform/sharia-compliance-flow.puml", "docs/images/security/sharia-compliance-flow.svg"],
  ["docs/puml/bounded-contexts/loan-context-architecture.puml", "docs/images/loan-context-architecture.svg"],
  ["docs/puml/bounded-contexts/payment-context-architecture.puml", "docs/images/payment-context-architecture.svg"],
  ["docs/puml/cross-platform/cross-platform-data-sharing.puml", "docs/images/cross-platform/cross-platform-data-sharing.svg"],
  ["docs/puml/cross-platform/data-sharing-simple.puml", "docs/images/cross-platform/data-sharing-simple.svg"],
  ["docs/puml/cross-platform/multi-platform-consent-flow.puml", "docs/images/cross-platform/multi-platform-consent-flow.svg"],
  ["docs/puml/cross-platform/multi-platform-consent-simple.puml", "docs/images/cross-platform/multi-platform-consent-simple.svg"],
  ["docs/puml/cross-platform/open-finance-ecosystem.puml", "docs/images/cross-platform/open-finance-ecosystem.svg"],
  ["docs/puml/masrufi-framework/framework-integration-architecture.puml", "docs/images/security/framework-integration-architecture.svg"],
  ["docs/puml/masrufi-framework/islamic-finance-product-flow.puml", "docs/images/security/islamic-finance-product-flow.svg"],
  ["docs/puml/masrufi-framework/multi-jurisdiction-support.puml", "docs/images/security/multi-jurisdiction-support.svg"],
  ["docs/puml/security/data-protection-layers.puml", "docs/images/security/data-protection-layers.svg"],
  ["docs/puml/security/implementation-security-controls.puml", "docs/images/security/implementation-security-controls.svg"],
  ["docs/puml/security/pci-dss-v4-compliance-architecture.puml", "docs/images/security/pci-dss-v4-compliance-architecture.svg"],
  ["docs/puml/security/service-level-security.puml", "docs/images/security/service-level-security.svg"],
  ["docs/puml/service-mesh/as-is-open-finance-runtime.puml", "docs/puml/service-mesh/as-is-open-finance-runtime.svg"],
  ["docs/puml/service-mesh/cell-based-multi-az-reference-architecture.puml", "docs/puml/service-mesh/cell-based-multi-az-reference-architecture.svg"],
  ["docs/puml/service-mesh/enterprise-capability-map.puml", "docs/puml/service-mesh/enterprise-capability-map.svg"],
  ["docs/puml/service-mesh/organizational-as-is-big-picture.puml", "docs/puml/service-mesh/organizational-as-is-big-picture.svg"],
  ["docs/puml/service-mesh/organizational-to-be-big-picture.puml", "docs/puml/service-mesh/organizational-to-be-big-picture.svg"],
  ["docs/puml/service-mesh/to-be-open-finance-service-mesh.puml", "docs/puml/service-mesh/to-be-open-finance-service-mesh.svg"],
  ["docs/puml/system-overview/bounded-context-map.puml", "docs/images/security/bounded-context-map.svg"],
  ["docs/puml/system-overview/deployment-architecture.puml", "docs/images/security/deployment-architecture.svg"],
  ["docs/puml/system-overview/system-architecture-overview.puml", "docs/images/security/system-architecture-overview.svg"],
  ["docs/puml/system-overview/technology-stack-diagram.puml", "docs/images/security/technology-stack-diagram.svg"],
];

function runPlantUml(args, input) {
  return execFileSync(command, args, {
    cwd: root,
    encoding: "utf8",
    input,
    stdio: ["pipe", "pipe", "pipe"],
  });
}

for (const [source, output] of diagrams) {
  const sourcePath = resolve(root, source);
  const outputPath = resolve(root, output);

  runPlantUml(["-charset", "UTF-8", "-checkonly", source]);

  if (checkOnly) {
    if (!existsSync(outputPath)) {
      throw new Error(`Missing rendered asset: ${output}`);
    }
    continue;
  }

  mkdirSync(dirname(outputPath), { recursive: true });
  const rendered = runPlantUml(["-charset", "UTF-8", "-tsvg", "-pipe"], readFileSync(sourcePath));
  if (!rendered.startsWith("<svg")) {
    throw new Error(`PlantUML did not return SVG for ${source}`);
  }
  writeFileSync(outputPath, rendered);
}

console.log(`${checkOnly ? "Verified" : "Rendered"} ${diagrams.length} PlantUML/C4 diagrams.`);
