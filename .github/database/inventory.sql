-- Read catalog metadata only. Emit names and digests, never definitions or application data.
BEGIN READ ONLY;
SET LOCAL statement_timeout = 20000;
SET LOCAL search_path = pg_catalog;
WITH tables AS (
    SELECT * FROM pg_class WHERE relnamespace = to_regnamespace('app') AND relkind='r'
), inventory(kind, object_name, definition) AS (
    SELECT 'table', relname::text, concat_ws(':',relrowsecurity,relforcerowsecurity)
    FROM tables
    UNION ALL
    SELECT 'column', t.relname||'.'||a.attname,
           concat_ws(':',format_type(a.atttypid,a.atttypmod),a.attnotnull,pg_get_expr(d.adbin,d.adrelid))
    FROM tables t JOIN pg_attribute a ON a.attrelid=t.oid
    LEFT JOIN pg_attrdef d ON d.adrelid=t.oid AND d.adnum=a.attnum
    WHERE a.attnum>0 AND NOT a.attisdropped
    UNION ALL
    SELECT 'constraint', t.relname||'.'||c.conname, pg_get_constraintdef(c.oid)
    FROM tables t JOIN pg_constraint c ON c.conrelid=t.oid WHERE c.contype IN ('c','f','p','u')
    UNION ALL
    SELECT 'policy', tablename||'.'||policyname, concat_ws(':',cmd,permissive,roles,qual,with_check)
    FROM pg_policies WHERE schemaname='app'
    UNION ALL
    SELECT 'trigger', t.relname||'.'||g.tgname, concat_ws(':',g.tgenabled,pg_get_triggerdef(g.oid))
    FROM tables t JOIN pg_trigger g ON g.tgrelid=t.oid WHERE NOT g.tgisinternal
    UNION ALL
    SELECT 'function', p.oid::regprocedure::text, pg_get_functiondef(p.oid)
    FROM pg_proc p WHERE p.pronamespace=to_regnamespace('app') AND p.prokind='f'
    UNION ALL
    SELECT 'role', rolname, concat_ws(':',rolcanlogin,rolsuper,rolcreatedb,rolcreaterole,rolbypassrls)
    FROM pg_roles WHERE rolname='scout_app_runtime'
    UNION ALL
    SELECT 'grant',table_name||'.'||column_name||'.'||privilege_type, is_grantable
    FROM information_schema.column_privileges
    WHERE grantee='scout_app_runtime' AND table_schema='app'
)
SELECT kind||':'||object_name, encode(sha256(convert_to(definition,'UTF8')),'hex')
FROM inventory ORDER BY 1;
ROLLBACK;
