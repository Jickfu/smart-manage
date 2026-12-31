-- 下推当时的字段保护随关联持久化，后续设计调整不改变已生成草稿的补录边界。
CREATE INDEX idx_sys_bill_push_active_target ON public.t_sys_bill_push(target_key, target_id) WHERE deleted_at IS NULL;
CREATE TABLE public.t_sys_bill_push_field (
    push_id bigint NOT NULL REFERENCES public.t_sys_bill_push(id),
    field_id varchar(80) NOT NULL,
    PRIMARY KEY (push_id, field_id)
);
COMMENT ON TABLE public.t_sys_bill_push_field IS '下推生成时受保护的目标字段';
COMMENT ON COLUMN public.t_sys_bill_push_field.push_id IS '下推记录ID';
COMMENT ON COLUMN public.t_sys_bill_push_field.field_id IS '目标单头字段稳定标识';

CREATE TABLE public.t_sys_bill_create_receipt (
    org_id bigint NOT NULL,
    create_user bigint NOT NULL,
    request_id uuid NOT NULL,
    object_key varchar(120) NOT NULL,
    bill_id bigint NOT NULL,
    digest varchar(64) NOT NULL,
    create_time timestamp NOT NULL DEFAULT LOCALTIMESTAMP,
    PRIMARY KEY (org_id, create_user, request_id)
);
COMMENT ON TABLE public.t_sys_bill_create_receipt IS '设计单据及资料的新增操作回执';
COMMENT ON COLUMN public.t_sys_bill_create_receipt.org_id IS '请求时所在组织ID';
COMMENT ON COLUMN public.t_sys_bill_create_receipt.create_user IS '请求人ID';
COMMENT ON COLUMN public.t_sys_bill_create_receipt.request_id IS '新增请求标识';
COMMENT ON COLUMN public.t_sys_bill_create_receipt.object_key IS '对象键';
COMMENT ON COLUMN public.t_sys_bill_create_receipt.bill_id IS '新增结果ID';
COMMENT ON COLUMN public.t_sys_bill_create_receipt.digest IS '操作类型与完整请求摘要';
COMMENT ON COLUMN public.t_sys_bill_create_receipt.create_time IS '回执时间';

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000001901, '应用开发-投用检查', 'sys:development:app-workspace:readiness', 570000000000001400, true);
