-- REVIEW AND TARGET APPROVAL REQUIRED. Never executed by the application.
-- Intended project: lrcpifrphqymisfdltue (development). Verify in dashboard first.
-- Connect as a separate administrator/migration operator, not the application.
-- Intentionally fails if this role exists; inspect existing ownership/grants instead.
BEGIN;
CREATE ROLE scout_dev_runtime LOGIN PASSWORD NULL
    NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT
    CONNECTION LIMIT 5;
GRANT CONNECT ON DATABASE postgres TO scout_dev_runtime;
ALTER ROLE scout_dev_runtime SET search_path = pg_catalog;
ALTER ROLE scout_dev_runtime SET statement_timeout = '10s';
ALTER ROLE scout_dev_runtime SET idle_in_transaction_session_timeout = '15s';
COMMIT;
-- Set a strong random password privately using psql: \password scout_dev_runtime
-- No schema/table privileges, role memberships or onboarding grants are assigned.
-- All PostgreSQL roles inherit PUBLIC privileges; audit those before using it:
SELECT n.nspname, c.relname,
       has_table_privilege('scout_dev_runtime', c.oid, 'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER') AS any_table_privilege
FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE c.relkind IN ('r', 'p', 'v', 'm', 'f')
  AND n.nspname NOT IN ('pg_catalog', 'information_schema')
  AND n.nspname NOT LIKE 'pg_toast%'
  AND has_table_privilege('scout_dev_runtime', c.oid, 'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER');
SELECT nspname FROM pg_namespace
WHERE nspname NOT LIKE 'pg_%' AND nspname <> 'information_schema'
  AND has_schema_privilege('scout_dev_runtime', oid, 'CREATE');
SELECT n.nspname, p.proname FROM pg_proc p
JOIN pg_namespace n ON n.oid=p.pronamespace
WHERE p.prosecdef AND n.nspname NOT IN ('pg_catalog', 'information_schema')
  AND has_function_privilege('scout_dev_runtime', p.oid, 'EXECUTE');
-- Unexpected results require a grant review; do not revoke PUBLIC grants globally
-- without assessing Supabase/client impact. Runtime readiness needs SELECT 1 only.
