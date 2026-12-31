-- 既有引用和规则仍由业务模块管理，不改变默认绑定与历史计数器。
ALTER TABLE public.t_sys_number_reference
    ADD COLUMN design_kind varchar(20),
    ADD COLUMN rule_source varchar(10),
    ADD CONSTRAINT ck_sys_number_reference_design
        CHECK ((design_kind IS NULL AND rule_source IS NULL)
            OR (design_kind IS NOT NULL AND design_kind IN ('BILL', 'MASTER_ORG', 'MASTER_GLOBAL')
                AND (rule_source IS NULL OR rule_source IN ('MANAGED', 'LOCAL'))));

COMMENT ON COLUMN public.t_sys_number_reference.design_kind IS '设计对象类型，BILL 单据、MASTER_ORG 组织资料、MASTER_GLOBAL 全局资料，空为代码引用';
COMMENT ON COLUMN public.t_sys_number_reference.rule_source IS '已发布对象的自动编号来源，MANAGED 随方案、LOCAL 目标环境，空表示未启用';

ALTER TABLE public.t_sys_number_rule ADD COLUMN managed boolean NOT NULL DEFAULT false;
COMMENT ON COLUMN public.t_sys_number_rule.managed IS '是否由设计对象发布维护，规则和计数器随对象保留';

CREATE UNIQUE INDEX uk_sys_number_rule_managed ON public.t_sys_number_rule(reference_key) WHERE managed;
