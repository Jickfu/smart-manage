-- 可选流程领域拥有实例、审批材料和轨迹。平台只维护单据当前或最近一轮的绑定。
CREATE TABLE public.t_sys_bill_approval (
    object_key varchar(120) NOT NULL,
    bill_id bigint NOT NULL,
    instance_id bigint NOT NULL UNIQUE,
    org_id bigint NOT NULL,
    applicant_id bigint NOT NULL,
    definition_version integer NOT NULL CHECK (definition_version > 0),
    outcome varchar(24) CHECK (outcome IN ('APPROVED','REJECTED','WITHDRAWN','TERMINATED')),
    create_time timestamp NOT NULL DEFAULT LOCALTIMESTAMP,
    PRIMARY KEY (object_key,bill_id)
);
COMMENT ON TABLE public.t_sys_bill_approval IS '设计单据最近审批轮次';
COMMENT ON COLUMN public.t_sys_bill_approval.object_key IS '单据对象键';
COMMENT ON COLUMN public.t_sys_bill_approval.bill_id IS '单据ID';
COMMENT ON COLUMN public.t_sys_bill_approval.instance_id IS '最近流程实例ID';
COMMENT ON COLUMN public.t_sys_bill_approval.org_id IS '单据归属组织ID';
COMMENT ON COLUMN public.t_sys_bill_approval.applicant_id IS '本轮申请人ID';
COMMENT ON COLUMN public.t_sys_bill_approval.definition_version IS '提交时单据发布版本';
COMMENT ON COLUMN public.t_sys_bill_approval.outcome IS '本轮结果，审批中为空';
COMMENT ON COLUMN public.t_sys_bill_approval.create_time IS '本轮提交时间';

-- 工作流启动时先登记其实际引用的转换目标，随后在同一事务内绑定审批轮次。
CREATE TABLE public.t_sys_bill_approval_target (
    object_key varchar(120) NOT NULL,
    bill_id bigint NOT NULL,
    target_key varchar(120) NOT NULL,
    PRIMARY KEY (object_key,bill_id,target_key),
    FOREIGN KEY (object_key,bill_id) REFERENCES public.t_sys_bill_approval(object_key,bill_id) DEFERRABLE INITIALLY DEFERRED
);
CREATE INDEX idx_sys_bill_approval_target_key ON public.t_sys_bill_approval_target(target_key);
COMMENT ON TABLE public.t_sys_bill_approval_target IS '审批中流程占用的目标单据定义';
COMMENT ON COLUMN public.t_sys_bill_approval_target.object_key IS '源单据对象键';
COMMENT ON COLUMN public.t_sys_bill_approval_target.bill_id IS '源单据ID';
COMMENT ON COLUMN public.t_sys_bill_approval_target.target_key IS '目标单据对象键';

-- 手工请求和工作流轮次使用不同的服务端防重依据，前端不能提供或复用流程凭证。
ALTER TABLE public.t_sys_bill_push
    ALTER COLUMN request_id DROP NOT NULL,
    ADD COLUMN workflow_instance_id bigint,
    ADD CONSTRAINT chk_sys_bill_push_origin CHECK ((request_id IS NULL) <> (workflow_instance_id IS NULL));
CREATE UNIQUE INDEX uk_sys_bill_push_workflow ON public.t_sys_bill_push
    (org_id,source_key,source_id,workflow_instance_id,rule_id) WHERE workflow_instance_id IS NOT NULL;
COMMENT ON COLUMN public.t_sys_bill_push.workflow_instance_id IS '自动下推所属审批轮次ID';
