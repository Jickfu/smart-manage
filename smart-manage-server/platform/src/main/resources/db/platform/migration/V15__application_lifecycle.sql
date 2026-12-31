-- 只有从开发平台创建的应用有开发记录。旧应用继续使用原目录和启用规则。
CREATE TABLE public.t_sys_app_development (
    app_id bigint PRIMARY KEY REFERENCES public.t_sys_app(id) ON DELETE CASCADE,
    first_online_time timestamp,
    lineage varchar(128),
    version integer NOT NULL DEFAULT 0
);
COMMENT ON TABLE public.t_sys_app_development IS '应用开发与上线信息';
COMMENT ON COLUMN public.t_sys_app_development.app_id IS '所属应用ID';
COMMENT ON COLUMN public.t_sys_app_development.first_online_time IS '首次上线时间，未投用时为空';
COMMENT ON COLUMN public.t_sys_app_development.lineage IS '创建应用的方案来源，工作台本地创建时为空';
COMMENT ON COLUMN public.t_sys_app_development.version IS '并发版本';

-- 应用菜单草稿只在显式应用时写入运行目录。基线包含所有菜单身份和版本，检测外部维护引起的变化。
CREATE TABLE public.t_sys_workspace_navigation (
    id bigint PRIMARY KEY,
    app_id bigint NOT NULL UNIQUE REFERENCES public.t_sys_app(id) ON DELETE CASCADE,
    baseline text NOT NULL,
    draft text NOT NULL,
    version integer NOT NULL DEFAULT 0,
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    update_time timestamp NOT NULL DEFAULT now(),
    update_user bigint NOT NULL
);
COMMENT ON TABLE public.t_sys_workspace_navigation IS '应用菜单编排草稿';
COMMENT ON COLUMN public.t_sys_workspace_navigation.id IS '编排草稿ID';
COMMENT ON COLUMN public.t_sys_workspace_navigation.app_id IS '所属应用ID';
COMMENT ON COLUMN public.t_sys_workspace_navigation.baseline IS '开始编排时的目录版本';
COMMENT ON COLUMN public.t_sys_workspace_navigation.draft IS '待应用的菜单编排';
COMMENT ON COLUMN public.t_sys_workspace_navigation.version IS '草稿并发版本';
COMMENT ON COLUMN public.t_sys_workspace_navigation.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_workspace_navigation.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_workspace_navigation.update_time IS '修改时间';
COMMENT ON COLUMN public.t_sys_workspace_navigation.update_user IS '修改人';

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000001501, '应用开发-新建应用', 'sys:development:app-workspace:createApp', 570000000000001400, true),
       (570000000000001502, '应用开发-应用上下线', 'sys:development:app-workspace:changeStatus', 570000000000001400, true),
       (570000000000001503, '应用开发-查看菜单编排', 'sys:development:app-workspace:menus', 570000000000001400, true),
       (570000000000001504, '应用开发-保存菜单编排', 'sys:development:app-workspace:saveMenus', 570000000000001400, true),
       (570000000000001505, '应用开发-应用菜单编排', 'sys:development:app-workspace:applyMenus', 570000000000001400, true);

INSERT INTO public.t_sys_feature_data_object (id, feature_id, object_name, object_role, display_name, seq)
VALUES (570000000000001520, 570000000000001400, 't_sys_app_development', 'RELATION', '应用上线信息', 30),
       (570000000000001521, 570000000000001400, 't_sys_workspace_navigation', 'RELATION', '应用菜单编排', 40);
