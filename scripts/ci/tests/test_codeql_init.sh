#!/bin/bash
# Contract test: CodeQL RAM and thread budgets come from scripts/ci/codeql-init.sh
# (sized for the 3g copur-free-elms container) and the workflow uses both.
set -u
root="$(cd "$(dirname "$0")/../../.." && pwd)"
init="$root/scripts/ci/codeql-init.sh"
wf="$root/.github/workflows/codeql.yml"
fail=0
check() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1 (want '$3' got '$2')"; fail=1; fi; }

[ -f "$init" ] || { echo "FAIL missing $init"; exit 1; }
check "default ram is 1792"    "$(env -u CODEQL_RAM_MB bash -c ". '$init'; echo \$CODEQL_RAM_MB")" 1792
check "override 1536 accepted" "$(CODEQL_RAM_MB=1536 bash -c ". '$init'; echo \$CODEQL_RAM_MB")" 1536
for bad in 1024 3584 4097 abc "" "1792; id" -1; do
  out="$(CODEQL_RAM_MB="$bad" bash -c ". '$init' || exit 7; echo \$CODEQL_RAM_MB" 2>/dev/null)"; rc=$?
  if [ "$bad" = "" ]; then check "empty ram falls back to default" "$out" 1792; else
    if [ $rc -ne 0 ] && [ -z "$out" ]; then echo "ok   rejects ram '$bad'"; else echo "FAIL accepts ram '$bad' (rc=$rc out='$out')"; fail=1; fi
  fi
done

check "default threads is 1"       "$(env -u CODEQL_THREADS bash -c ". '$init'; echo \$CODEQL_THREADS")" 1
check "override threads 2 ok"      "$(CODEQL_THREADS=2 bash -c ". '$init'; echo \$CODEQL_THREADS")" 2
for bad_t in 0 3 abc "" "1; id" -1; do
  out="$(CODEQL_THREADS="$bad_t" bash -c ". '$init' || exit 7; echo \$CODEQL_THREADS" 2>/dev/null)"; rc=$?
  if [ "$bad_t" = "" ]; then check "empty threads falls back to default" "$out" 1; else
    if [ $rc -ne 0 ] && [ -z "$out" ]; then echo "ok   rejects threads '$bad_t'"; else echo "FAIL accepts threads '$bad_t' (rc=$rc out='$out')"; fail=1; fi
  fi
done

grep -q 'scripts/ci/codeql-init.sh' "$wf"; check "workflow sources the init script" "$?" 0
grep -q 'CODEQL_THREADS=' "$wf"; check "workflow exports CODEQL_THREADS" "$?" 0
check "init step precedes CodeQL init" "$(awk '/codeql-init.sh/{a=NR} /codeql-action\/init/{b=NR} END{print (a>0 && b>a)}' "$wf")" 1
check "init action gets ram" "$(awk '/codeql-action\/init/{f=1} f&&/ram: \$\{\{ env.CODEQL_RAM_MB \}\}/{print "yes"; exit}' "$wf")" yes
check "analyze action gets ram" "$(awk '/codeql-action\/analyze/{f=1} f&&/ram: \$\{\{ env.CODEQL_RAM_MB \}\}/{print "yes"; exit}' "$wf")" yes
check "analyze action gets threads" "$(awk '/codeql-action\/analyze/{f=1} f&&/threads: \$\{\{ env.CODEQL_THREADS \}\}/{print "yes"; exit}' "$wf")" yes
exit $fail
