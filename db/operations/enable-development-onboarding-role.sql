-- Explicit approval required, after V001/V002, only in the Scout development project.
-- The existing connectivity-only LOGIN role remains NOINHERIT/NOBYPASSRLS.
-- Application transactions explicitly SET LOCAL ROLE scout_app_runtime, then scout.actor.
GRANT scout_app_runtime TO scout_dev_runtime;
