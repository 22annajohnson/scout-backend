# Development migrations

After validation, pushes to develop run Flyway against Scout Sports V3 only.
The first run compares the catalog to V011, allowing the exact development seed
extension. It records version 11 in scout_migrations without replaying old SQL.
A mismatch stops the job. Check the migration job before a manual Render deploy.

Add the next numbered file under db/migrations, starting with V012__description.sql.
Qualify app objects explicitly. Use transactional SQL without BEGIN or COMMIT.
Never edit applied files. Test failures on disposable PostgreSQL and inspect
history before retrying. No automatic repair, clean or production deployment.

## Original manual provisioning notes (historical)

Damon owns migrations. V001 is proposed for peer/human review, not applied to Supabase. It creates an unexposed `app` schema and a NOLOGIN runtime privilege group. It does not change Supabase-managed auth/storage schemas or expose tables through the Data API. Do not enable automatic schema initialization.

After review, an operator must back up the chosen development database, confirm this is the intended empty application schema, and apply V001 once using a separate migration owner with CREATE ROLE permission. This migration intentionally fails rather than adopting an existing `app` schema/role. Record its checksum in the deployment record. Never run the application as database owner/superuser. Create a separate LOGIN role with a privately managed password, grant it `scout_app_runtime`, and configure its role inheritance or explicit role selection appropriately; verify actual privileges before deployment. Do not share a migration-owner password with the application.

The dependent repository implementation must use user-scoped SQL AND transaction-local `scout.actor` RLS context. This is not Supabase `auth.uid()`. A valid JWT alone never sets either identity or row authorization. It must verify the current provider user before the repository begins a transaction. This PR defines the schema and isolation tests only; it does not expose onboarding APIs. SQL values must be bound parameters. `set_config(..., true)` expires at transaction end, including rollback, so pooled connections do not retain another user's actor.

No live migration has run. CI applies migrations only to its disposable PostgreSQL service and tests using the restricted group, including cross-user reads/writes and context reset. Local tests skip if TEST_POSTGRES is not true. Production rollout requires explicit target approval, credentials through secret management, verified TLS JDBC URL, migration evidence and native integration tests. Reverting application code must preserve drafts and profiles; do not DROP tables to roll back.

Initial retention: no cleanup job removes idempotency records, because doing so could turn retries into new writes. A reviewed retention/deletion workflow is needed before broad deployment. No location or photo bytes/coordinates are stored in this migration. The initial age field is the user-entered integer (18+ per user decision), not inferred DOB or a dynamically aging value; upper input sanity bound is 150. Name allows Unicode up to 80 code points. Public discovery eligibility remains separate from onboarding completion.

After target approval and private migration-owner connection configuration, the operator command is:

```sh
psql "$SCOUT_MIGRATION_URL" --set=ON_ERROR_STOP=1 --file=db/migrations/V001__onboarding.sql
shasum -a 256 db/migrations/V001__onboarding.sql
```

The test harness refuses database URLs other than loopback `scout_test`; its CREATE/DROP operations are confined to that disposable database and role. Never point it at Supabase. Hosted PostgreSQL evidence must pass before the proposed migration is considered validated.
