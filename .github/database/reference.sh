#!/usr/bin/env bash
# Disposable GitHub runner only. Never use hosted credentials here.
set -euo pipefail
python3 .github/database/check.py
./mvnw -q -f .github/database/flyway/pom.xml org.apache.maven.plugins:maven-dependency-plugin:3.9.0:copy-dependencies
sudo systemctl start postgresql
sudo -u postgres createdb scout_audit
local_sql() { sudo -u postgres psql -XqAt -v ON_ERROR_STOP=1 -d scout_audit; }
for migration in db/migrations/V00[1-9]__*.sql db/migrations/V010__*.sql db/migrations/V011__*.sql; do
  local_sql < "$migration"
done
local_sql < .github/database/inventory.sql > "$RUNNER_TEMP/base"
local_sql < db/development/profile-scenarios.sql
# Match the private seed table on V3. Only the disposable runner is changed.
local_sql <<< 'ALTER TABLE app.development_seed_player ENABLE ROW LEVEL SECURITY;'
local_sql < .github/database/inventory.sql > "$RUNNER_TEMP/seed"
sudo -u postgres psql -Xq -v ON_ERROR_STOP=1 -c "ALTER ROLE postgres PASSWORD 'runner-only';"
export PGHOST=127.0.0.1 PGPORT=5432 PGUSER=postgres PGPASSWORD=runner-only
run_test() { java -cp '.github/database/flyway/target/dependency/*' .github/database/flyway/Migrate.java test; }
run_test
run_test | grep -Fx 'Applied migrations: 0'
