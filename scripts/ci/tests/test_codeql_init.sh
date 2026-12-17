#!/bin/bash
# Contract test: CodeQL uses batched 2g manual Gradle compilation (scripts/ci/codeql-build.sh),
# zero-skip subproject coverage vs settings.gradle, 2432 MiB analyze RAM within 3072 MiB cgroup (with off-heap enabled), and security-extended suite.
set -u
root="$(cd "$(dirname "$0")/../../.." && pwd)"
init="$root/scripts/ci/codeql-init.sh"
ginit="$root/scripts/ci/codeql-gradle-init.gradle"
bscript="$root/scripts/ci/codeql-build.sh"
wf="$root/.github/workflows/codeql.yml"
cfg="$root/.github/codeql/codeql-config.yml"
settings="$root/settings.gradle"
fail=0
check() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1 (want '$3' got '$2')"; fail=1; fi; }

[ -f "$init" ] || { echo "FAIL missing $init"; exit 1; }
[ -f "$ginit" ] || { echo "FAIL missing $ginit"; exit 1; }
[ -f "$bscript" ] || { echo "FAIL missing $bscript"; fail=1; }
[ -f "$cfg" ] || { echo "FAIL missing $cfg"; fail=1; }

check "default init ram is 640"    "$(env -u CODEQL_RAM_MB bash -c ". '$init'; echo \$CODEQL_RAM_MB")" 640
check "override init 512 accepted" "$(CODEQL_RAM_MB=512 bash -c ". '$init'; echo \$CODEQL_RAM_MB")" 512
for bad in 256 1280 1792 4097 abc "" "640; id" -1; do
  out="$(CODEQL_RAM_MB="$bad" bash -c ". '$init' || exit 7; echo \$CODEQL_RAM_MB" 2>/dev/null)"; rc=$?
  if [ "$bad" = "" ]; then check "empty init ram falls back to default" "$out" 640; else
    if [ $rc -ne 0 ] && [ -z "$out" ]; then echo "ok   rejects init ram '$bad'"; else echo "FAIL accepts init ram '$bad' (rc=$rc out='$out')"; fail=1; fi
  fi
done

check "default analyze ram is 2432"    "$(env -u CODEQL_ANALYZE_RAM_MB bash -c ". '$init'; echo \$CODEQL_ANALYZE_RAM_MB")" 2432
check "override analyze 2304 accepted" "$(CODEQL_ANALYZE_RAM_MB=2304 bash -c ". '$init'; echo \$CODEQL_ANALYZE_RAM_MB")" 2304
for bad_a in 1024 1792 2688 4096 abc "" "2432; id" -1; do
  out="$(CODEQL_ANALYZE_RAM_MB="$bad_a" bash -c ". '$init' || exit 7; echo \$CODEQL_ANALYZE_RAM_MB" 2>/dev/null)"; rc=$?
  if [ "$bad_a" = "" ]; then check "empty analyze ram falls back to default" "$out" 2432; else
    if [ $rc -ne 0 ] && [ -z "$out" ]; then echo "ok   rejects analyze ram '$bad_a'"; else echo "FAIL accepts analyze ram '$bad_a' (rc=$rc out='$out')"; fail=1; fi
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
grep -q 'scripts/ci/codeql-build.sh' "$wf"; check "workflow runs codeql-build.sh" "$?" 0
grep -q 'scripts/ci/codeql-init.sh' "$wf"; check "workflow sources the init script" "$?" 0
grep -q 'CODEQL_ANALYZE_RAM_MB=' "$wf"; check "workflow exports CODEQL_ANALYZE_RAM_MB" "$?" 0
grep -q 'CODEQL_THREADS=' "$wf"; check "workflow exports CODEQL_THREADS" "$?" 0
grep -q -- '--off-heap-ram=0' "$wf"; check "analyze omits --off-heap-ram=0" "$?" 1
check "init step precedes CodeQL init" "$(awk '/codeql-init.sh/{a=NR} /codeql-action\/init/{b=NR} END{print (a>0 && b>a)}' "$wf")" 1
check "manual build sits between init and analyze" "$(awk '/codeql-action\/init/{i=NR} /codeql-build\.sh/{b=NR} /codeql-action\/analyze/{a=NR} END{print (i>0 && b>i && a>b)}' "$wf")" 1
check "init action gets init ram" "$(awk '/codeql-action\/init/{f=1} f&&/ram: \$\{\{ env.CODEQL_RAM_MB \}\}/{print "yes"; exit}' "$wf")" yes
check "analyze action gets analyze ram" "$(awk '/codeql-action\/analyze/{f=1} f&&/ram: \$\{\{ env.CODEQL_ANALYZE_RAM_MB \}\}/{print "yes"; exit}' "$wf")" yes
check "analyze action gets threads" "$(awk '/codeql-action\/analyze/{f=1} f&&/threads: \$\{\{ env.CODEQL_THREADS \}\}/{print "yes"; exit}' "$wf")" yes

grep -q 'disable-default-queries: true' "$cfg"; check "config narrows default non-security lints" "$?" 0
grep -q 'uses: security-extended' "$cfg"; check "config keeps security-extended suite" "$?" 0
if grep -q 'uses: security-and-quality' "$cfg"; then
  echo "FAIL config still includes heavy security-and-quality suite"
  fail=1
else
  echo "ok   config narrows out heavy security-and-quality suite"
fi

if [ -f "$bscript" ]; then
  grep -q -- '-Xmx512m' "$bscript"; check "build script caps daemon at -Xmx512m" "$?" 0
  grep -q -- '--no-daemon' "$bscript"; check "build script uses --no-daemon" "$?" 0
  grep -q -- '--no-build-cache' "$bscript"; check "build script disables build cache" "$?" 0
  grep -q -- 'codeql-gradle-init.gradle' "$bscript"; check "build script passes fork init script" "$?" 0
  pass_count="$(grep -c 'run_batch ' "$bscript")"
  check "build script runs >=6 batches" "$([ "$pass_count" -ge 6 ] && echo yes || echo no)" yes
  missing=0
  for mod in $(awk -F"'" '/^[[:space:]]*include[[:space:]]+'\''/{print $2}' "$settings"); do
    if ! grep -q ":${mod}:compileJava" "$bscript"; then
      echo "FAIL missing module in codeql-build.sh: $mod"
      missing=1
      fail=1
    fi
  done
  check "every settings.gradle module is included" "$missing" 0
fi
exit $fail
