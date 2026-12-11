#!/bin/bash
# Contract test: CodeQL RAM budget comes from scripts/ci/codeql-init.sh and the workflow uses it.
set -u
root="$(cd "$(dirname "$0")/../../.." && pwd)"
init="$root/scripts/ci/codeql-init.sh"
wf="$root/.github/workflows/codeql.yml"
fail=0
check() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1 (want '$3' got '$2')"; fail=1; fi; }

[ -f "$init" ] || { echo "FAIL missing $init"; exit 1; }
check "default is 4096"        "$(env -u CODEQL_RAM_MB bash -c ". '$init'; echo \$CODEQL_RAM_MB")" 4096
check "override 3584 accepted" "$(CODEQL_RAM_MB=3584 bash -c ". '$init'; echo \$CODEQL_RAM_MB")" 3584
for bad in 2048 4097 abc "" "4096; id" -1; do
  out="$(CODEQL_RAM_MB="$bad" bash -c ". '$init' || exit 7; echo \$CODEQL_RAM_MB" 2>/dev/null)"; rc=$?
  if [ "$bad" = "" ]; then check "empty falls back to default" "$out" 4096; else
    if [ $rc -ne 0 ] && [ -z "$out" ]; then echo "ok   rejects '$bad'"; else echo "FAIL accepts '$bad' (rc=$rc out='$out')"; fail=1; fi
  fi
done
grep -q 'scripts/ci/codeql-init.sh' "$wf"; check "workflow sources the init script" "$?" 0
check "init step precedes CodeQL init" "$(awk '/codeql-init.sh/{a=NR} /codeql-action\/init/{b=NR} END{print (a>0 && b>a)}' "$wf")" 1
check "init action gets ram" "$(awk '/codeql-action\/init/{f=1} f&&/ram: \$\{\{ env.CODEQL_RAM_MB \}\}/{print "yes"; exit}' "$wf")" yes
check "analyze action gets ram" "$(awk '/codeql-action\/analyze/{f=1} f&&/ram: \$\{\{ env.CODEQL_RAM_MB \}\}/{print "yes"; exit}' "$wf")" yes
exit $fail
