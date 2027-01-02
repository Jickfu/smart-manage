ALTER TABLE public.t_sys_app_solution_member
    DROP CONSTRAINT t_sys_app_solution_member_kind_check,
    ADD CONSTRAINT t_sys_app_solution_member_kind_check CHECK (kind IN ('BILL', 'RULE', 'FLOW', 'REPORT', 'HOME', 'PRINT'));
COMMENT ON COLUMN public.t_sys_app_solution_member.kind IS '单据、转换规则、流程、报表、应用首页或打印模板';

-- 补登记输出权限，不自动给已有角色增加查看、导出或打印能力。
INSERT INTO public.t_sys_permission (id,name,number,feature_id,source)
SELECT 570000000032000000 + row_number() OVER (ORDER BY page.feature_id,action.code),
       page.name || '-' || action.label, replace(page.object_key,'.',':') || ':' || action.code,page.feature_id,'SYSTEM'
FROM public.v_sys_published_page page
CROSS JOIN (VALUES ('print','打印'),('export','导出')) action(code,label)
WHERE page.kind='REPORT' OR (page.kind='BILL' AND action.code='print' AND NOT EXISTS (
    SELECT 1 FROM public.t_sys_bill_design design
    JOIN public.t_sys_bill_release published ON published.design_id=design.id AND published.published_version=design.published_version
    WHERE design.feature_id=page.feature_id AND published.definition::jsonb#>>'{definition,masterData}' IS NOT NULL
));

INSERT INTO public.t_sys_permission(id,name,number,feature_id,administrator_only) VALUES
    (570000000000003201,'应用开发-打印模板','sys:development:app-workspace:printTemplates',570000000000001400,true),
    (570000000000003202,'应用开发-保存打印模板','sys:development:app-workspace:savePrintTemplate',570000000000001400,true),
    (570000000000003203,'应用开发-发布打印模板','sys:development:app-workspace:publishPrintTemplate',570000000000001400,true);

CREATE TABLE public.t_sys_print_template (
    template_key varchar(122) PRIMARY KEY,
    source_key varchar(122) NOT NULL,
    purpose varchar(16) NOT NULL CHECK (purpose IN ('BILL','REPORT')),
    draft text NOT NULL,
    version integer NOT NULL CHECK (version>0),
    published_version integer NOT NULL DEFAULT 0 CHECK (published_version>=0),
    active_default boolean NOT NULL DEFAULT false,
    update_user bigint NOT NULL,
    update_time timestamp NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_sys_print_template_default ON public.t_sys_print_template(source_key,purpose) WHERE active_default;
COMMENT ON TABLE public.t_sys_print_template IS '应用内独立管理的打印模板草稿和发布指针';
COMMENT ON COLUMN public.t_sys_print_template.template_key IS '领域、应用和打印模板编码';
COMMENT ON COLUMN public.t_sys_print_template.source_key IS '单据或报表业务键';
COMMENT ON COLUMN public.t_sys_print_template.purpose IS '单据或报表用途';
COMMENT ON COLUMN public.t_sys_print_template.draft IS '当前版式草稿';
COMMENT ON COLUMN public.t_sys_print_template.version IS '并发版本';
COMMENT ON COLUMN public.t_sys_print_template.published_version IS '当前发布版本，零表示尚未发布';
COMMENT ON COLUMN public.t_sys_print_template.active_default IS '当前发布版是否为启用的默认模板';
COMMENT ON COLUMN public.t_sys_print_template.update_user IS '修改人ID';
COMMENT ON COLUMN public.t_sys_print_template.update_time IS '修改时间';

CREATE TABLE public.t_sys_print_version (
    template_key varchar(122) NOT NULL REFERENCES public.t_sys_print_template(template_key),
    published_version integer NOT NULL CHECK (published_version>0),
    definition text NOT NULL,
    create_user bigint NOT NULL,
    create_time timestamp NOT NULL DEFAULT now(),
    PRIMARY KEY(template_key,published_version)
);
COMMENT ON TABLE public.t_sys_print_version IS '打印版式不可变发布记录';
COMMENT ON COLUMN public.t_sys_print_version.template_key IS '打印模板键';
COMMENT ON COLUMN public.t_sys_print_version.published_version IS '发布版本';
COMMENT ON COLUMN public.t_sys_print_version.definition IS '绑定来源版本与完整纸张布局';
COMMENT ON COLUMN public.t_sys_print_version.create_user IS '创建人ID';
COMMENT ON COLUMN public.t_sys_print_version.create_time IS '创建时间';

CREATE TABLE public.t_sys_output_access (
    artifact_id bigint PRIMARY KEY REFERENCES public.t_sys_file_artifact(id) ON DELETE CASCADE,
    org_id bigint NOT NULL,
    request text NOT NULL,
    digest varchar(64) NOT NULL
);
COMMENT ON TABLE public.t_sys_output_access IS '输出制品下载的授权复核条件，不保存报表数据';
COMMENT ON COLUMN public.t_sys_output_access.artifact_id IS '文件制品ID';
COMMENT ON COLUMN public.t_sys_output_access.org_id IS '生成时任职组织ID';
COMMENT ON COLUMN public.t_sys_output_access.request IS '模板、版本、单据标识或查询筛选条件';
COMMENT ON COLUMN public.t_sys_output_access.digest IS '原授权输出快照摘要';
