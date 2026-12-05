#!/usr/bin/env python3
"""(v1.1) Lint + quality analysis for the MVP Gherkin suite, and generator of the shared step library.
Uses the official Cucumber Gherkin parser (pip: gherkin-official). Read-only on features.
Usage: python tools/analyze.py [--gen-steps]   (run from the gherkin/ folder)
"""
import glob, json, re, sys, difflib, collections, os
from gherkin.parser import Parser
from gherkin.pickles.compiler import Compiler
from gherkin.token_scanner import TokenScanner

FAMS = ["opf", "cbdc", "lend", "evpnc", "den", "msf"]
UI_WORDS = re.compile(r"\b(click|clicks|button|fills? in|scrolls?|checkbox|dropdown|navigates? to|presses|selects? from)\b", re.I)
NEG = re.compile(r"(status (is )?4\d\d|\bno (email|charging|outbound|weight)|escalated|result is .no.|\bno (event|post|reply|wallet|page|pre-?auth|e-Arsiv)|rejected|refused|forbidden|unauthenticated|declined|nothing is posted|cannot|not debited|no account data|no secret|no undocumented|no breaking|no call leaves|no external|rescheduled|BLOCKED|REJECTED|ignored|not usable)", re.I)
COMP = re.compile(r"(compensat|released|RELEASED|\.dlt|sweep|swept|rescheduled|disbursement-compensated|refund)", re.I)
REQUIRED_TAGS = ["@mvp"]
PRIO = {"@p0", "@p1", "@p2"}; KIND = {"@e2e", "@regression", "@smoke"}

def template(text):
    t = re.sub(r'"[^"]*"', '"{p}"', text)
    t = re.sub(r"\b(AED|TRY)\b", "{n}", t)
    t = re.sub(r"(?<![\w{])-?\d+(\.\d+)?x?(?![\w}])", "{n}", t)
    return t

def main():
    errors, issues = [], collections.defaultdict(list)
    pickles_all, feats = [], []
    for f in sorted(glob.glob("**/*.feature", recursive=True)):  # v1.1: includes <family>/adm/
        fam = f.split("/")[0]
        if fam not in FAMS: continue
        try:
            doc = Parser().parse(TokenScanner(open(f).read()))
        except Exception as e:
            errors.append(f"{f}: {e}"); continue
        doc["uri"] = f
        feat = doc["feature"]; ftags = {t["name"] for t in feat["tags"]}
        feats.append((f, fam, feat))
        if not ftags.issuperset(REQUIRED_TAGS) or f"@{fam}" not in ftags:
            issues["tag-hygiene"].append(f"{f}: feature lacks @mvp/@{fam}")
        if not re.search(r"^\s*As (a|an|the) ", feat.get("description", ""), re.M) or "I want" not in feat.get("description", "") or "So that" not in feat.get("description", ""):
            issues["narrative"].append(f"{f}: missing As a / I want / So that")
        if not any("background" in c for c in feat["children"]):
            issues["background"].append(f"{f}: no Background")
        has_neg = has_comp = False
        for c in feat["children"]:
            sc = c.get("scenario")
            if not sc: continue
            stags = {t["name"] for t in sc["tags"]}
            if len(stags & PRIO) != 1: issues["tag-hygiene"].append(f"{f}: '{sc['name']}' needs exactly one of @p0/@p1/@p2")
            if not stags & KIND: issues["tag-hygiene"].append(f"{f}: '{sc['name']}' needs @e2e/@regression/@smoke")
            if not any(t.startswith("@mvp-v") for t in stags): issues["tag-hygiene"].append(f"{f}: '{sc['name']}' needs @mvp-vX.Y")
            n = len(sc["steps"])
            if n > 8: issues["long-scenario"].append(f"{f}: '{sc['name']}' has {n} steps (>8)")
            body = " ".join(s["text"] for s in sc["steps"]) + " " + sc["name"]
            if NEG.search(body): has_neg = True
            if COMP.search(body): has_comp = True
            for s in sc["steps"]:
                if UI_WORDS.search(s["text"]): issues["imperative-ui"].append(f"{f}: '{s['text']}'")
            if sc["keyword"].strip().startswith("Scenario Outline") and not sc.get("examples"):
                issues["outline"].append(f"{f}: outline without Examples")
        if not has_neg: issues["missing-negative"].append(f"{f}: no negative/business-rule failure scenario")
        feats[-1] = (f, fam, feat, has_comp)
        for p in Compiler().compile(doc):
            p["family"] = fam; p["uri"] = f
            pickles_all.append(p)
            if NEG.search(" ".join(s["text"] for s in p["steps"])): has_neg = True
        if has_neg: issues["missing-negative"] = [x for x in issues["missing-negative"] if not x.startswith(f + ":")]
    fam_comp = collections.defaultdict(bool)
    for f, fam, feat, comp in feats: fam_comp[fam] |= comp
    for fam in FAMS:
        if not fam_comp[fam]: issues["missing-compensation"].append(f"{fam}: no compensation/saga path in any feature")
    # step catalogue
    uses = collections.Counter(); fams_of = collections.defaultdict(set); raw = collections.Counter()
    for p in pickles_all:
        for s in p["steps"]:
            t = template(s["text"]); uses[t] += 1; fams_of[t].add(p["family"]); raw[s["text"]] += 1
    temps = sorted(uses)
    near = []
    for i, a in enumerate(temps):
        for b in temps[i+1:]:
            r = difflib.SequenceMatcher(None, a, b).ratio()
            if r >= 0.88: near.append((round(r, 2), a, b))
    total_steps = sum(uses.values())
    reuse = 1 - len(temps) / total_steps if total_steps else 0
    shared = [t for t in temps if len(fams_of[t]) > 1]
    out = {
        "features": len(feats), "pickles": len(pickles_all), "step_instances": total_steps,
        "unique_templates": len(temps), "reuse_ratio": round(reuse, 3),
        "templates_used_once": sum(1 for t in temps if uses[t] == 1),
        "shared_across_families": len(shared), "parse_errors": errors,
        "issues": {k: v for k, v in issues.items()}, "near_duplicates": sorted(near, reverse=True)[:40],
        "per_family": {fam: {"features": sum(1 for x in feats if x[1] == fam),
                              "scenarios_expanded": sum(1 for p in pickles_all if p["family"] == fam)} for fam in FAMS},
    }
    json.dump(out, open("reports/analysis.json", "w"), indent=2)
    if "--gen-steps" in sys.argv: print("v1.1: stubs are generated by tools/steplib.py --gen (typed library + legacy aliases)")
    print(json.dumps({k: (v if k not in ("issues", "near_duplicates") else (
        {i: len(x) for i, x in v.items()} if k == "issues" else len(v))) for k, v in out.items()}, indent=1))

def gen_steps(temps, fams_of):
    """Write behave stub steps: one @step per template, common vs family. Stubs raise NotImplementedError
    so a real (non dry-run) execution fails loudly until the owning agents wire the real API/Kafka calls."""
    by = collections.defaultdict(list)
    for t in temps:
        key = "common" if len(fams_of[t]) > 1 else sorted(fams_of[t])[0]
        by[key].append(t)
    os.makedirs("steps", exist_ok=True)
    for key, ts in by.items():
        lines = ["# GENERATED by tools/analyze.py --gen-steps: stub step library (" + key + ").",
                 "# Replace each body with the real API / Kafka / Testcontainers call; keep the step text stable.",
                 "import parse",
                 "from behave import step, register_type", "",
                 "@parse.with_pattern(r'[^\"]*')",
                 "def _q(text): return text",
                 "@parse.with_pattern(r'-?\\d+(?:\\.\\d+)?x?|AED|TRY')",
                 "def _n(text): return text",
                 "register_type(Q=_q, N=_n)", ""]
        for i, t in enumerate(ts):
            k = 0
            def rep(m):
                nonlocal k; k += 1
                return ('"{a%d:Q}"' % k) if m.group(0).startswith('"') else ("{a%d:N}" % k)
            pat = re.sub(r'"\{p\}"|\{n\}', rep, t).replace("'", "\\'")
            lines += [f"@step('{pat}')", f"def step_{key}_{i}(context, **kw):",
                      f"    raise NotImplementedError('wire me: {key}')", ""]
        open(f"steps/{key}_steps.py", "w").write("\n".join(lines))

if __name__ == "__main__":
    os.makedirs("reports", exist_ok=True); main()
