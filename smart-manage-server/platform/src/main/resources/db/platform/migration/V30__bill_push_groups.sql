-- 原回执仍作为单据关联。新请求可产生多个目标组，每组可接收多条来源。
CREATE TABLE public.t_sys_bill_push_request (
    id bigint PRIMARY KEY,
    org_id bigint NOT NULL,
    create_user bigint NOT NULL,
    request_id varchar(36) NOT NULL,
    fingerprint varchar(64) NOT NULL,
    create_time timestamp NOT NULL DEFAULT LOCALTIMESTAMP,
    UNIQUE (org_id,create_user,request_id)
);
COMMENT ON TABLE public.t_sys_bill_push_request IS '多单下推请求';
COMMENT ON COLUMN public.t_sys_bill_push_request.id IS '请求主键';
COMMENT ON COLUMN public.t_sys_bill_push_request.org_id IS '当前组织';
COMMENT ON COLUMN public.t_sys_bill_push_request.create_user IS '执行用户';
COMMENT ON COLUMN public.t_sys_bill_push_request.request_id IS '请求幂等标识';
COMMENT ON COLUMN public.t_sys_bill_push_request.fingerprint IS '首次确认的输入摘要';
COMMENT ON COLUMN public.t_sys_bill_push_request.create_time IS '执行时间';

CREATE TABLE public.t_sys_bill_push_group (
    id bigint PRIMARY KEY,
    parent_id bigint NOT NULL REFERENCES public.t_sys_bill_push_request(id),
    sort integer NOT NULL CHECK (sort >= 0),
    target_key varchar(120) NOT NULL,
    target_id bigint NOT NULL,
    target_version integer NOT NULL,
    appended boolean NOT NULL,
    UNIQUE(parent_id, sort)
);
COMMENT ON TABLE public.t_sys_bill_push_group IS '一次分单或追加的目标组';
COMMENT ON COLUMN public.t_sys_bill_push_group.id IS '组标识';
COMMENT ON COLUMN public.t_sys_bill_push_group.parent_id IS '所属请求';
COMMENT ON COLUMN public.t_sys_bill_push_group.sort IS '原始分组顺序';
COMMENT ON COLUMN public.t_sys_bill_push_group.target_key IS '目标对象键';
COMMENT ON COLUMN public.t_sys_bill_push_group.target_id IS '目标单据ID';
COMMENT ON COLUMN public.t_sys_bill_push_group.target_version IS '本次保存后的业务版本';
COMMENT ON COLUMN public.t_sys_bill_push_group.appended IS '本次是否为追加';
CREATE UNIQUE INDEX uk_sys_bill_push_group_created ON public.t_sys_bill_push_group(target_key,target_id) WHERE NOT appended;

-- 旧单据和流程仍以原ID回放，保留单目标接口上的唯一性。批量请求的来源身份集中在请求表。
ALTER TABLE public.t_sys_bill_push
    DROP CONSTRAINT t_sys_bill_push_org_id_target_key_target_id_key,
    DROP CONSTRAINT chk_sys_bill_push_origin,
    ADD COLUMN batch_group_id bigint REFERENCES public.t_sys_bill_push_group(id),
    ADD CONSTRAINT chk_sys_bill_push_origin CHECK (num_nonnulls(request_id,workflow_instance_id,batch_group_id) = 1);
COMMENT ON COLUMN public.t_sys_bill_push.batch_group_id IS '多单下推目标组，单目标及流程请求留空';
CREATE UNIQUE INDEX uk_sys_bill_push_single_target ON public.t_sys_bill_push(org_id,target_key,target_id) WHERE batch_group_id IS NULL;
CREATE INDEX idx_sys_bill_push_target ON public.t_sys_bill_push(org_id,target_key,target_id);
CREATE INDEX idx_sys_bill_push_group ON public.t_sys_bill_push(batch_group_id) WHERE batch_group_id IS NOT NULL;
ALTER TABLE public.t_sys_bill_push_row ADD COLUMN allocation_id bigint GENERATED ALWAYS AS IDENTITY UNIQUE;
COMMENT ON COLUMN public.t_sys_bill_push_row.allocation_id IS '分配标识，独立于目标行及展示顺序';
