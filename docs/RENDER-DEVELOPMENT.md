# Scout development on Render

Deployment preparation by Damon, based on merged develop `af88455` (2026-12-08). This branch adds packaging only, not onboarding APIs. No Render service, production deploy, runtime role or Supabase migration has been created by this change. Never paste passwords, access tokens or secret keys into chat.

## 1. Select the actual code and service

In Render choose **New → Web Service**, connect `22annajohnson/scout-backend`, and choose **Docker**. Until this packaging PR is human-merged, deploy development branch **codex/damon-render-development**. After it is merged, switch to develop and explicitly select the reviewed commit. Current develop alone has no Dockerfile. Leave automatic deploys **Off** so branch pushes cannot silently change the shared test server.

Name: `scout-backend-dev`. Root directory: blank (repository root). Dockerfile: `./Dockerfile`. Docker build context: `.`. Docker command: blank (use the image ENTRYPOINT). No custom build/start/pre-deploy command, disk or Render database. One instance. Start with **1 CPU / 2 GB RAM (`1c-2g`, formerly Standard)** for Spring Boot; consider a smaller paid instance only after measuring startup and memory. Check the dashboard price before creating it. The image runs Java 21 as UID 10001 and reserves JVM heap headroom.

Region: choose the nearest Render region to the Supabase project shown in its dashboard (Virginia for us-east-1, Oregon for us-west, Frankfurt for eu-central, Singapore for ap-southeast-1; otherwise choose nearest available). Do not infer a pooler hostname from region. Region cannot be changed in place. `render.yaml` is an optional Blueprint with the same settings, but omitting region defaults to Oregon: use this manual setup or edit region before applying it. Do not create both a Blueprint service and a manual duplicate.

Health check: **/actuator/health/readiness**. It is publicly readable but reveals status only. Render supplies `PORT` (normally 10000); the image binds `0.0.0.0` and Spring reads PORT. Render terminates HTTPS for the public onrender.com URL.

## 2. Enter the application variables in Render → Environment

| Exact name | Required when / purpose | Get value from | Example (replace placeholders; no shell quotes) |
| --- | --- | --- | --- |
| SUPABASE_URL | Always; JWT issuer/JWKS and provider user verification | Development Supabase project URL | `https://lrcpifrphqymisfdltue.supabase.co` |
| SUPABASE_PUBLISHABLE_KEY | Required for implemented /v1/me; not a service-role key | Same project's Settings → API Keys, publishable key | `sb_publishable_<development-key>` |
| SPRING_PROFILES_ACTIVE | Only when enabling JDBC readiness | Set literally after database setup below | `postgres` |
| DATABASE_URL | Only with postgres profile; JDBC connection and TLS settings | Same project's Connect → Session pooler, plus certificate path below | `jdbc:postgresql://<exact-pooler-host>:5432/postgres?sslmode=verify-full&sslrootcert=/etc/secrets/supabase-ca.crt` |
| DATABASE_USERNAME | Only with postgres profile; restricted custom login | Role provisioning below + project ref | `scout_dev_runtime.lrcpifrphqymisfdltue` |
| DATABASE_PASSWORD | Only with postgres profile; password for that custom role, not the postgres/admin password | Your password manager/private role setup | `<random-runtime-role-password>` |

No other variable needs entering. Render injects PORT; the Dockerfile sets SERVER_ADDRESS=0.0.0.0 and JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError. Do not override these initially. No JWT signing secret, anon/service-role secret, migration-owner credential, or native user's password belongs in this service. Keep DATABASE_PASSWORD separate from the URL (no URI password encoding needed). Use Save only while completing configuration, then one manual development deploy.

## 3. Decide what database connectivity means

The currently implemented login composition, /v1/session and /v1/me work without JDBC. /v1/me calls Supabase Auth over HTTPS; it does not query PostgreSQL tables. You can deploy/test these with only the first two variables while database setup is reviewed.

The postgres profile enables Hikari (the Java connection pool), with maximum 5 connections/minimum 1, and includes a database query in readiness. This proves connectivity, not onboarding. There is no profile/onboarding repository or write API in merged code. SQL initialization is disabled and no migration framework runs at startup. Leave TEST_POSTGRES unset on Render: it is exclusively for disposable local/CI tests.

## 4. Choose the connection and certificate

Use **Supabase's shared Session pooler, port 5432**, appropriate for this persistent Spring process and IPv4-compatible hosting. Copy its exact hostname from the development project's Connect panel. Do not use the transaction pooler (6543) for this initial setup, the HTTPS project URL as a database host, or a `postgresql://` URL where Java requires `jdbc:postgresql://`.

For a custom role, the pooler username is `<role>.<project-ref>`. A direct connection is an alternative only after verifying Render-to-database IPv6 connectivity or a Supabase IPv4 add-on; then use the direct host from Connect and username `scout_dev_runtime` without suffix. Session mode avoids transaction-pooling surprises with connection/session behavior. Keep the small Hikari limit within Supabase's pool budget.

Download the trusted database CA certificate from this project's Database Settings/SSL configuration. In Render Environment → Secret Files, create **supabase-ca.crt** and paste the complete downloaded PEM certificate, including BEGIN/END CERTIFICATE lines. Render mounts it at `/etc/secrets/supabase-ca.crt`. This is a public trust certificate, not a private key. Do not commit it or copy it into the image. The URL's `sslmode=verify-full` requires encryption, certificate trust and matching host identity; `sslrootcert` tells pgJDBC which CA to trust. Do not “fix” an error by using require/disable or a nonvalidating SSL factory. Resolve incorrect CA/host/file permissions instead.

For end-to-end pooler-to-database TLS, inspect Supabase SSL Enforcement and coordinate enabling it with any existing clients. It is a separate database setting change, not silently performed here. A pooler's pg_stat_ssl describes its database-side connection, not necessarily Render's TLS hop. If network restrictions are enabled, allow Render's documented outbound IP ranges for the selected service, not just your laptop's address.

## 5. Provision a restricted runtime login (explicit approval required)

The prepared `db/operations/create-development-runtime-role.sql` is a **new operational proposal**, not an already-applied/reviewed migration. Review it and confirm project **lrcpifrphqymisfdltue** before execution. Its effects: create scout_dev_runtime, no superuser/role/database creation/replication/RLS bypass, five connection limit, CONNECT on postgres, safe search path and timeouts. No application schema/table privileges or memberships are granted. It starts with no password, so password authentication cannot work until privately configured.

An administrator can run the approved file in that development project's SQL Editor. Set the role's random password privately with psql's `\password scout_dev_runtime` prompt on a separately authenticated admin connection; save it in your password manager and Render DATABASE_PASSWORD. If using a dashboard password-management flow instead, enter it only there. Never put admin credentials into Render. Do not paste a populated password SQL command into chat or commit it.

PostgreSQL grants to PUBLIC apply to every login, even NOINHERIT roles. The file includes read-only table/schema privilege audits; inspect unexpected access before using the role. Also review any PUBLIC-executable SECURITY DEFINER functions (which can run with their owner's privileges). Do not revoke Supabase-wide PUBLIC grants indiscriminately. Check role flags and memberships; do not substitute postgres, service_role or authenticator for this login. Current app readiness requires SELECT 1 and no table privileges.

## 6. Migration decision and order

**No application migration is required for the currently deployed auth APIs or JDBC readiness. Do not apply V001 merely to connect.**

The reviewed/merged file `db/migrations/V001__onboarding.sql` is the only application migration. If separately approved for the development project lrcpifrphqymisfdltue, first back up/inspect that target and confirm app schema/scout_app_runtime do not already exist. Then a separate migration owner with CREATE ROLE/schema privileges applies V001 once, transactionally, recording commit and SHA-256 checksum. It intentionally fails on existing objects rather than adopting them. Keep that owner's credentials out of Render.

V001 creates the unexposed app schema; onboarding_draft, starter_profile and onboarding_submission tables; a NOLOGIN privilege group scout_app_runtime; validations (including age 18+); and forced row-level policies using transaction-local scout.actor. Runtime privileges are SELECT/INSERT/UPDATE for drafts and SELECT/INSERT for profiles/idempotency records—no deletes or schema ownership. It does not modify auth/storage, store photo/location data, expose Data API tables, or implement onboarding endpoints.

Order if later authorized: V001 only → verify objects/RLS/privileges/checksum → separately review whether the runtime login should inherit scout_app_runtime once a user-scoped repository exists. Do not grant that group now. The repository must set scout.actor within each transaction and scope queries by the verified user; JWT validation alone does not authorize JDBC rows. Do not run the disposable migration test harness against Supabase. Do not drop tables to roll back an application release.

## 7. Verify the hosted development service

Record the Render deploy's branch/commit and public HTTPS URL. Verify:

1. GET /actuator/health/liveness and /actuator/health/readiness return 200 with UP. With postgres enabled, readiness includes a live database check; UP without that profile proves no DB connectivity.
2. GET /v1/screens/auth/login with X-Scout-Capabilities: auth-composition-v2 returns 200; missing/unsupported capability returns 426. The native factory requires this capability.
3. Anonymous or malformed-bearer GET /v1/session returns 401. Unexpected routes stay denied.
4. Sign in through native Supabase (enter credentials in the app). Send its access token as Authorization: Bearer to /v1/session and verify returned userId equals the SDK user ID. /v1/me should return the same ID with emailVerified=true for a confirmed nonanonymous account; 403 for ineligible accounts; 503 if provider configuration/reachability is unavailable. Never log bearer headers.
5. For database readiness, confirm postgres profile in deploy configuration, then independently connect as the restricted runtime role with verified TLS and check current_user/current_database plus SELECT 1. Verify no unintended table grants. Do not infer this from liveness or from a successful auth call.

Damon can run public URL checks once the URL is shared. Stephan owns native HTTPS base-URL configuration and the authenticated sign-in/restore/sign-out check. Keep scout://auth/callback in Supabase's redirect allowlist; it is a native callback, not the BFF URL. No blanket iOS HTTP exception is needed for Render HTTPS.

## 8. Handoff gate

Share only the nonsecret Render URL, selected region and deployed commit. Once hosted readiness/database scope and native authenticated behavior are verified, Stephan sends one combined **READY FOR YOU TO TEST** with launch location and simple login steps. Before those checks, this is setup-ready, not hosted-ready. No approval to apply SQL or deploy production is inferred from successful local tests.

## References

- [Render Docker](https://render.com/docs/docker), [web services](https://render.com/docs/web-services), [health checks](https://render.com/docs/health-checks)
- [Render secret files](https://render.com/docs/docker-secrets), [Blueprint fields](https://render.com/docs/blueprint-spec), [compute plans](https://render.com/docs/compute-plans), [regions](https://render.com/docs/regions)
- [Supabase connections](https://supabase.com/docs/guides/database/connecting-to-postgres), [SSL enforcement](https://supabase.com/docs/guides/platform/ssl-enforcement), [roles](https://supabase.com/docs/guides/database/postgres/roles)
- [pgJDBC certificate and hostname verification](https://jdbc.postgresql.org/documentation/ssl/)
