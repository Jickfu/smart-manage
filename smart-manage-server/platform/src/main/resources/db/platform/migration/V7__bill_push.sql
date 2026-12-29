-- 一次下推仅生成一个目标。保留参与转换的规则版本和请求身份，目标删除后也不可重用请求。
CREATE TABLE public.t_sys_bill_push (
    id bigint PRIMARY KEY,
    org_id bigint NOT NULL,
    create_user bigint NOT NULL,
    request_id varchar(36) NOT NULL,
    rule_id bigint NOT NULL,
    published_version integer NOT NULL,
    source_key varchar(120) NOT NULL,
    source_id bigint NOT NULL,
    source_version integer NOT NULL,
    business_date date NOT NULL,
    target_key varchar(120) NOT NULL,
    target_id bigint NOT NULL,
    target_number varchar(255) NOT NULL,
    create_time timestamp NOT NULL DEFAULT LOCALTIMESTAMP,
    deleted_at timestamp,
    deleted_by bigint,
    version integer NOT NULL DEFAULT 0,
    FOREIGN KEY (rule_id, published_version) REFERENCES public.t_sys_bill_conversion_release(rule_id, published_version),
    UNIQUE (org_id, create_user, request_id),
    UNIQUE (org_id, target_key, target_id),
    CHECK ((deleted_at IS NULL) = (deleted_by IS NULL))
);
CREATE INDEX idx_sys_bill_push_source ON public.t_sys_bill_push(org_id, source_key, source_id, rule_id);

CREATE TABLE public.t_sys_bill_push_row (
    push_id bigint NOT NULL REFERENCES public.t_sys_bill_push(id),
    source_entry varchar(80) NOT NULL,
    source_row_id bigint NOT NULL,
    target_entry varchar(80) NOT NULL,
    target_row_id bigint NOT NULL,
    deleted_at timestamp,
    PRIMARY KEY (push_id, target_entry, target_row_id)
);

-- 与规则分开记账。反写时按原发布版本的目标字段取值，冲回仅扣除本次关系已入账的贡献。
CREATE TABLE public.t_sys_bill_push_amount (
    push_id bigint NOT NULL REFERENCES public.t_sys_bill_push(id),
    source_field varchar(80) NOT NULL,
    target_field varchar(80) NOT NULL,
    contribution numeric NOT NULL,
    PRIMARY KEY (push_id, source_field)
);
COMMENT ON TABLE public.t_sys_bill_push IS '单据下推记录';
COMMENT ON COLUMN public.t_sys_bill_push.id IS 'ID';
COMMENT ON COLUMN public.t_sys_bill_push.org_id IS '组织ID';
COMMENT ON COLUMN public.t_sys_bill_push.create_user IS '发起人ID';
COMMENT ON COLUMN public.t_sys_bill_push.request_id IS '幂等请求标识';
COMMENT ON COLUMN public.t_sys_bill_push.rule_id IS '转换规则ID';
COMMENT ON COLUMN public.t_sys_bill_push.published_version IS '规则发布版本';
COMMENT ON COLUMN public.t_sys_bill_push.source_key IS '源对象键';
COMMENT ON COLUMN public.t_sys_bill_push.source_id IS '源单ID';
COMMENT ON COLUMN public.t_sys_bill_push.source_version IS '源单数据版本';
COMMENT ON COLUMN public.t_sys_bill_push.business_date IS '下推业务日期';
COMMENT ON COLUMN public.t_sys_bill_push.target_key IS '目标对象键';
COMMENT ON COLUMN public.t_sys_bill_push.target_id IS '目标单ID';
COMMENT ON COLUMN public.t_sys_bill_push.target_number IS '生成时的目标单号';
COMMENT ON COLUMN public.t_sys_bill_push.create_time IS '下推时间';
COMMENT ON COLUMN public.t_sys_bill_push.deleted_at IS '目标单删除时间';
COMMENT ON COLUMN public.t_sys_bill_push.deleted_by IS '删除人ID';
COMMENT ON COLUMN public.t_sys_bill_push.version IS '并发版本';
COMMENT ON TABLE public.t_sys_bill_push_row IS '下推明细关联';
COMMENT ON COLUMN public.t_sys_bill_push_row.push_id IS '下推ID';
COMMENT ON COLUMN public.t_sys_bill_push_row.source_entry IS '源分录稳定标识';
COMMENT ON COLUMN public.t_sys_bill_push_row.source_row_id IS '源行ID';
COMMENT ON COLUMN public.t_sys_bill_push_row.target_entry IS '目标分录稳定标识';
COMMENT ON COLUMN public.t_sys_bill_push_row.target_row_id IS '目标行ID';
COMMENT ON COLUMN public.t_sys_bill_push_row.deleted_at IS '目标行删除时间';
COMMENT ON TABLE public.t_sys_bill_push_amount IS '下推关系的累计反写贡献';
COMMENT ON COLUMN public.t_sys_bill_push_amount.push_id IS '下推ID';
COMMENT ON COLUMN public.t_sys_bill_push_amount.source_field IS '源单累计字段标识';
COMMENT ON COLUMN public.t_sys_bill_push_amount.target_field IS '目标单贡献字段标识';
COMMENT ON COLUMN public.t_sys_bill_push_amount.contribution IS '最近贡献值';
