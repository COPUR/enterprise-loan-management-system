#!/usr/bin/env bash

set -euo pipefail

SCRIPT_NAME="$(basename "$0")"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
THRESHOLD="${COVERAGE_THRESHOLD:-0.85}"
GROUP="all"
REPORT_ONLY=false

usage() {
    cat <<EOF
Usage: ${SCRIPT_NAME} [--group <group>] [--threshold <ratio>] [--report-only] [--root <dir>]

Options:
  --group <group>       Module group to run (default: all)
  --threshold <ratio>   Minimum line coverage ratio (default: 0.85)
  --report-only         Parse existing JaCoCo XML reports for all production Java modules in settings.gradle
  --root <dir>          Repository root directory (default: script repo root)
EOF
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --group)
            GROUP="${2:-}"
            shift 2
            ;;
        --threshold)
            THRESHOLD="${2:-}"
            shift 2
            ;;
        --report-only)
            REPORT_ONLY=true
            shift
            ;;
        --root)
            REPO_ROOT="$(cd "${2:-}" && pwd)"
            shift 2
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "Unknown argument: $1" >&2
            usage
            exit 2
            ;;
    esac
done

REPORT_DIR="${REPO_ROOT}/build/reports/coverage-gates"
mkdir -p "${REPORT_DIR}"
SUMMARY_FILE="${REPORT_DIR}/${GROUP}.txt"

cd "${REPO_ROOT}"

discover_settings_modules() {
    python3 - "${REPO_ROOT}" <<'PY'
import pathlib, re, sys
root = pathlib.Path(sys.argv[1])
settings = root / "settings.gradle"
if not settings.is_file():
    sys.exit(0)
pat = re.compile(r"^\s*include\s+['\"]([^'\"]+)['\"]")
seen = set()
for line in settings.read_text(encoding="utf-8").splitlines():
    s = line.strip()
    if s.startswith("//"):
        continue
    m = pat.match(s)
    if not m:
        continue
    mod = m.group(1).lstrip(":")
    main_java = root / mod.replace(":", "/") / "src/main/java"
    if main_java.is_dir() and any(main_java.rglob("*.java")):
        full = ":" + mod
        if full not in seen:
            seen.add(full)
            print(full)
PY
}

declare -a MODULES=()

if [[ "${REPORT_ONLY}" == "true" ]]; then
    while IFS= read -r m; do
        [[ -n "${m}" ]] && MODULES+=("${m}")
    done < <(discover_settings_modules)
else
    case "${GROUP}" in
        all)
            while IFS= read -r m; do
                [[ -n "${m}" ]] && MODULES+=("${m}")
            done < <(discover_settings_modules)
            ;;
        incubating)
            MODULES=(":shared-kernel" ":shared-infrastructure" ":masrufi-framework")
            ;;
        customer-context)
            MODULES=(":customer-context:customer-domain" ":customer-context:customer-application" ":customer-context:customer-infrastructure")
            ;;
        loan-context)
            MODULES=(":loan-context:loan-domain" ":loan-context:loan-application" ":loan-context:loan-infrastructure")
            ;;
        payment-context)
            MODULES=(":payment-context:payment-domain" ":payment-context:payment-application" ":payment-context:payment-infrastructure")
            ;;
        risk-context)
            MODULES=(":risk-context:risk-domain" ":risk-context:risk-application" ":risk-context:risk-infrastructure")
            ;;
        compliance-context)
            MODULES=(":compliance-context:compliance-domain" ":compliance-context:compliance-application" ":compliance-context:compliance-infrastructure")
            ;;
        shared-foundation)
            MODULES=(":shared-kernel" ":shared-infrastructure")
            ;;
        masrufi)
            MODULES=(":masrufi-framework")
            ;;
        *)
            echo "Unsupported group: ${GROUP}" >&2
            usage
            exit 2
            ;;
    esac
fi

GRADLE_EXIT=0
if [[ "${REPORT_ONLY}" != "true" ]]; then
    discover_coverage_task() {
        local module="$1"
        local task_list
        task_list="$(./gradlew -q "${module}:tasks" --all)"
        if grep -qE '(^|[[:space:]])validateBankingTestCoverage[[:space:]]' <<<"${task_list}"; then
            echo "${module}:validateBankingTestCoverage"
            return 0
        fi
        if grep -qE '(^|[[:space:]])jacocoTestCoverageVerification[[:space:]]' <<<"${task_list}"; then
            echo "${module}:jacocoTestCoverageVerification"
            return 0
        fi
        return 1
    }

    declare -a COVERAGE_TASKS=()
    declare -a MISSING_TASK_MODULES=()
    for module in "${MODULES[@]}"; do
        if coverage_task="$(discover_coverage_task "${module}")"; then
            COVERAGE_TASKS+=("${coverage_task}")
        else
            MISSING_TASK_MODULES+=("${module}")
        fi
    done

    if [[ ${#MISSING_TASK_MODULES[@]} -gt 0 ]]; then
        {
            echo "Coverage gate task is missing for the following modules:"
            for module in "${MISSING_TASK_MODULES[@]}"; do
                echo " - ${module}"
            done
        } | tee "${SUMMARY_FILE}" >&2
        exit 1
    fi

    echo "Running coverage gate tasks for group '${GROUP}'..."
    echo "Threshold: ${THRESHOLD}"
    printf 'Tasks:\n%s\n' "${COVERAGE_TASKS[@]}"

    set +e
    ./gradlew --no-daemon --max-workers=1 -Dorg.gradle.jvmargs="-Xmx768m -Xms128m -XX:MaxMetaspaceSize=256m -Dfile.encoding=UTF-8 -XX:+UseG1GC -XX:MaxGCPauseMillis=200" -Djunit.jupiter.execution.parallel.enabled=false --continue "${COVERAGE_TASKS[@]}"
    GRADLE_EXIT=$?
    set -e
fi

python3 - "${THRESHOLD}" "${GITHUB_STEP_SUMMARY:-}" "${MODULES[@]}" <<'PY' | tee "${SUMMARY_FILE}"
import pathlib
import sys
import xml.etree.ElementTree as ET

threshold = float(sys.argv[1])
step_summary = sys.argv[2]
modules = sys.argv[3:]

rows = []
failed = False

if not modules:
    print("FAIL: no production Java modules discovered from settings.gradle", file=sys.stderr)
    sys.exit(1)

for module in modules:
    module_path = module.lstrip(":").replace(":", "/")
    report_path = pathlib.Path(module_path) / "build/reports/jacoco/test/jacocoTestReport.xml"

    if not report_path.exists():
        rows.append((module, "MISSING_REPORT", 0.0, 0, 0, str(report_path)))
        failed = True
        continue

    tree = ET.parse(report_path)
    counters = tree.findall(".//counter[@type='LINE']")
    if not counters:
        rows.append((module, "MISSING_LINE_COUNTER", 0.0, 0, 0, str(report_path)))
        failed = True
        continue

    line_counter = counters[-1]
    covered = int(line_counter.attrib.get("covered", "0"))
    missed = int(line_counter.attrib.get("missed", "0"))
    total = covered + missed
    ratio = (covered / total) if total else 0.0
    status = "PASS" if (total > 0 and ratio >= threshold) else "FAIL"
    if status != "PASS":
        failed = True
    rows.append((module, status, ratio, covered, total, str(report_path)))

print("Per-module JaCoCo line coverage summary")
print(f"Required minimum line coverage: {threshold:.2%}")
for module, status, ratio, covered, total, report in rows:
    print(f"{module} | {status} | {ratio:.2%} ({covered}/{total}) | report={report}")

if step_summary:
    summary_path = pathlib.Path(step_summary)
    summary_path.parent.mkdir(parents=True, exist_ok=True)
    lines = [
        "### Per-Module JaCoCo Line Coverage",
        f"Required minimum: **{threshold:.2%}**",
        "",
        "| Module | Status | Line Coverage | Lines |",
        "| --- | --- | ---: | ---: |",
    ]
    for module, status, ratio, covered, total, _ in rows:
        lines.append(f"| `{module}` | {status} | {ratio:.2%} | {covered}/{total} |")
    lines.append("")
    with summary_path.open("a", encoding="utf-8") as fh:
        fh.write("\n".join(lines))

sys.exit(1 if failed else 0)
PY
PARSER_EXIT=${PIPESTATUS[0]}

if [[ ${GRADLE_EXIT} -ne 0 || ${PARSER_EXIT} -ne 0 ]]; then
    echo "Coverage validation failed for group '${GROUP}'" >&2
    exit 1
fi

echo "Coverage validation passed for group '${GROUP}'. Summary: ${SUMMARY_FILE}"
