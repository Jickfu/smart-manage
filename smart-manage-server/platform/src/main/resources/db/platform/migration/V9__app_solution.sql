-- 方案只保存资源选择，发布时冻结制品。目标库独立维护安装指针和各资源的本地发布基线。
CREATE TABLE public.t_sys_app_solution (
    id bigint PRIMARY KEY,
    number varchar(40) NOT NULL UNIQUE,
    lineage varchar(36) NOT NULL UNIQUE,
    name varchar(80) NOT NULL,
    application varchar(81) NOT NULL,
    members text NOT NULL,
    latest varchar(26),
    version integer NOT NULL DEFAULT 0,
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    update_time timestamp NOT NULL DEFAULT now(),
    update_user bigint NOT NULL
);
COMMENT ON TABLE public.t_sys_app_solution IS '应用方案';
COMMENT ON COLUMN public.t_sys_app_solution.id IS 'ID';
COMMENT ON COLUMN public.t_sys_app_solution.number IS '不可变方案编码';
COMMENT ON COLUMN public.t_sys_app_solution.lineage IS '方案跨环境身份';
COMMENT ON COLUMN public.t_sys_app_solution.name IS '方案名称';
COMMENT ON COLUMN public.t_sys_app_solution.application IS '所属领域和应用编码';
COMMENT ON COLUMN public.t_sys_app_solution.members IS '受管单据和规则的稳定键';
COMMENT ON COLUMN public.t_sys_app_solution.latest IS '最新发布版本号';
COMMENT ON COLUMN public.t_sys_app_solution.version IS '并发版本';
COMMENT ON COLUMN public.t_sys_app_solution.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_app_solution.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_app_solution.update_time IS '修改时间';
COMMENT ON COLUMN public.t_sys_app_solution.update_user IS '修改人';

CREATE TABLE public.t_sys_app_solution_release (
    id bigint PRIMARY KEY,
    solution_id bigint NOT NULL REFERENCES public.t_sys_app_solution(id),
    release varchar(26) NOT NULL,
    description varchar(500) NOT NULL,
    digest varchar(64) NOT NULL,
    archive bytea NOT NULL,
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    UNIQUE (solution_id, release)
);
COMMENT ON TABLE public.t_sys_app_solution_release IS '应用方案不可变制品';
COMMENT ON COLUMN public.t_sys_app_solution_release.id IS 'ID';
COMMENT ON COLUMN public.t_sys_app_solution_release.solution_id IS '方案ID';
COMMENT ON COLUMN public.t_sys_app_solution_release.release IS '方案版本号';
COMMENT ON COLUMN public.t_sys_app_solution_release.description IS '发布说明';
COMMENT ON COLUMN public.t_sys_app_solution_release.digest IS '方案包内容摘要';
COMMENT ON COLUMN public.t_sys_app_solution_release.archive IS '发布时的原始压缩包';
COMMENT ON COLUMN public.t_sys_app_solution_release.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_app_solution_release.create_user IS '创建人';

CREATE TABLE public.t_sys_app_solution_run (
    request_id varchar(36) PRIMARY KEY,
    number varchar(40) NOT NULL,
    lineage varchar(36) NOT NULL,
    name varchar(80) NOT NULL,
    application varchar(81) NOT NULL,
    release varchar(26) NOT NULL,
    digest varchar(64) NOT NULL,
    plan_id varchar(64) NOT NULL,
    status varchar(12) NOT NULL CHECK (status IN ('SUCCESS','FAILED','UNCHANGED')),
    message varchar(800) NOT NULL,
    items text NOT NULL,
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL
);
CREATE INDEX idx_sys_app_solution_run_time ON public.t_sys_app_solution_run(create_time DESC, request_id);
COMMENT ON TABLE public.t_sys_app_solution_run IS '应用方案安装结果';
COMMENT ON COLUMN public.t_sys_app_solution_run.request_id IS '安装请求唯一标识';
COMMENT ON COLUMN public.t_sys_app_solution_run.number IS '方案编码';
COMMENT ON COLUMN public.t_sys_app_solution_run.lineage IS '方案跨环境身份';
COMMENT ON COLUMN public.t_sys_app_solution_run.name IS '方案名称';
COMMENT ON COLUMN public.t_sys_app_solution_run.application IS '所属领域和应用编码';
COMMENT ON COLUMN public.t_sys_app_solution_run.release IS '方案版本号';
COMMENT ON COLUMN public.t_sys_app_solution_run.digest IS '方案包内容摘要';
COMMENT ON COLUMN public.t_sys_app_solution_run.plan_id IS '经确认的预检计划摘要';
COMMENT ON COLUMN public.t_sys_app_solution_run.status IS '执行结果，成功、失败或无需变更';
COMMENT ON COLUMN public.t_sys_app_solution_run.message IS '执行摘要或失败原因';
COMMENT ON COLUMN public.t_sys_app_solution_run.items IS '各成员操作及目标版本';
COMMENT ON COLUMN public.t_sys_app_solution_run.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_app_solution_run.create_user IS '创建人';

CREATE TABLE public.t_sys_app_solution_install (
    number varchar(40) PRIMARY KEY,
    lineage varchar(36) NOT NULL UNIQUE,
    request_id varchar(36) NOT NULL UNIQUE REFERENCES public.t_sys_app_solution_run(request_id),
    version integer NOT NULL DEFAULT 0
);
COMMENT ON TABLE public.t_sys_app_solution_install IS '目标库当前安装版本';
COMMENT ON COLUMN public.t_sys_app_solution_install.number IS '方案编码';
COMMENT ON COLUMN public.t_sys_app_solution_install.lineage IS '方案跨环境身份';
COMMENT ON COLUMN public.t_sys_app_solution_install.request_id IS '最近成功安装请求';
COMMENT ON COLUMN public.t_sys_app_solution_install.version IS '并发版本';

CREATE TABLE public.t_sys_app_solution_member (
    kind varchar(8) NOT NULL CHECK (kind IN ('BILL','RULE')),
    resource_key varchar(120) NOT NULL,
    lineage varchar(36) NOT NULL,
    local_version integer NOT NULL CHECK (local_version > 0),
    digest varchar(64) NOT NULL,
    PRIMARY KEY(kind,resource_key)
);
CREATE INDEX idx_sys_app_solution_member_owner ON public.t_sys_app_solution_member(lineage);
COMMENT ON TABLE public.t_sys_app_solution_member IS '方案受管资源及完整性基线';
COMMENT ON COLUMN public.t_sys_app_solution_member.kind IS '单据或转换规则';
COMMENT ON COLUMN public.t_sys_app_solution_member.resource_key IS '对象键或规则编码';
COMMENT ON COLUMN public.t_sys_app_solution_member.lineage IS '方案跨环境身份';
COMMENT ON COLUMN public.t_sys_app_solution_member.local_version IS '当前环境上次交付的发布版本';
COMMENT ON COLUMN public.t_sys_app_solution_member.digest IS '上次交付的本地定义摘要';

INSERT INTO public.t_sys_feature (id, feature_key, app_id, default_name, default_seq, description)
VALUES (570000000000001300, 'sys/development/app-solution', 570000000000001000, '应用方案', 40, '发布、预检、安装和升级应用方案');

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000001301, '应用方案-列表', 'sys:development:app-solution:listPage', 570000000000001300, true),
       (570000000000001302, '应用方案-详情', 'sys:development:app-solution:detail', 570000000000001300, true),
       (570000000000001303, '应用方案-保存', 'sys:development:app-solution:save', 570000000000001300, true),
       (570000000000001304, '应用方案-成员目录', 'sys:development:app-solution:catalog', 570000000000001300, true),
       (570000000000001305, '应用方案-发布', 'sys:development:app-solution:publish', 570000000000001300, true),
       (570000000000001306, '应用方案-下载', 'sys:development:app-solution:download', 570000000000001300, true),
       (570000000000001307, '应用方案-安装预检', 'sys:development:app-solution:plan', 570000000000001300, true),
       (570000000000001308, '应用方案-安装升级', 'sys:development:app-solution:install', 570000000000001300, true),
       (570000000000001309, '应用方案-已安装', 'sys:development:app-solution:installedPage', 570000000000001300, true),
       (570000000000001310, '应用方案-执行记录', 'sys:development:app-solution:historyPage', 570000000000001300, true);

INSERT INTO public.t_sys_menu (id, number, name, level, parent_id, app_id, permission_id, path, component, icon, sort, feature_id, target_type)
VALUES (570000000000001311, 'app_solution', '应用方案', 1, 0, 570000000000001000, 570000000000001301,
        '/sys/development/app-solution', 'sys/development/app-solution', 'DeploymentUnitOutlined', 80, 570000000000001300, 'INTERNAL_PAGE');

INSERT INTO public.t_sys_feature_data_object (id, feature_id, object_name, object_role, display_name, seq)
VALUES (570000000000001320, 570000000000001300, 't_sys_app_solution', 'PRIMARY', '应用方案', 10),
       (570000000000001321, 570000000000001300, 't_sys_app_solution_release', 'HISTORY', '方案发布版本', 20),
       (570000000000001322, 570000000000001300, 't_sys_app_solution_run', 'LOG', '执行记录', 30),
       (570000000000001323, 570000000000001300, 't_sys_app_solution_install', 'RELATION', '当前安装版本', 40),
       (570000000000001324, 570000000000001300, 't_sys_app_solution_member', 'RELATION', '方案成员基线', 50);
