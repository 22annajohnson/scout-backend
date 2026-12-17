#!/usr/bin/env bash
set -euo pipefail
umask 077
[[ "$PGHOST" =~ ^aws-[0-9]+-[a-z0-9-]+\.pooler\.supabase\.com$ ]] || { echo 'Check Session pooler hostname'; exit 1; }
[[ "$PGUSER" == 'postgres.lrcpifrphqymisfdltue' ]] || { echo 'Check V3 database owner username'; exit 1; }
export PGSSLROOTCERT="$RUNNER_TEMP/v3.crt" PGSSLMODE=verify-full PGCONNECT_TIMEOUT=15
trap 'rm -f "$PGSSLROOTCERT"' EXIT
printf '%s\n' "$CA_CERT" > "$PGSSLROOTCERT"
openssl x509 -in "$PGSSLROOTCERT" -noout
v3() { psql -XqAt -w -v ON_ERROR_STOP=1 -p 5432 -d postgres "$@"; }
state=$(v3 -c "SELECT to_regnamespace('scout_migrations') IS NULL")
case "$state" in
  t)
    v3 < .github/database/inventory.sql > "$RUNNER_TEMP/live"
    python3 .github/database/compare.py "$RUNNER_TEMP/base" "$RUNNER_TEMP/seed" "$RUNNER_TEMP/live"
    mode=verified-baseline ;;
  f) mode=migrate ;;
  *) exit 1 ;;
esac
java -cp '.github/database/flyway/target/dependency/*' .github/database/flyway/Migrate.java "$mode"
