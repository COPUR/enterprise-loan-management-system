# shellcheck shell=bash
# Single load/init script for CodeQL CI settings (source it; do not execute).
# CODEQL_RAM_MB: CodeQL --ram in MB, sized for the 6 GiB copur-free-elms runner container
# (~60%, validated 3584..4096). Defaults live here only; no secrets.
: "${CODEQL_RAM_MB:=4096}"; export CODEQL_RAM_MB
case "$CODEQL_RAM_MB" in
  ''|*[!0-9]*) echo "codeql-init: CODEQL_RAM_MB must be an integer (MB)" >&2; unset CODEQL_RAM_MB; return 2 2>/dev/null || exit 2;;
esac
if [ "$CODEQL_RAM_MB" -lt 3584 ] || [ "$CODEQL_RAM_MB" -gt 4096 ]; then
  echo "codeql-init: CODEQL_RAM_MB=$CODEQL_RAM_MB outside 3584..4096" >&2; unset CODEQL_RAM_MB; return 2 2>/dev/null || exit 2
fi
