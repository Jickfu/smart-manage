-- 只检查 Flyway 目标 schema。预检不修复历史，不读取业务正文或执行任何迁移。
DO $preflight$
DECLARE
    target_schema name := current_schema();
    has_migrations boolean := false;
    schema_installed boolean := false;
    catalog_installed boolean := false;
    conflicting_object name;
    catalog_exists boolean;
BEGIN
    -- 首次安装时目标 schema 可能尚未创建。
    IF target_schema IS NULL THEN
        RETURN;
    END IF;

    IF to_regclass(format('%I.flyway_workflow_schema_history', target_schema)) IS NOT NULL THEN
        EXECUTE format($history$
            SELECT count(*) FILTER (WHERE version <> '0') > 0,
                   count(*) FILTER (WHERE version = '1' AND success AND type = 'SQL'
                                    AND script = 'V1__workflow_schema.sql') > 0,
                   count(*) FILTER (WHERE version = '2' AND success AND type = 'SQL'
                                    AND script = 'V2__catalog_data.sql') > 0
            FROM %I.flyway_workflow_schema_history
        $history$, target_schema) INTO has_migrations, schema_installed, catalog_installed;
        IF has_migrations AND NOT schema_installed THEN
            RAISE EXCEPTION '发现 Warm-Flow 或来源不明的工作流迁移历史，请先核对旧库并制定隔离或迁移方案';
        END IF;
    END IF;

    -- 旧引擎专属对象即使没有历史也不能沿用。共享名称只能来自已成功执行的当前 V1。
    SELECT relation.relname INTO conflicting_object
      FROM pg_catalog.pg_class relation
      JOIN pg_catalog.pg_namespace namespace ON namespace.oid = relation.relnamespace
     WHERE namespace.nspname = target_schema
       AND (relation.relname IN (
                'flow_definition', 'flow_node', 'flow_skip', 'flow_instance', 'flow_task',
                'flow_his_task', 'flow_user', 't_workflow_candidate_change', 't_workflow_outbox',
                't_workflow_operation', 't_workflow_script_execution')
            OR (NOT schema_installed AND relation.relname IN (
                't_workflow_design', 't_workflow_release', 't_workflow_binding', 't_workflow_binding_history', 't_workflow_instance',
                't_workflow_task', 't_workflow_event', 't_workflow_notice', 't_workflow_command')))
     ORDER BY relation.relname
     LIMIT 1;
    IF conflicting_object IS NOT NULL THEN
        RAISE EXCEPTION '发现旧工作流或来源不明的对象 %.%，请先核对在途实例与数据归属', target_schema, conflicting_object;
    END IF;

    IF NOT catalog_installed AND to_regclass(format('%I.t_sys_domain', target_schema)) IS NOT NULL THEN
        EXECUTE format('SELECT EXISTS (SELECT 1 FROM %I.t_sys_domain WHERE number = $1)', target_schema)
            INTO catalog_exists USING 'workflow';
        IF catalog_exists THEN
            RAISE EXCEPTION '存在未由本工作流迁移链登记的领域目录，请先核对旧版菜单与权限';
        END IF;
    END IF;
END;
$preflight$;
