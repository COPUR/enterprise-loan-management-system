import path from "node:path";
import { fileExists, readText, resolveRoot } from "../lib/io.mjs";
import { parseYamlObject } from "../lib/yaml-utils.mjs";

const DEFAULT_POLICY_FILE = "security/service-architecture/cache-degraded-mode-policies.yaml";
const ALLOWED_GATEWAY_MODES = new Set(["THROTTLED_FAIL_CLOSED"]);
const ALLOWED_RETRY_SIGNALS = new Set([
  "connect-failure",
  "gateway-error",
  "reset",
  "refused-stream",
  "5xx"
]);

function toInt(value) {
  const n = Number.parseInt(String(value), 10);
  return Number.isFinite(n) ? n : 0;
}

export function validateCacheDegradedModePolicy(rootPath, policyPath = DEFAULT_POLICY_FILE) {
  const issues = [];
  const fullPath = path.join(rootPath, policyPath);
  if (!fileExists(fullPath)) {
    return [`${policyPath}: unable to parse YAML policy`];
  }

  const policy = parseYamlObject(readText(fullPath));
  if (!policy || typeof policy !== "object") {
    return [`${policyPath}: unable to parse YAML policy`];
  }

  if (policy.kind !== "CacheDegradedModePolicy") {
    issues.push(`${policyPath}: kind must be 'CacheDegradedModePolicy'`);
  }

  const spec = policy.spec;
  if (!spec || typeof spec !== "object") {
    issues.push(`${policyPath}: missing spec object`);
    return issues;
  }

  const gateway = spec.gateway;
  if (!gateway || typeof gateway !== "object") {
    issues.push(`${policyPath}: missing spec.gateway object`);
    return issues;
  }

  if (gateway.enabled !== true) {
    issues.push(`${policyPath}: spec.gateway.enabled must be true`);
  }

  if (!ALLOWED_GATEWAY_MODES.has(gateway.mode)) {
    issues.push(`${policyPath}: spec.gateway.mode must be one of ${JSON.stringify([...ALLOWED_GATEWAY_MODES])}`);
  }

  const auth = gateway.auth;
  if (!auth || typeof auth !== "object" || auth.failClosed !== true) {
    issues.push(`${policyPath}: spec.gateway.auth.failClosed must be true`);
  }

  const fallback = gateway.fallbackResponse;
  if (!fallback || typeof fallback !== "object") {
    issues.push(`${policyPath}: missing spec.gateway.fallbackResponse`);
  } else {
    if (toInt(fallback.httpStatus) !== 503) {
      issues.push(`${policyPath}: fallbackResponse.httpStatus must be 503`);
    }
    if (String(fallback.errorCode || "").trim() !== "CACHE_DEGRADED_MODE") {
      issues.push(`${policyPath}: fallbackResponse.errorCode must be CACHE_DEGRADED_MODE`);
    }
    const retryAfter = toInt(fallback.retryAfterSeconds);
    if (retryAfter <= 0 || retryAfter > 10) {
      issues.push(`${policyPath}: fallbackResponse.retryAfterSeconds must be between 1 and 10`);
    }
  }

  const cacheHealth = gateway.cacheHealth;
  if (!cacheHealth || typeof cacheHealth !== "object") {
    issues.push(`${policyPath}: missing spec.gateway.cacheHealth`);
  } else {
    if (String(cacheHealth.provider || "").toLowerCase() !== "redis") {
      issues.push(`${policyPath}: cacheHealth.provider must be redis`);
    }
    if (cacheHealth.openWhenUnavailable !== false) {
      issues.push(`${policyPath}: cacheHealth.openWhenUnavailable must be false`);
    }
    const maxLatency = toInt(cacheHealth.maxLatencyMs);
    if (maxLatency <= 0 || maxLatency > 500) {
      issues.push(`${policyPath}: cacheHealth.maxLatencyMs must be between 1 and 500`);
    }
  }

  const retry = gateway.retryPolicy;
  if (!retry || typeof retry !== "object") {
    issues.push(`${policyPath}: missing spec.gateway.retryPolicy`);
  } else {
    const maxAttempts = toInt(retry.maxAttempts);
    if (maxAttempts <= 0 || maxAttempts > 2) {
      issues.push(`${policyPath}: retryPolicy.maxAttempts must be between 1 and 2`);
    }
    const perTry = toInt(retry.perTryTimeoutMs);
    if (perTry <= 0 || perTry > 1000) {
      issues.push(`${policyPath}: retryPolicy.perTryTimeoutMs must be between 1 and 1000`);
    }
    if (!Array.isArray(retry.retryOn) || retry.retryOn.length === 0) {
      issues.push(`${policyPath}: retryPolicy.retryOn must be a non-empty list`);
    } else {
      for (const signal of retry.retryOn) {
        if (!ALLOWED_RETRY_SIGNALS.has(signal)) {
          issues.push(`${policyPath}: retryPolicy.retryOn contains unsupported signal '${signal}'`);
        }
      }
    }
  }

  const breaker = gateway.circuitBreaker;
  if (!breaker || typeof breaker !== "object") {
    issues.push(`${policyPath}: missing spec.gateway.circuitBreaker`);
  } else {
    const failures = toInt(breaker.consecutiveFailures);
    if (failures <= 0 || failures > 10) {
      issues.push(`${policyPath}: circuitBreaker.consecutiveFailures must be between 1 and 10`);
    }
    const ejection = toInt(breaker.ejectionSeconds);
    if (ejection <= 0 || ejection > 300) {
      issues.push(`${policyPath}: circuitBreaker.ejectionSeconds must be between 1 and 300`);
    }
  }

  const rateLimit = gateway.rateLimit;
  if (!rateLimit || typeof rateLimit !== "object") {
    issues.push(`${policyPath}: missing spec.gateway.rateLimit`);
  } else {
    const globalCap = toInt(rateLimit.globalRpsCap);
    const burstCap = toInt(rateLimit.burstCap);
    if (globalCap <= 0) {
      issues.push(`${policyPath}: rateLimit.globalRpsCap must be > 0`);
    }
    if (burstCap <= 0) {
      issues.push(`${policyPath}: rateLimit.burstCap must be > 0`);
    }
    if (globalCap > 0 && burstCap > globalCap) {
      issues.push(`${policyPath}: rateLimit.burstCap must not exceed globalRpsCap`);
    }
  }

  const dependencies = spec.dependencies;
  if (!dependencies || typeof dependencies !== "object") {
    issues.push(`${policyPath}: missing spec.dependencies`);
  } else {
    if (!Array.isArray(dependencies.redisHosts) || dependencies.redisHosts.length === 0) {
      issues.push(`${policyPath}: dependencies.redisHosts must be a non-empty list`);
    }
    if (dependencies.keycloakDependencyProtected !== true) {
      issues.push(`${policyPath}: dependencies.keycloakDependencyProtected must be true`);
    }
  }

  return issues;
}

function parseArgs(argv) {
  const args = { root: ".", policy: DEFAULT_POLICY_FILE };
  for (let i = 2; i < argv.length; i += 1) {
    const token = argv[i];
    if (token === "--root" && argv[i + 1]) {
      args.root = argv[++i];
    } else if (token === "--policy" && argv[i + 1]) {
      args.policy = argv[++i];
    }
  }
  return args;
}

export function main(argv = process.argv) {
  const args = parseArgs(argv);
  const root = resolveRoot(args.root);
  const issues = validateCacheDegradedModePolicy(root, args.policy);
  if (issues.length > 0) {
    console.log("Cache degraded-mode baseline validation failed:");
    issues.forEach((issue) => console.log(` - ${issue}`));
    return 1;
  }
  console.log("Cache degraded-mode baseline validation passed.");
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}

