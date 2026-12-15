# shellcheck shell=bash
# Single load/init script for CodeQL CI settings (source it; do not execute).
# CODEQL_RAM_MB: CodeQL --ram in MB, sized for the 3g copur-free-elms runner container
# (~58%, validated 1280..2560) to avoid OOM SIGKILL (exit 137) on JavaExtractor.
# CODEQL_THREADS: worker thread limit (1..2, default 1) to cap concurrent evaluator memory.
: "${CODEQL_RAM_MB:=1792}"; export CODEQL_RAM_MB
: "${CODEQL_THREADS:=1}"; export CODEQL_THREADS

case "$CODEQL_RAM_MB" in
  ''|*[!0-9]*) echo "codeql-init: CODEQL_RAM_MB must be an integer (MB)" >&2; unset CODEQL_RAM_MB CODEQL_THREADS; return 2 2>/dev/null || exit 2;;
esac
if [ "$CODEQL_RAM_MB" -lt 1280 ] || [ "$CODEQL_RAM_MB" -gt 2560 ]; then
  echo "codeql-init: CODEQL_RAM_MB=$CODEQL_RAM_MB outside 1280..2560" >&2; unset CODEQL_RAM_MB CODEQL_THREADS; return 2 2>/dev/null || exit 2
fi

case "$CODEQL_THREADS" in
  ''|*[!0-9]*) echo "codeql-init: CODEQL_THREADS must be an integer (1..2)" >&2; unset CODEQL_RAM_MB CODEQL_THREADS; return 2 2>/dev/null || exit 2;;
esac
if [ "$CODEQL_THREADS" -lt 1 ] || [ "$CODEQL_THREADS" -gt 2 ]; then
  echo "codeql-init: CODEQL_THREADS=$CODEQL_THREADS outside 1..2" >&2; unset CODEQL_RAM_MB CODEQL_THREADS; return 2 2>/dev/null || exit 2
fi
