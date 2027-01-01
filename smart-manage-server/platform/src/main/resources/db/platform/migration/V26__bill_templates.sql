-- 模板版本指向单据已有的不可变发布记录，复用后的运行定义仍独立归属目标单据。
CREATE TABLE public.t_sys_bill_template (
    number varchar(40) PRIMARY KEY,
    name varchar(100) NOT NULL,
    source_key varchar(120) NOT NULL REFERENCES public.t_sys_bill_design(object_key),
    coverage varchar(12) NOT NULL CHECK (coverage IN ('APPLICATION', 'DOMAIN', 'ALL')),
    description varchar(500) NOT NULL,
    enabled boolean NOT NULL DEFAULT true,
    revision integer NOT NULL CHECK (revision > 0),
    version integer NOT NULL DEFAULT 0,
    update_time timestamp NOT NULL DEFAULT now(),
    update_user bigint NOT NULL
);
COMMENT ON TABLE public.t_sys_bill_template IS '业务模板目录';
COMMENT ON COLUMN public.t_sys_bill_template.number IS '模板编码';
COMMENT ON COLUMN public.t_sys_bill_template.name IS '模板名称';
COMMENT ON COLUMN public.t_sys_bill_template.source_key IS '来源业务对象键';
COMMENT ON COLUMN public.t_sys_bill_template.coverage IS '允许创建和更新的范围，本应用、本领域或全部应用';
COMMENT ON COLUMN public.t_sys_bill_template.description IS '用途说明';
COMMENT ON COLUMN public.t_sys_bill_template.enabled IS '是否允许新建和获取更新';
COMMENT ON COLUMN public.t_sys_bill_template.revision IS '最新模板发布版本';
COMMENT ON COLUMN public.t_sys_bill_template.version IS '目录并发版本';
COMMENT ON COLUMN public.t_sys_bill_template.update_time IS '最后维护时间';
COMMENT ON COLUMN public.t_sys_bill_template.update_user IS '最后维护人';

CREATE TABLE public.t_sys_bill_template_version (
    number varchar(40) NOT NULL REFERENCES public.t_sys_bill_template(number),
    revision integer NOT NULL CHECK (revision > 0),
    release_id bigint NOT NULL REFERENCES public.t_sys_bill_release(id),
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    PRIMARY KEY (number, revision),
    UNIQUE (number, release_id)
);
COMMENT ON TABLE public.t_sys_bill_template_version IS '业务模板版本与不可变来源快照';
COMMENT ON COLUMN public.t_sys_bill_template_version.number IS '模板编码';
COMMENT ON COLUMN public.t_sys_bill_template_version.revision IS '模板发布版本';
COMMENT ON COLUMN public.t_sys_bill_template_version.release_id IS '来源单据发布记录';
COMMENT ON COLUMN public.t_sys_bill_template_version.create_time IS '发布时间';
COMMENT ON COLUMN public.t_sys_bill_template_version.create_user IS '发布人';

CREATE TABLE public.t_sys_bill_design_origin (
    design_id bigint PRIMARY KEY REFERENCES public.t_sys_bill_design(id),
    source_release_id bigint NOT NULL REFERENCES public.t_sys_bill_release(id),
    template_number varchar(40) REFERENCES public.t_sys_bill_template(number),
    adopted_revision integer,
    pending_revision integer,
    CHECK ((template_number IS NULL) = (adopted_revision IS NULL AND pending_revision IS NULL)),
    FOREIGN KEY (template_number, adopted_revision) REFERENCES public.t_sys_bill_template_version(number, revision),
    FOREIGN KEY (template_number, pending_revision) REFERENCES public.t_sys_bill_template_version(number, revision)
);
CREATE INDEX idx_sys_bill_design_origin_template ON public.t_sys_bill_design_origin(template_number);
COMMENT ON TABLE public.t_sys_bill_design_origin IS '独立复制来源及模板采用基线，跟随目标设计锁串行更新';
COMMENT ON COLUMN public.t_sys_bill_design_origin.design_id IS '目标设计标识';
COMMENT ON COLUMN public.t_sys_bill_design_origin.source_release_id IS '最初复制的来源发布记录';
COMMENT ON COLUMN public.t_sys_bill_design_origin.template_number IS '模板编码，独立复制时留空';
COMMENT ON COLUMN public.t_sys_bill_design_origin.adopted_revision IS '随目标单据正式发布确认的模板版本';
COMMENT ON COLUMN public.t_sys_bill_design_origin.pending_revision IS '已合入草稿待发布的模板版本';

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000002601, '单据设计器-查看业务模板', 'sys:development:bill-design:templates', 570000000000000100, true),
       (570000000000002602, '单据设计器-维护业务模板', 'sys:development:bill-design:manageTemplates', 570000000000000100, true);
