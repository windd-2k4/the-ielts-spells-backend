-- Run with psql from a directory where the rollback file can be saved.
\set ON_ERROR_STOP on
BEGIN;
LOCK TABLE public.student_placement_tests IN ACCESS EXCLUSIVE MODE;
-- Save exact table/column write grants before changing them.
\pset tuples_only on
\pset format unaligned
\o placement-write-grants-before.sql
SELECT format('GRANT %s ON TABLE public.student_placement_tests TO %s%s;',
 a.privilege_type,case when a.grantee=0 then 'PUBLIC' else quote_ident(r.rolname) end,
 case when a.is_grantable then ' WITH GRANT OPTION' else '' end)
FROM pg_class c CROSS JOIN LATERAL aclexplode(coalesce(c.relacl,acldefault('r',c.relowner))) a
LEFT JOIN pg_roles r ON r.oid=a.grantee
WHERE c.oid='public.student_placement_tests'::regclass
 AND (a.grantee=0 OR r.rolname IN ('anon','authenticated')) AND a.privilege_type IN ('INSERT','UPDATE','DELETE','TRUNCATE');
SELECT format('GRANT %s (%I) ON public.student_placement_tests TO %s%s;',
 a.privilege_type,col.attname,case when a.grantee=0 then 'PUBLIC' else quote_ident(r.rolname) end,
 case when a.is_grantable then ' WITH GRANT OPTION' else '' end)
FROM pg_attribute col CROSS JOIN LATERAL aclexplode(col.attacl) a
LEFT JOIN pg_roles r ON r.oid=a.grantee
WHERE col.attrelid='public.student_placement_tests'::regclass
 AND (a.grantee=0 OR r.rolname IN ('anon','authenticated')) AND a.privilege_type IN ('INSERT','UPDATE');
\o
REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON public.student_placement_tests FROM PUBLIC, anon, authenticated;
DO $$ DECLARE col record; BEGIN
 FOR col IN SELECT attname FROM pg_attribute WHERE attrelid='public.student_placement_tests'::regclass AND attnum>0 AND NOT attisdropped LOOP
 EXECUTE format('REVOKE INSERT (%I), UPDATE (%I) ON public.student_placement_tests FROM PUBLIC, anon, authenticated',col.attname,col.attname);
 END LOOP;
END $$;
COMMIT;
-- Keep the generated file securely for rollback. Policies and SELECT are unchanged.
