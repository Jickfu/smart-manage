-- 完整保留领域、应用、对象三个编码。已登记的附件和对象存储键均无需搬迁。
ALTER TABLE public.t_sys_biz_attachment ALTER COLUMN biz_type TYPE varchar(120);

-- 正式归属由附件模块维护。当前选材随单据保存替换，审批引用按轮次独立留存。
CREATE TABLE public.t_sys_bill_attachment (
    object_key varchar(120) NOT NULL,
    bill_id bigint NOT NULL,
    attachment_id bigint NOT NULL REFERENCES public.t_sys_attachment(id),
    PRIMARY KEY (object_key,bill_id,attachment_id)
);
COMMENT ON TABLE public.t_sys_bill_attachment IS '设计单据当前选择的附件';
COMMENT ON COLUMN public.t_sys_bill_attachment.object_key IS '单据对象键';
COMMENT ON COLUMN public.t_sys_bill_attachment.bill_id IS '单据ID';
COMMENT ON COLUMN public.t_sys_bill_attachment.attachment_id IS '附件ID';

CREATE TABLE public.t_sys_bill_attachment_snapshot (
    object_key varchar(120) NOT NULL,
    bill_id bigint NOT NULL,
    attachment_id bigint NOT NULL REFERENCES public.t_sys_attachment(id),
    instance_id bigint NOT NULL,
    PRIMARY KEY (object_key,bill_id,attachment_id,instance_id),
    FOREIGN KEY (object_key,bill_id) REFERENCES public.t_sys_bill_approval(object_key,bill_id)
);
COMMENT ON TABLE public.t_sys_bill_attachment_snapshot IS '设计单据历史审批轮次的附件引用';
COMMENT ON COLUMN public.t_sys_bill_attachment_snapshot.object_key IS '单据对象键';
COMMENT ON COLUMN public.t_sys_bill_attachment_snapshot.bill_id IS '单据ID';
COMMENT ON COLUMN public.t_sys_bill_attachment_snapshot.attachment_id IS '冻结在本轮审批材料中的附件ID';
COMMENT ON COLUMN public.t_sys_bill_attachment_snapshot.instance_id IS '引用此附件的审批实例ID';
