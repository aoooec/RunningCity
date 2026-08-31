\set ON_ERROR_STOP on

DO $$
BEGIN
    IF current_setting('server_version_num')::integer < 160000
       OR current_setting('server_version_num')::integer >= 170000 THEN
        RAISE EXCEPTION 'RCV2_DB_UNSUPPORTED_POSTGRES_MAJOR';
    END IF;

    IF current_schema() <> 'public' THEN
        RAISE EXCEPTION 'RCV2_DB_UNEXPECTED_SCHEMA';
    END IF;

    IF position('public' IN current_setting('search_path')) = 0 THEN
        RAISE EXCEPTION 'RCV2_DB_UNEXPECTED_SEARCH_PATH';
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_extension
        WHERE extname = 'postgis'
          AND extversion LIKE '3.5%'
    ) THEN
        RAISE EXCEPTION 'RCV2_DB_POSTGIS_3_5_REQUIRED';
    END IF;

    IF NOT has_schema_privilege(current_user, 'public', 'CREATE') THEN
        RAISE EXCEPTION 'RCV2_DB_CREATE_PRIVILEGE_REQUIRED';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_roles r
        WHERE r.rolname = current_user
          AND (
              r.rolsuper OR r.rolinherit OR r.rolcreatedb OR r.rolcreaterole
              OR r.rolreplication OR r.rolbypassrls
              OR EXISTS (
                  SELECT 1
                  FROM pg_auth_members m
                  WHERE m.member = r.oid OR m.roleid = r.oid
              )
          )
    ) THEN
        RAISE EXCEPTION 'RCV2_DB_MIGRATION_ROLE_OVERPRIVILEGED';
    END IF;
END;
$$;

SELECT jsonb_build_object(
    'postgres_major', current_setting('server_version_num')::integer / 10000,
    'postgis_version', (SELECT extversion FROM pg_extension WHERE extname = 'postgis'),
    'schema', current_schema(),
    'can_create', has_schema_privilege(current_user, 'public', 'CREATE')
)::text;
