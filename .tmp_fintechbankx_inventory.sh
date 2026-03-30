#!/bin/bash
set -euo pipefail
base='/Users/alicopur/Documents/GitHub'
out_base='/Users/alicopur/Documents/GitHub/enterprise-loan-management-system/.tmp_fbx'
mkdir -p "$out_base"
repos_file="$out_base/repos_canonical.txt"
inv_file="$out_base/arch_doc_inventory.tsv"
summary_file="$out_base/summary.txt"
roots=(
  "$base/fintechbankx-phase5"
  "$base/fintechbankx-wave4-catalogs"
  "$base/fintechbankx-wave4"
  "$base/fintechbankx-wave3"
  "$base/fintechbankx-wave2-ref"
  "$base/fintechbankx-wave0-platform"
  "$base/repo-work"
)
find "$base" -maxdepth 3 -type d -name .git | sed 's#/.git##' | rg 'fintechbankx-' | awk -F'/' '{print $NF}' | sort -u > "$out_base/repo_names.txt"
: > "$repos_file"
while IFS= read -r repo; do
  [ -z "$repo" ] && continue
  picked=""
  for r in "${roots[@]}"; do
    cand="$r/$repo"
    if [ -d "$cand/.git" ]; then
      picked="$cand"
      break
    fi
  done
  if [ -n "$picked" ]; then
    printf '%s\n' "$picked" >> "$repos_file"
  fi
done < "$out_base/repo_names.txt"
sort -u "$repos_file" -o "$repos_file"
: > "$inv_file"
while IFS= read -r repo; do
  [ -z "$repo" ] && continue
  docs=$(find "$repo" -type f \( -name '*.md' -o -name '*.puml' -o -name '*.uml' -o -name '*.svg' -o -name '*.png' -o -name '*.drawio' \) \
    | rg -i '/docs/|architecture|adr|hexagonal|event[-_ ]driven|eda|microservice|service-mesh|domain|bounded-context|data-architecture|enterprise-architecture|roadmap|implementation|openapi|asyncapi' \
    | rg -v '/node_modules/|/\.git/|/build/|/dist/' \
    | sort || true)
  count=$(printf '%s\n' "$docs" | sed '/^$/d' | wc -l | tr -d ' ')
  printf '%s\t%s\n' "$repo" "$count" >> "$inv_file"
  if [ "$count" -gt 0 ]; then
    while IFS= read -r f; do
      [ -z "$f" ] && continue
      printf '%s\t%s\n' "$repo" "$f" >> "$inv_file"
    done <<< "$docs"
  fi
done < "$repos_file"
python3 - <<'PY' > "$summary_file"
from pathlib import Path
base=Path('/Users/alicopur/Documents/GitHub/enterprise-loan-management-system/.tmp_fbx')
rows=(base/'arch_doc_inventory.tsv').read_text().splitlines()
repo_counts=[]
for line in rows:
    p=line.split('\t')
    if len(p)==2 and p[1].isdigit():
        repo_counts.append((p[0],int(p[1])))
print(f'repos={len(repo_counts)}')
print(f'total_docs={sum(c for _,c in repo_counts)}')
print(f'nonzero_repos={sum(1 for _,c in repo_counts if c>0)}')
print('top_repos:')
for r,c in sorted(repo_counts,key=lambda x:x[1], reverse=True):
    if c==0: continue
    print(f'  {c}\t{r}')
print('bdat_like_repos:')
for r,c in repo_counts:
    n=Path(r).name.lower()
    if 'business-financial' in n or 'bdat' in n or 'data' in n:
        print(f'  {c}\t{r}')
PY

printf 'canonical_repos:\n'
wc -l "$repos_file"
sed -n '1,260p' "$repos_file"
printf '\nsummary:\n'
cat "$summary_file"
