#!/usr/bin/env bash
# Lists everything in this repository linked to one legacy screen: code, tests, e2e specs,
# legacy spec headings (with line numbers for targeted reads), register rows, parity rules and
# the screen's WebADE actions with the roles granted each.
#
# Usage: find-screen.sh <screen>      e.g. 305, 311, 201, SIL56, SIL21
#
# It matches the naming the port uses (RESULTS305…ACTION, RESULTS_305_*, Results305*, Su311Service,
# act317Api, "### O305 …"). It is a starting point: shared helpers a screen calls without naming
# the screen number (tombstone, write support, lookups) are not listed.
set -euo pipefail

id="${1:?usage: find-screen.sh <screen number, e.g. 305 or SIL56>}"
cd "$(git rev-parse --show-toplevel)"

case "$id" in
  [Ss][Ii][Ll]*)
    num="${id:3}"
    code="(SIL|Sil|sil)_?0*${num}([^0-9]|$)|RESULTS${num}[A-Z]"
    ;;
  *)
    num="$id"
    code="(RESULTS|Results|results)_?${num}([^0-9]|$)|[A-Za-z]${num}[A-Z]"
    ;;
esac
[[ "$num" =~ ^[0-9]+$ ]] || { echo "Not a screen number: $id" >&2; exit 2; }
word="(^|[^0-9])${num}([^0-9]|$)"

section() { printf '\n== %s\n' "$1"; }
files() { git grep -I -l -E "$code" -- "$@" 2>/dev/null || true; }

section "Frontend source (frontend/src)"
files 'frontend/src/*' ':!*.test.ts' ':!*.test.tsx'
section "Frontend unit tests"
files 'frontend/src/*.test.ts' 'frontend/src/*.test.tsx'
section "E2E specs and mocks (frontend/e2e)"
files 'frontend/e2e/*'
section "Backend main (backend/src/main)"
files 'backend/src/main/*'
section "Backend tests (backend/src/test)"
files 'backend/src/test/*'

section "Legacy spec headings (file:line, read with a view range)"
grep -nE "^#{2,4} .*${word}" docs/legacy/*.md 2>/dev/null || true
section "Other doc headings"
grep -nE "^#{2,4} .*${word}" docs/*.md 2>/dev/null || true

section "Decision register rows naming the screen (docs/migration-plan.md)"
grep -nE "^\| [RSTUM][0-9]+ \|.*${word}" docs/migration-plan.md 2>/dev/null | cut -c1-220 || true
section "Open rulings (docs/business-decisions.md)"
grep -nE "^### .*${word}" docs/business-decisions.md 2>/dev/null || true

section "Parity expected differences (backend/src/test/resources/parity/expected-differences.json)"
grep -nE "\"screen\": *\"${num}\"" backend/src/test/resources/parity/expected-differences.json 2>/dev/null || true

section "WebADE actions and granted roles (security/webade-action-grants.csv)"
awk -F, -v n="$num" '
  $0 !~ /^#/ && ($2 ~ ("^RESULTS" n "[A-Z]") || $2 ~ ("^RESULTS_" n "_")) {
    r = $1; sub(/^RESULTS_/, "", r)
    roles[$2] = ($2 in roles) ? roles[$2] " " r : r
  }
  END { for (a in roles) print a ": " roles[a] }
' backend/src/main/resources/security/webade-action-grants.csv | sort
