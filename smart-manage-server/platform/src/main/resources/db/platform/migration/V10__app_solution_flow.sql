-- 流程和同编码的转换规则分别纳管，沿用原有复合主键与来源基线。
ALTER TABLE public.t_sys_app_solution_member
    DROP CONSTRAINT t_sys_app_solution_member_kind_check,
    ADD CONSTRAINT t_sys_app_solution_member_kind_check CHECK (kind IN ('BILL', 'RULE', 'FLOW'));

COMMENT ON COLUMN public.t_sys_app_solution_member.kind IS '资源类型，单据、转换规则或流程';
COMMENT ON COLUMN public.t_sys_app_solution_member.resource_key IS '单据对象键、转换规则编码或流程编码';
COMMENT ON COLUMN public.t_sys_app_solution.members IS '受管单据与规则的稳定键、选定流程的编码与发布版本';
