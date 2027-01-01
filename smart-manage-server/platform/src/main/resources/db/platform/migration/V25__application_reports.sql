-- 设计定义与业务数据分开。运行时、菜单和方案只能读取明确发布的版本。
CREATE TABLE public.t_sys_report (
    id bigint PRIMARY KEY,
    report_key varchar(122) UNIQUE NOT NULL,
    name varchar(60) NOT NULL,
    source_key varchar(122) NOT NULL,
    source_version integer NOT NULL CHECK (source_version > 0),
    draft text NOT NULL,
    feature_id bigint UNIQUE REFERENCES public.t_sys_feature(id),
    version integer NOT NULL CHECK (version > 0),
    published_version integer NOT NULL DEFAULT 0 CHECK (published_version >= 0),
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    update_time timestamp NOT NULL DEFAULT now(),
    update_user bigint NOT NULL,
    CHECK ((published_version = 0) = (feature_id IS NULL))
);
COMMENT ON TABLE public.t_sys_report IS '应用统计报表设计';
COMMENT ON COLUMN public.t_sys_report.id IS '主键';
COMMENT ON COLUMN public.t_sys_report.report_key IS '报表键，领域、应用和编码';
COMMENT ON COLUMN public.t_sys_report.name IS '报表名称';
COMMENT ON COLUMN public.t_sys_report.source_key IS '源单据对象键';
COMMENT ON COLUMN public.t_sys_report.source_version IS '绑定的源单据发布版本';
COMMENT ON COLUMN public.t_sys_report.draft IS '设计草稿';
COMMENT ON COLUMN public.t_sys_report.feature_id IS '已注册的报表功能';
COMMENT ON COLUMN public.t_sys_report.version IS '并发版本';
COMMENT ON COLUMN public.t_sys_report.published_version IS '当前发布版本，零表示尚未发布';
COMMENT ON COLUMN public.t_sys_report.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_report.create_user IS '创建人ID';
COMMENT ON COLUMN public.t_sys_report.update_time IS '修改时间';
COMMENT ON COLUMN public.t_sys_report.update_user IS '修改人ID';

CREATE TABLE public.t_sys_report_version (
    report_id bigint NOT NULL REFERENCES public.t_sys_report(id),
    published_version integer NOT NULL CHECK (published_version > 0),
    name varchar(60) NOT NULL,
    source_key varchar(122) NOT NULL,
    source_version integer NOT NULL CHECK (source_version > 0),
    definition text NOT NULL,
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    PRIMARY KEY (report_id, published_version)
);
COMMENT ON TABLE public.t_sys_report_version IS '应用统计报表发布记录';
COMMENT ON COLUMN public.t_sys_report_version.report_id IS '报表ID';
COMMENT ON COLUMN public.t_sys_report_version.published_version IS '发布版本';
COMMENT ON COLUMN public.t_sys_report_version.name IS '报表名称';
COMMENT ON COLUMN public.t_sys_report_version.source_key IS '源单据对象键';
COMMENT ON COLUMN public.t_sys_report_version.source_version IS '绑定的源单据发布版本';
COMMENT ON COLUMN public.t_sys_report_version.definition IS '发布内容';
COMMENT ON COLUMN public.t_sys_report_version.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_report_version.create_user IS '创建人ID';
CREATE INDEX ix_report_version_source ON public.t_sys_report_version(source_key, report_id);

CREATE TABLE public.t_sys_app_home (
    application varchar(81) PRIMARY KEY,
    draft text NOT NULL,
    version integer NOT NULL CHECK (version > 0),
    published_version integer NOT NULL DEFAULT 0 CHECK (published_version >= 0),
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    update_time timestamp NOT NULL DEFAULT now(),
    update_user bigint NOT NULL
);
COMMENT ON TABLE public.t_sys_app_home IS '应用首页编排';
COMMENT ON COLUMN public.t_sys_app_home.application IS '领域与应用编码';
COMMENT ON COLUMN public.t_sys_app_home.draft IS '设计草稿';
COMMENT ON COLUMN public.t_sys_app_home.version IS '并发版本';
COMMENT ON COLUMN public.t_sys_app_home.published_version IS '当前发布版本，零表示尚未发布';
COMMENT ON COLUMN public.t_sys_app_home.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_app_home.create_user IS '创建人ID';
COMMENT ON COLUMN public.t_sys_app_home.update_time IS '修改时间';
COMMENT ON COLUMN public.t_sys_app_home.update_user IS '修改人ID';

CREATE TABLE public.t_sys_app_home_version (
    application varchar(81) NOT NULL REFERENCES public.t_sys_app_home(application),
    published_version integer NOT NULL CHECK (published_version > 0),
    definition text NOT NULL,
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    PRIMARY KEY (application, published_version)
);
COMMENT ON TABLE public.t_sys_app_home_version IS '应用首页发布记录';
COMMENT ON COLUMN public.t_sys_app_home_version.application IS '领域与应用编码';
COMMENT ON COLUMN public.t_sys_app_home_version.published_version IS '发布版本';
COMMENT ON COLUMN public.t_sys_app_home_version.definition IS '发布内容';
COMMENT ON COLUMN public.t_sys_app_home_version.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_app_home_version.create_user IS '创建人ID';

CREATE VIEW public.v_sys_published_page AS
SELECT design.feature_id, design.object_key, published.name, design.published_version, 'BILL' AS kind, 'listPage' AS action
  FROM public.t_sys_bill_design design
  JOIN public.t_sys_bill_release published ON published.design_id=design.id AND published.published_version=design.published_version
UNION ALL
SELECT report.feature_id, report.report_key, published.name, report.published_version, 'REPORT', 'query'
  FROM public.t_sys_report report
  JOIN public.t_sys_report_version published ON published.report_id=report.id AND published.published_version=report.published_version;
COMMENT ON VIEW public.v_sys_published_page IS '已发布的页面身份和入口操作，供菜单、功能目录和方案按应用解析';

ALTER TABLE public.t_sys_app_solution_member
    DROP CONSTRAINT t_sys_app_solution_member_kind_check,
    ADD CONSTRAINT t_sys_app_solution_member_kind_check CHECK (kind IN ('BILL', 'RULE', 'FLOW', 'REPORT', 'HOME'));
ALTER TABLE public.t_sys_workspace_member
    DROP CONSTRAINT t_sys_workspace_member_kind_check,
    ADD CONSTRAINT t_sys_workspace_member_kind_check CHECK (kind IN ('BILL', 'RULE', 'FLOW', 'SOLUTION', 'REPORT'));
COMMENT ON COLUMN public.t_sys_app_solution_member.kind IS '单据、转换规则、流程、报表或应用首页';
COMMENT ON COLUMN public.t_sys_app_solution_member.resource_key IS '单据对象键、转换规则编码、流程编码、报表键或首页所属应用';
COMMENT ON COLUMN public.t_sys_app_solution.members IS '选定的单据、规则、流程版本和报表，首页按目录交付';
COMMENT ON COLUMN public.t_sys_workspace_member.kind IS '单据、转换规则、流程、报表或方案';

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000002501, '应用开发-报表目录', 'sys:development:app-workspace:reportCatalog', 570000000000001400, true),
       (570000000000002502, '应用开发-报表设计', 'sys:development:app-workspace:report', 570000000000001400, true),
       (570000000000002503, '应用开发-保存报表', 'sys:development:app-workspace:saveReport', 570000000000001400, true),
       (570000000000002504, '应用开发-发布报表', 'sys:development:app-workspace:publishReport', 570000000000001400, true),
       (570000000000002505, '应用开发-首页编排', 'sys:development:app-workspace:homeLayout', 570000000000001400, true),
       (570000000000002506, '应用开发-保存首页编排', 'sys:development:app-workspace:saveHomeLayout', 570000000000001400, true),
       (570000000000002507, '应用开发-发布首页编排', 'sys:development:app-workspace:publishHomeLayout', 570000000000001400, true);
