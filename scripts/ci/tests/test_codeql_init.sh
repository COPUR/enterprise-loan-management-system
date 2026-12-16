#!/bin/bash
# Contract test: CodeQL uses ultra-bounded 3g manual Gradle compilation + CodeQL RAM/thread budgets
# from scripts/ci/codeql-init.sh and scripts/ci/codeql-gradle-init.gradle.
set -u
root="$(cd "$(dirname "$0")/../../.." && pwd)"
init="$root/scripts/ci/codeql-init.sh"
ginit="$root/scripts/ci/codeql-gradle-init.gradle"
wf="$root/.github/workflows/codeql.yml"
fail=0
check() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1 (want '$3' got '$2')"; fail=1; fi; }

[ -f "$init" ] || { echo "FAIL missing $init"; exit 1; }
[ -f "$ginit" ] || { echo "FAIL missing $ginit"; exit 1; }

check "default ram is 768"     "$(env -u CODEQL_RAM_MB bash -c ". '$init'; echo \$CODEQL_RAM_MB")" 768
check "override 1024 accepted" "$(CODEQL_RAM_MB=1024 bash -c ". '$init'; echo \$CODEQL_RAM_MB")" 1024
for bad in 512 1536 1792 4097 abc "" "768; id" -1; do
  out="$(CODEQL_RAM_MB="$bad" bash -c ". '$init' || exit 7; echo \$CODEQL_RAM_MB" 2>/dev/null)"; rc=$?
  if [ "$bad" = "" ]; then check "empty ram falls back to default" "$out" 768; else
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

grep -q 'options.fork = true' "$ginit"; check "gradle init forks javac" "$?" 0
grep -q "memoryMaximumSize = '384m'" "$ginit"; check "gradle init caps forked javac at 384m" "$?" 0
grep -q 'build-mode: manual' "$wf"; check "workflow uses build-mode: manual" "$?" 0
grep -q 'gradle/actions/setup-gradle@' "$wf"; check "workflow sets up gradle cache action" "$?" 0
grep -q -- '-Xmx512m' "$wf"; check "workflow caps CodeQL gradle daemon at -Xmx512m" "$?" 0
grep -q -- '-I scripts/ci/codeql-gradle-init.gradle' "$wf"; check "workflow passes gradle fork init script" "$?" 0
grep -q -- '--no-build-cache' "$wf"; check "workflow disables gradle build cache for tracing" "$?" 0
grep -q 'scripts/ci/codeql-init.sh' "$wf"; check "workflow sources the init script" "$?" 0
grep -q 'CODEQL_THREADS=' "$wf"; check "workflow exports CODEQL_THREADS" "$?" 0
check "init step precedes CodeQL init" "$(awk '/codeql-init.sh/{a=NR} /codeql-action\/init/{b=NR} END{print (a>0 && b>a)}' "$wf")" 1
check "manual build sits between init and analyze" "$(awk '/codeql-action\/init/{i=NR} /codeql-gradle-init\.gradle/{b=NR} /codeql-action\/analyze/{a=NR} END{print (i>0 && b>i && a>b)}' "$wf")" 1
check "init action gets ram" "$(awk '/codeql-action\/init/{f=1} f&&/ram: \$\{\{ env.CODEQL_RAM_MB \}\}/{print "yes"; exit}' "$wf")" yes
check "analyze action gets ram" "$(awk '/codeql-action\/analyze/{f=1} f&&/ram: \$\{\{ env.CODEQL_RAM_MB \}\}/{print "yes"; exit}' "$wf")" yes
check "analyze action gets threads" "$(awk '/codeql-action\/analyze/{f=1} f&&/threads: \$\{\{ env.CODEQL_THREADS \}\}/{print "yes"; exit}' "$wf")" yes
exit $fail
