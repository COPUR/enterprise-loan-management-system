import path from "node:path";
import { fileExists, readText, resolveRoot } from "../lib/io.mjs";
import { parseYamlDocuments } from "../lib/yaml-utils.mjs";

const DEPENDENCY_POLICY_FILE = "security/service-architecture/dependency-resilience-policies.yaml";
const REQUIRED_HOSTS = ["keycloak.banking.enterprise.com", "fapi.banking.enterprise.com"];
const MAX_TIMEOUT_MS = 1500;
const MAX_PER_TRY_TIMEOUT_MS = 1000;
const MIN_RETRY_ATTEMPTS = 1;

export function parseDurationMs(raw) {
  if (raw === undefined || raw === null) {
    return null;
  }
  if (typeof raw === "number" && Number.isFinite(raw)) {
    return Math.trunc(raw);
  }
  const value = String(raw).trim();
  const match = value.match(/^([0-9]+(?:\.[0-9]+)?)(ms|s|m)$/);
  if (!match) {
    return null;
  }
  const amount = Number.parseFloat(match[1]);
  if (!Number.isFinite(amount)) {
    return null;
  }
  switch (match[2]) {
    case "ms":
      return Math.trunc(amount);
    case "s":
      return Math.trunc(amount * 1000);
    case "m":
      return Math.trunc(amount * 60 * 1000);
    default:
      return null;
  }
}

function resourceName(doc) {
  return doc?.metadata?.name || "<unnamed>";
}

function iterKind(docs, kind) {
  return docs.filter((doc) => String(doc?.kind || "").trim() === kind);
}

export function collectDependencyResilienceIssues(rootPath) {
  const issues = [];
  const manifestPath = path.join(rootPath, DEPENDENCY_POLICY_FILE);
  if (!fileExists(manifestPath)) {
    return [`${DEPENDENCY_POLICY_FILE}: file is missing`];
  }

  let docs;
  try {
    docs = parseYamlDocuments(readText(manifestPath));
  } catch (error) {
    return [`${DEPENDENCY_POLICY_FILE}: unable to parse YAML (${error})`];
  }

  const serviceEntries = iterKind(docs, "ServiceEntry");
  const virtualServices = iterKind(docs, "VirtualService");
  const destinationRules = iterKind(docs, "DestinationRule");

  const declaredHosts = new Set();
  for (const serviceEntry of serviceEntries) {
    const hosts = serviceEntry?.spec?.hosts;
    if (Array.isArray(hosts)) {
      hosts.filter((host) => typeof host === "string").forEach((host) => declaredHosts.add(host));
    }
  }

  for (const host of REQUIRED_HOSTS) {
    if (!declaredHosts.has(host)) {
      issues.push(`${DEPENDENCY_POLICY_FILE}: ServiceEntry is missing required host '${host}'`);
    }
  }

  for (const host of REQUIRED_HOSTS) {
    let matchingRoute = null;
    let matchingVsName = "<none>";
    for (const virtualService of virtualServices) {
      const spec = virtualService?.spec;
      if (!spec || !Array.isArray(spec.hosts) || !spec.hosts.includes(host)) {
        continue;
      }
      if (!Array.isArray(spec.gateways) || !spec.gateways.includes("mesh")) {
        continue;
      }
      if (!Array.isArray(spec.http)) {
        continue;
      }
      for (const httpBlock of spec.http) {
        const route0 = httpBlock?.route?.[0];
        const destinationHost = route0?.destination?.host;
        if (destinationHost === host) {
          matchingRoute = httpBlock;
          matchingVsName = resourceName(virtualService);
          break;
        }
      }
      if (matchingRoute) {
        break;
      }
    }

    if (!matchingRoute) {
      issues.push(`${DEPENDENCY_POLICY_FILE}: VirtualService route for host '${host}' is missing`);
      continue;
    }

    const timeoutMs = parseDurationMs(matchingRoute.timeout);
    if (timeoutMs === null) {
      issues.push(
        `${DEPENDENCY_POLICY_FILE}: VirtualService '${matchingVsName}' host '${host}' missing/invalid timeout`
      );
    } else if (timeoutMs > MAX_TIMEOUT_MS) {
      issues.push(
        `${DEPENDENCY_POLICY_FILE}: VirtualService '${matchingVsName}' host '${host}' timeout ${timeoutMs}ms exceeds ${MAX_TIMEOUT_MS}ms`
      );
    }

    const retries = matchingRoute.retries;
    if (!retries || typeof retries !== "object") {
      issues.push(`${DEPENDENCY_POLICY_FILE}: VirtualService '${matchingVsName}' host '${host}' missing retries policy`);
    } else {
      const attempts = retries.attempts;
      if (!Number.isInteger(attempts) || attempts < MIN_RETRY_ATTEMPTS) {
        issues.push(
          `${DEPENDENCY_POLICY_FILE}: VirtualService '${matchingVsName}' host '${host}' retries.attempts must be >= ${MIN_RETRY_ATTEMPTS}`
        );
      }
      const perTryMs = parseDurationMs(retries.perTryTimeout);
      if (perTryMs === null) {
        issues.push(
          `${DEPENDENCY_POLICY_FILE}: VirtualService '${matchingVsName}' host '${host}' missing/invalid retries.perTryTimeout`
        );
      } else if (perTryMs > MAX_PER_TRY_TIMEOUT_MS) {
        issues.push(
          `${DEPENDENCY_POLICY_FILE}: VirtualService '${matchingVsName}' host '${host}' perTryTimeout ${perTryMs}ms exceeds ${MAX_PER_TRY_TIMEOUT_MS}ms`
        );
      }
    }
  }

  for (const host of REQUIRED_HOSTS) {
    let matchingRule = null;
    let matchingRuleName = "<none>";
    for (const destinationRule of destinationRules) {
      if (destinationRule?.spec?.host === host) {
        matchingRule = destinationRule;
        matchingRuleName = resourceName(destinationRule);
        break;
      }
    }
    if (!matchingRule) {
      issues.push(`${DEPENDENCY_POLICY_FILE}: DestinationRule for host '${host}' is missing`);
      continue;
    }

    const trafficPolicy = matchingRule?.spec?.trafficPolicy;
    if (!trafficPolicy || typeof trafficPolicy !== "object") {
      issues.push(`${DEPENDENCY_POLICY_FILE}: DestinationRule '${matchingRuleName}' missing trafficPolicy`);
      continue;
    }

    const tcp = trafficPolicy?.connectionPool?.tcp;
    const connectTimeoutMs = parseDurationMs(tcp?.connectTimeout);
    if (connectTimeoutMs === null) {
      issues.push(
        `${DEPENDENCY_POLICY_FILE}: DestinationRule '${matchingRuleName}' missing/invalid tcp.connectTimeout`
      );
    } else if (connectTimeoutMs > MAX_TIMEOUT_MS) {
      issues.push(
        `${DEPENDENCY_POLICY_FILE}: DestinationRule '${matchingRuleName}' connectTimeout ${connectTimeoutMs}ms exceeds ${MAX_TIMEOUT_MS}ms`
      );
    }

    const outlierDetection = trafficPolicy?.outlierDetection;
    if (!outlierDetection || typeof outlierDetection !== "object") {
      issues.push(`${DEPENDENCY_POLICY_FILE}: DestinationRule '${matchingRuleName}' missing outlierDetection`);
    } else {
      const hasThreshold = Object.hasOwn(outlierDetection, "consecutive5xxErrors")
        || Object.hasOwn(outlierDetection, "consecutiveGatewayErrors");
      if (!hasThreshold) {
        issues.push(
          `${DEPENDENCY_POLICY_FILE}: DestinationRule '${matchingRuleName}' outlierDetection missing consecutive error threshold`
        );
      }
      for (const field of ["interval", "baseEjectionTime", "maxEjectionPercent"]) {
        if (!Object.hasOwn(outlierDetection, field)) {
          issues.push(
            `${DEPENDENCY_POLICY_FILE}: DestinationRule '${matchingRuleName}' outlierDetection missing '${field}'`
          );
        }
      }
    }
  }

  return issues;
}

function parseArgs(argv) {
  const args = { root: "." };
  for (let i = 2; i < argv.length; i += 1) {
    if (argv[i] === "--root" && argv[i + 1]) {
      args.root = argv[++i];
    }
  }
  return args;
}

export function main(argv = process.argv) {
  const { root } = parseArgs(argv);
  const issues = collectDependencyResilienceIssues(resolveRoot(root));
  if (issues.length > 0) {
    console.log("Dependency resilience baseline validation failed:");
    issues.forEach((issue) => console.log(` - ${issue}`));
    return 1;
  }
  console.log("Dependency resilience baseline validation passed.");
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}

