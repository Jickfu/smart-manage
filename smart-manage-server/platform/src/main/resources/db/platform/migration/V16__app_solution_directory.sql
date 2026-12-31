-- 应用信息和运行菜单只有一个来源。未发布的方案草稿不占用目录归属。
CREATE TABLE public.t_sys_app_solution_directory (
    application varchar(81) PRIMARY KEY,
    lineage varchar(36) NOT NULL UNIQUE
);
COMMENT ON TABLE public.t_sys_app_solution_directory IS '应用运行目录的方案归属';
COMMENT ON COLUMN public.t_sys_app_solution_directory.application IS '领域与应用编码';
COMMENT ON COLUMN public.t_sys_app_solution_directory.lineage IS '首次发布或安装的来源方案身份';

-- 与成功记录绑定的落地快照只追加，目标本地覆盖和来源值分别保留。
CREATE TABLE public.t_sys_app_solution_directory_snapshot (
    request_id varchar(36) PRIMARY KEY REFERENCES public.t_sys_app_solution_run(request_id),
    source_definition text NOT NULL,
    installed_definition text NOT NULL
);
COMMENT ON TABLE public.t_sys_app_solution_directory_snapshot IS '应用方案安装时的目录比较基线';
COMMENT ON COLUMN public.t_sys_app_solution_directory_snapshot.request_id IS '成功安装的请求标识';
COMMENT ON COLUMN public.t_sys_app_solution_directory_snapshot.source_definition IS '来源应用与菜单声明';
COMMENT ON COLUMN public.t_sys_app_solution_directory_snapshot.installed_definition IS '合并现场设置后的目录及本地身份';

INSERT INTO public.t_sys_feature_data_object (id, feature_id, object_name, object_role, display_name, seq)
VALUES (570000000000001340, 570000000000001300, 't_sys_app_solution_directory', 'RELATION', '应用目录归属', 70),
       (570000000000001341, 570000000000001300, 't_sys_app_solution_directory_snapshot', 'RELATION', '应用目录安装基线', 80);
