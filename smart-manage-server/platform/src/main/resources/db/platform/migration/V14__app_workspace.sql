-- 功能分组只维护本环境的开发目录，不改变应用运行菜单和已安装的方案成员。
-- 一次报告本次要占用的业务标识。未发布设计尚无菜单，若遗漏检查，升级后将无法首次发布。
DO $$
DECLARE
    conflicts text;
BEGIN
    SELECT string_agg(item, '、' ORDER BY item) INTO conflicts
    FROM (
        SELECT '功能 ' || feature_key AS item FROM public.t_sys_feature
         WHERE feature_key = 'sys/development/app-workspace'
        UNION ALL
        SELECT '权限 ' || number FROM public.t_sys_permission
         WHERE number IN ('sys:development:app-workspace:listPage', 'sys:development:app-workspace:catalog',
                          'sys:development:app-workspace:groups', 'sys:development:app-workspace:saveGroup',
                          'sys:development:app-workspace:deleteGroup', 'sys:development:app-workspace:move',
                          'sys:development:app-workspace:relations')
        UNION ALL
        SELECT '开发平台菜单 ' || number FROM public.t_sys_menu
         WHERE app_id = 570000000000001000 AND number = 'app_workspace'
        UNION ALL
        SELECT '单据设计 ' || design.object_key FROM public.t_sys_app app
          JOIN public.t_sys_domain domain ON domain.id = app.domain_id
          JOIN public.t_sys_bill_design design ON design.object_key = domain.number || '.' || app.number || '.app_workspace'
         WHERE app.id = 570000000000001000
    ) occupied;
    IF conflicts IS NOT NULL THEN
        RAISE EXCEPTION '应用开发升级所需标识已被占用，请先在原版本处理冲突（%）', conflicts;
    END IF;
END;
$$;

CREATE TABLE public.t_sys_workspace_group (
    id bigint PRIMARY KEY,
    app_id bigint NOT NULL REFERENCES public.t_sys_app(id),
    number varchar(40) NOT NULL CHECK (btrim(number) <> ''),
    name varchar(100) NOT NULL CHECK (btrim(name) <> ''),
    parent_id bigint,
    seq integer NOT NULL CHECK (seq >= 0),
    version integer NOT NULL DEFAULT 0,
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    update_time timestamp NOT NULL DEFAULT now(),
    update_user bigint NOT NULL,
    UNIQUE (app_id, number),
    UNIQUE (app_id, id),
    CHECK (parent_id <> id),
    FOREIGN KEY (app_id, parent_id) REFERENCES public.t_sys_workspace_group(app_id, id)
);
COMMENT ON TABLE public.t_sys_workspace_group IS '应用开发功能分组';
COMMENT ON COLUMN public.t_sys_workspace_group.id IS 'ID';
COMMENT ON COLUMN public.t_sys_workspace_group.app_id IS '所属应用ID';
COMMENT ON COLUMN public.t_sys_workspace_group.number IS '编码';
COMMENT ON COLUMN public.t_sys_workspace_group.name IS '名称';
COMMENT ON COLUMN public.t_sys_workspace_group.parent_id IS '上级分组ID，顶级为空';
COMMENT ON COLUMN public.t_sys_workspace_group.seq IS '同级排序';
COMMENT ON COLUMN public.t_sys_workspace_group.version IS '并发版本';
COMMENT ON COLUMN public.t_sys_workspace_group.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_workspace_group.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_workspace_group.update_time IS '更新时间';
COMMENT ON COLUMN public.t_sys_workspace_group.update_user IS '修改人';

-- 未分组的资源不写入关联。资源删除时按类型和本地标识解除关联，禁止按显示编码重建归属。
CREATE TABLE public.t_sys_workspace_member (
    app_id bigint NOT NULL,
    kind varchar(16) NOT NULL CHECK (kind IN ('BILL', 'RULE', 'FLOW', 'SOLUTION')),
    resource_id varchar(160) NOT NULL CHECK (btrim(resource_id) <> ''),
    group_id bigint NOT NULL,
    PRIMARY KEY (kind, resource_id),
    FOREIGN KEY (app_id, group_id) REFERENCES public.t_sys_workspace_group(app_id, id)
);
CREATE INDEX ix_workspace_member_group ON public.t_sys_workspace_member(app_id, group_id, kind);
COMMENT ON TABLE public.t_sys_workspace_member IS '开发资源归组关系';
COMMENT ON COLUMN public.t_sys_workspace_member.app_id IS '所属应用ID';
COMMENT ON COLUMN public.t_sys_workspace_member.kind IS '业务对象、单据转换、审批流程或应用方案';
COMMENT ON COLUMN public.t_sys_workspace_member.resource_id IS '本地资源ID，代码对象使用 CODE: 加对象键';
COMMENT ON COLUMN public.t_sys_workspace_member.group_id IS '分组ID';

INSERT INTO public.t_sys_feature (id, feature_key, app_id, default_name, default_seq, description)
VALUES (570000000000001400, 'sys/development/app-workspace', 570000000000001000, '应用开发', 5, '按应用管理开发资源及功能分组');

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000001401, '应用开发-资源列表', 'sys:development:app-workspace:listPage', 570000000000001400, true),
       (570000000000001402, '应用开发-应用目录', 'sys:development:app-workspace:catalog', 570000000000001400, true),
       (570000000000001403, '应用开发-功能分组', 'sys:development:app-workspace:groups', 570000000000001400, true),
       (570000000000001404, '应用开发-保存分组', 'sys:development:app-workspace:saveGroup', 570000000000001400, true),
       (570000000000001405, '应用开发-删除分组', 'sys:development:app-workspace:deleteGroup', 570000000000001400, true),
       (570000000000001406, '应用开发-调整分组', 'sys:development:app-workspace:move', 570000000000001400, true),
       (570000000000001407, '应用开发-查看关联', 'sys:development:app-workspace:relations', 570000000000001400, true);

INSERT INTO public.t_sys_menu (id, number, name, level, parent_id, app_id, permission_id, path, component, icon, sort, feature_id, target_type)
VALUES (570000000000001411, 'app_workspace', '应用开发', 1, 0, 570000000000001000, 570000000000001401,
        '/sys/development/app-workspace', 'sys/development/app-workspace', 'AppstoreOutlined', 10, 570000000000001400, 'INTERNAL_PAGE');

INSERT INTO public.t_sys_feature_data_object (id, feature_id, object_name, object_role, display_name, seq)
VALUES (570000000000001420, 570000000000001400, 't_sys_workspace_group', 'PRIMARY', '功能分组', 10),
       (570000000000001421, 570000000000001400, 't_sys_workspace_member', 'RELATION', '开发资源归组关系', 20);
