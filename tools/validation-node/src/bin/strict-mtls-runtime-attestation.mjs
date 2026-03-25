import path from "node:path";
import { readJson, writeText } from "../lib/io.mjs";

export function evaluatePeerAuthentications(peerAuthData) {
  const issues = [];
  let strictCount = 0;
  let permissiveCount = 0;
  let missingModeCount = 0;

  for (const item of peerAuthData?.items || []) {
    const namespace = item?.metadata?.namespace || "unknown";
    const name = item?.metadata?.name || "unknown";
    const mode = item?.spec?.mtls?.mode;
    if (mode === "STRICT") {
      strictCount += 1;
      continue;
    }
    if (mode === "PERMISSIVE") {
      permissiveCount += 1;
      issues.push(`PeerAuthentication ${namespace}/${name} uses PERMISSIVE mode`);
      continue;
    }
    missingModeCount += 1;
    issues.push(`PeerAuthentication ${namespace}/${name} does not define mtls.mode=STRICT`);
  }

  if (strictCount === 0) {
    issues.push("No PeerAuthentication resources with mtls.mode=STRICT were found");
  }

  return {
    issues,
    summary: {
      strict_count: strictCount,
      permissive_count: permissiveCount,
      missing_mode_count: missingModeCount
    }
  };
}

export function evaluateSidecarInjection(podData, excludedNamespaces) {
  const issues = [];
  let runningPodCount = 0;
  let checkedPodCount = 0;
  let missingSidecarCount = 0;

  for (const item of podData?.items || []) {
    if (item?.status?.phase !== "Running") {
      continue;
    }
    runningPodCount += 1;
    const namespace = item?.metadata?.namespace || "unknown";
    const name = item?.metadata?.name || "unknown";
    if (excludedNamespaces.has(namespace)) {
      continue;
    }
    checkedPodCount += 1;
    const containerNames = new Set((item?.spec?.containers || []).map((c) => c?.name || ""));
    if (!containerNames.has("istio-proxy")) {
      missingSidecarCount += 1;
      issues.push(`Running pod ${namespace}/${name} missing istio-proxy sidecar`);
    }
  }

  return {
    issues,
    summary: {
      running_pod_count: runningPodCount,
      checked_pod_count: checkedPodCount,
      missing_sidecar_count: missingSidecarCount
    }
  };
}

export function writeReport(reportPath, peerSummary, sidecarSummary, issues) {
  const status = issues.length > 0 ? "FAIL" : "PASS";
  const now = new Date().toISOString();
  const lines = [
    "# Strict mTLS Runtime Attestation Report",
    "",
    `- Generated (UTC): \`${now}\``,
    `- Result: **${status}**`,
    "",
    "## PeerAuthentication Summary",
    "",
    `- STRICT resources: \`${peerSummary.strict_count}\``,
    `- PERMISSIVE resources: \`${peerSummary.permissive_count}\``,
    `- Missing mode resources: \`${peerSummary.missing_mode_count}\``,
    "",
    "## Sidecar Injection Summary",
    "",
    `- Running pods (all namespaces): \`${sidecarSummary.running_pod_count}\``,
    `- Running pods checked: \`${sidecarSummary.checked_pod_count}\``,
    `- Running pods missing sidecar: \`${sidecarSummary.missing_sidecar_count}\``,
    "",
    "## Findings",
    ""
  ];
  if (issues.length > 0) {
    issues.forEach((issue) => lines.push(`- ${issue}`));
  } else {
    lines.push("- No findings.");
  }
  lines.push("");
  writeText(reportPath, lines.join("\n"));
}

function parseArgs(argv) {
  const args = {
    peerAuthJson: null,
    podsJson: null,
    excludeNamespaces: "kube-system,istio-system,gatekeeper-system",
    report: "build/reports/security/strict-mtls-runtime-attestation.md"
  };
  for (let i = 2; i < argv.length; i += 1) {
    const token = argv[i];
    if (token === "--peer-auth-json" && argv[i + 1]) {
      args.peerAuthJson = argv[++i];
    } else if (token === "--pods-json" && argv[i + 1]) {
      args.podsJson = argv[++i];
    } else if (token === "--exclude-namespaces" && argv[i + 1]) {
      args.excludeNamespaces = argv[++i];
    } else if (token === "--report" && argv[i + 1]) {
      args.report = argv[++i];
    }
  }
  return args;
}

export function main(argv = process.argv) {
  const args = parseArgs(argv);
  if (!args.peerAuthJson || !args.podsJson) {
    console.log("Missing required arguments: --peer-auth-json and --pods-json");
    return 1;
  }

  const peerAuthData = readJson(path.resolve(process.cwd(), args.peerAuthJson));
  const podsData = readJson(path.resolve(process.cwd(), args.podsJson));
  const excluded = new Set(
    String(args.excludeNamespaces)
      .split(",")
      .map((s) => s.trim())
      .filter(Boolean)
  );

  const peer = evaluatePeerAuthentications(peerAuthData);
  const sidecar = evaluateSidecarInjection(podsData, excluded);
  const issues = [...peer.issues, ...sidecar.issues];
  const reportPath = path.resolve(process.cwd(), args.report);
  writeReport(reportPath, peer.summary, sidecar.summary, issues);

  if (issues.length > 0) {
    console.log("Strict mTLS runtime attestation failed:");
    issues.forEach((issue) => console.log(` - ${issue}`));
    console.log(`Report: ${reportPath}`);
    return 1;
  }
  console.log("Strict mTLS runtime attestation passed.");
  console.log(`Report: ${reportPath}`);
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}

