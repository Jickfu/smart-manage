-- 授权属于目标环境，和设计版本分开保存。在设计行上串行化授权替换、发布和运行请求。
ALTER TABLE public.t_sys_bill_design ADD COLUMN field_access_version integer NOT NULL DEFAULT 0;
COMMENT ON COLUMN public.t_sys_bill_design.field_access_version IS '字段授权版本号';

CREATE TABLE public.t_sys_bill_field_access (
    object_key varchar(120) NOT NULL REFERENCES public.t_sys_bill_design(object_key),
    field_id varchar(120) NOT NULL,
    role_id bigint REFERENCES public.t_sys_role(id) ON DELETE SET NULL,
    writable boolean NOT NULL,
    UNIQUE (object_key,field_id,role_id)
);
CREATE INDEX idx_sys_bill_field_access_role ON public.t_sys_bill_field_access(role_id);
COMMENT ON TABLE public.t_sys_bill_field_access IS '设计对象本地字段授权，字段无记录时沿用操作和行权限';
COMMENT ON COLUMN public.t_sys_bill_field_access.object_key IS '业务对象键';
COMMENT ON COLUMN public.t_sys_bill_field_access.field_id IS '已发布字段的稳定标识';
COMMENT ON COLUMN public.t_sys_bill_field_access.role_id IS '获准读取的角色，空值保留字段管控且不授权，删除最后一个角色不会意外开放';
COMMENT ON COLUMN public.t_sys_bill_field_access.writable IS '获准读取的角色是否同时可写';

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000002101, '单据设计器-字段权限', 'sys:development:bill-design:fieldAccess', 570000000000000100, true),
       (570000000000002102, '单据设计器-保存字段权限', 'sys:development:bill-design:saveFieldAccess', 570000000000000100, true);
