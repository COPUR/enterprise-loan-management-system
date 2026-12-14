(() => {
  const htmlRoot = document.documentElement;
  const themeBtn = document.getElementById("theme-toggle");
  const jwtInput = document.getElementById("jwt-input");
  const statusBanner = document.getElementById("status-banner");
  const walletDetails = document.getElementById("wallet-details");

  let dpopKeyPair = null;

  function setStatus(message) {
    statusBanner.textContent = message;
  }

  function toBase64Url(bytes) {
    const bin = Array.from(new Uint8Array(bytes), (b) => String.fromCharCode(b)).join("");
    return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  }

  async function ensureDpopKeyPair() {
    if (!dpopKeyPair && window.crypto && window.crypto.subtle) {
      dpopKeyPair = await window.crypto.subtle.generateKey(
        { name: "ECDSA", namedCurve: "P-256" },
        false,
        ["sign", "verify"]
      );
    }
    return dpopKeyPair;
  }

  async function createDpopProof(method, url, jwt) {
    const kp = await ensureDpopKeyPair();
    if (!kp) return "";
    const publicJwk = await window.crypto.subtle.exportKey("jwk", kp.publicKey);
    const header = {
      typ: "dpop+jwt",
      alg: "ES256",
      jwk: { kty: publicJwk.kty, crv: publicJwk.crv, x: publicJwk.x, y: publicJwk.y }
    };
    const athBytes = await window.crypto.subtle.digest("SHA-256", new TextEncoder().encode(jwt));
    const payload = {
      jti: crypto.randomUUID(),
      htm: method,
      htu: url,
      iat: Math.floor(Date.now() / 1000),
      ath: toBase64Url(athBytes)
    };
    const enc = new TextEncoder();
    const signingInput = `${toBase64Url(enc.encode(JSON.stringify(header)))}.${toBase64Url(enc.encode(JSON.stringify(payload)))}`;
    const sig = await window.crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, kp.privateKey, enc.encode(signingInput));
    return `${signingInput}.${toBase64Url(sig)}`;
  }

  async function apiRequest(method, path, body) {
    const jwt = jwtInput.value.trim();
    if (!jwt) {
      setStatus("Enter an operator Bearer JWT first.");
      return null;
    }
    const url = `${window.location.origin}${path}`;
    const dpop = await createDpopProof(method, url, jwt);
    const headers = {
      Authorization: `Bearer ${jwt}`,
      DPoP: dpop,
      "X-FAPI-Interaction-ID": crypto.randomUUID(),
      "Content-Type": "application/json"
    };
    if (method === "POST") {
      headers["Idempotency-Key"] = crypto.randomUUID();
    }
    const res = await fetch(path, {
      method,
      headers,
      body: body ? JSON.stringify(body) : undefined
    });
    const text = await res.text();
    let parsed = null;
    try {
      parsed = text ? JSON.parse(text) : null;
    } catch {
      parsed = { raw: text };
    }
    if (!res.ok) {
      setStatus(`HTTP ${res.status}: ${(parsed && parsed.detail) || res.statusText}`);
      return null;
    }
    return parsed;
  }

  function renderSummary(data) {
    document.getElementById("kpi-circulation").textContent = String(data.supply.totalCirculationMinor);
    document.getElementById("kpi-swept").textContent = String(data.supply.totalDepositSweptMinor);
    document.getElementById("kpi-daily-spend").textContent = String(data.supply.totalDailySpendMinor);
    document.getElementById("kpi-total-wallets").textContent = String(data.wallets.totalWallets);
    document.getElementById("kpi-t1").textContent = String(data.wallets.tier1Count);
    document.getElementById("kpi-t2").textContent = String(data.wallets.tier2Count);
    document.getElementById("kpi-t3").textContent = String(data.wallets.tier3Count);
    document.getElementById("kpi-t4").textContent = String(data.wallets.tier4Count);
    document.getElementById("kpi-frozen-wallets").textContent = String(data.wallets.frozenWallets);
    document.getElementById("kpi-freeze-decisions").textContent = String(data.governance.freezeDecisionCount);
    document.getElementById("kpi-p2p-volume").textContent = String(data.transfers.totalP2pVolumeMinor);
    document.getElementById("kpi-p2p-settled").textContent = String(data.transfers.settledP2pCount);
    document.getElementById("kpi-failure-bps").textContent = String(data.transfers.failureRateBps);
    document.getElementById("kpi-pvp-count").textContent = String(data.governance.pvpSettlementCount);
    document.getElementById("kpi-hitl-pending").textContent = String(data.governance.pendingHitlCount);
    document.getElementById("kpi-hitl-approved").textContent = String(data.governance.approvedHitlCount);
    document.getElementById("kpi-health-status").textContent = data.health.status;
    document.getElementById("kpi-outbox-pending").textContent = String(data.health.outboxPendingCount);
  }

  themeBtn.addEventListener("click", () => {
    const dark = htmlRoot.getAttribute("data-theme") === "dark";
    htmlRoot.setAttribute("data-theme", dark ? "light" : "dark");
    themeBtn.setAttribute("aria-pressed", String(!dark));
    themeBtn.textContent = dark ? "Switch to Dark Theme" : "Switch to Light Theme";
  });

  document.getElementById("refresh-kpis-btn").addEventListener("click", async () => {
    const data = await apiRequest("GET", "/api/v1/cbdc/digital-dirham/dashboard/summary");
    if (data) {
      renderSummary(data);
      setStatus(`KPIs refreshed at ${data.generatedAt}`);
    }
  });

  document.getElementById("lookup-wallet-btn").addEventListener("click", async () => {
    const walletId = document.getElementById("lookup-wallet-id").value.trim();
    if (!walletId) {
      setStatus("Wallet ID is required.");
      return;
    }
    const data = await apiRequest("GET", `/api/v1/cbdc/journeys/wallets/${encodeURIComponent(walletId)}`);
    if (data) {
      walletDetails.textContent = JSON.stringify(data, null, 2);
      setStatus(`Loaded wallet ${walletId}`);
    }
  });

  async function submitWalletFreeze(action) {
    const walletId = document.getElementById("op-wallet-id").value.trim();
    const reason = document.getElementById("op-reason").value.trim() || "OPERATOR_REVIEW";
    if (!walletId) {
      setStatus("Target Wallet ID is required.");
      return;
    }
    const data = await apiRequest("POST", `/api/v1/cbdc/digital-dirham/wallet/${encodeURIComponent(walletId)}/${action}`, { reason });
    if (data) {
      setStatus(`Wallet ${walletId} ${action}d (audit ${data.auditId})`);
    }
  }

  document.getElementById("freeze-btn").addEventListener("click", () => submitWalletFreeze("freeze"));
  document.getElementById("unfreeze-btn").addEventListener("click", () => submitWalletFreeze("unfreeze"));

  async function resolveHitl(approved) {
    const challengeId = document.getElementById("hitl-id").value.trim();
    if (!challengeId) {
      setStatus("HITL Challenge ID is required.");
      return;
    }
    const data = await apiRequest("POST", `/api/v1/cbdc/journeys/hitl/${encodeURIComponent(challengeId)}/resolve`, {
      approved,
      note: approved ? "Approved via operator dashboard" : "Rejected via operator dashboard"
    });
    if (data) {
      setStatus(`HITL ${challengeId} resolved: ${data.status}`);
    }
  }

  document.getElementById("hitl-approve-btn").addEventListener("click", () => resolveHitl(true));
  document.getElementById("hitl-reject-btn").addEventListener("click", () => resolveHitl(false));
})();
