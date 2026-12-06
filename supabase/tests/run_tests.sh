#!/usr/bin/env bash
# Runs the database test suite against a local PostgreSQL server.
# Usage: PGHOST=... PGPORT=... PGUSER=postgres ./run_tests.sh
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
MIGRATIONS="$HERE/../migrations"
TEMPLATE=nfc_test_template
psql -q -X -d postgres -c "drop database if exists $TEMPLATE" >/dev/null 2>&1
psql -q -X -d postgres -c "create database $TEMPLATE" >/dev/null
psql -q -X -v ON_ERROR_STOP=1 -d $TEMPLATE -f "$HERE/00_local_supabase_stub.sql" >/dev/null || exit 1
for f in "$MIGRATIONS"/*.sql; do
  echo "Applying migration $(basename "$f")"
  psql -q -X -v ON_ERROR_STOP=1 -d $TEMPLATE -f "$f" >/dev/null || { echo "Migration failed: $f"; exit 1; }
done
psql -q -X -v ON_ERROR_STOP=1 -d $TEMPLATE -f "$HERE/01_test_helpers.sql" >/dev/null || exit 1

total_pass=0; total_fail=0
for t in "$HERE"/[1-9]*_*.sql; do
  db="nfc_test_$(basename "$t" .sql)"
  psql -q -X -d postgres -c "drop database if exists $db" >/dev/null 2>&1
  psql -q -X -d postgres -c "create database $db template $TEMPLATE" >/dev/null
  out=$(psql -X -v ON_ERROR_STOP=1 -d "$db" -f "$t" 2>&1)
  status=$?
  pass=$(grep -c "PASS:" <<<"$out")
  total_pass=$((total_pass + pass))
  echo "== $(basename "$t"): $pass passed"
  grep -o "PASS: .*" <<<"$out" | sed 's/^/   /'
  if [ $status -ne 0 ]; then
    total_fail=$((total_fail + 1))
    echo "   FAILED:"; grep -E "ERROR|FAIL" <<<"$out" | sed 's/^/   /'
  fi
  psql -q -X -d postgres -c "drop database if exists $db" >/dev/null 2>&1
done
echo
echo "Database tests: $total_pass assertions passed, $total_fail file(s) failed."
[ $total_fail -eq 0 ]
