CREATE TABLE public.t_demo_leave (
    id bigint PRIMARY KEY,
    number character varying(100) NOT NULL,
    client_key character varying(36) NOT NULL UNIQUE,
    org_id bigint NOT NULL,
    applicant_id bigint NOT NULL,
    biz_date date NOT NULL,
    leave_type character varying(20) NOT NULL,
    start_time timestamp without time zone NOT NULL,
    end_time timestamp without time zone NOT NULL,
    days numeric(6,2) NOT NULL CHECK (days > 0),
    reason character varying(2000) NOT NULL,
    bill_status character(1) DEFAULT 'A'::bpchar NOT NULL,
    current_instance_id bigint,
    last_outcome character varying(20),
    version integer DEFAULT 0 NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    CONSTRAINT ck_demo_leave_period CHECK (end_time > start_time),
    CONSTRAINT ck_demo_leave_status CHECK (bill_status IN ('A', 'B', 'C', 'D')),
    CONSTRAINT uk_demo_leave_org_number UNIQUE (org_id, number)
);

COMMENT ON TABLE public.t_demo_leave IS '办公样板请假申请';
COMMENT ON COLUMN public.t_demo_leave.id IS 'ID';
COMMENT ON COLUMN public.t_demo_leave.number IS '编码';
COMMENT ON COLUMN public.t_demo_leave.client_key IS '客户端稳定建单标识';
COMMENT ON COLUMN public.t_demo_leave.org_id IS '所属组织ID';
COMMENT ON COLUMN public.t_demo_leave.applicant_id IS '申请人ID';
COMMENT ON COLUMN public.t_demo_leave.biz_date IS '业务日期';
COMMENT ON COLUMN public.t_demo_leave.leave_type IS '请假类型';
COMMENT ON COLUMN public.t_demo_leave.start_time IS '开始时间';
COMMENT ON COLUMN public.t_demo_leave.end_time IS '结束时间';
COMMENT ON COLUMN public.t_demo_leave.days IS '人工填写天数，不计算工作日或考勤余额';
COMMENT ON COLUMN public.t_demo_leave.reason IS '原因';
COMMENT ON COLUMN public.t_demo_leave.bill_status IS '单据状态：A暂存，B已提交，C已审核，D已关闭';
COMMENT ON COLUMN public.t_demo_leave.current_instance_id IS '最近流程实例ID';
COMMENT ON COLUMN public.t_demo_leave.last_outcome IS '最近轮次结果';
COMMENT ON COLUMN public.t_demo_leave.version IS '乐观锁版本';
COMMENT ON COLUMN public.t_demo_leave.create_time IS '创建时间';
COMMENT ON COLUMN public.t_demo_leave.update_time IS '更新时间';
COMMENT ON COLUMN public.t_demo_leave.create_user IS '创建人';
COMMENT ON COLUMN public.t_demo_leave.update_user IS '修改人';

CREATE INDEX idx_demo_leave_owner ON public.t_demo_leave (applicant_id, id DESC);
CREATE INDEX idx_demo_leave_org ON public.t_demo_leave (org_id, id DESC);

CREATE TABLE public.t_demo_leave_attachment_entry (
    id bigint PRIMARY KEY,
    parent_id bigint NOT NULL,
    attachment_id bigint NOT NULL,
    CONSTRAINT uk_demo_leave_attachment_entry UNIQUE (parent_id, attachment_id)
);

COMMENT ON TABLE public.t_demo_leave_attachment_entry IS '当前请假单选择的附件';
COMMENT ON COLUMN public.t_demo_leave_attachment_entry.id IS 'ID';
COMMENT ON COLUMN public.t_demo_leave_attachment_entry.parent_id IS '所属主单ID';
COMMENT ON COLUMN public.t_demo_leave_attachment_entry.attachment_id IS '附件ID';

CREATE TABLE public.t_demo_leave_attachment_snapshot (
    id bigint PRIMARY KEY,
    leave_id bigint NOT NULL,
    instance_id bigint NOT NULL,
    attachment_id bigint NOT NULL,
    CONSTRAINT uk_demo_leave_attachment_snapshot UNIQUE (instance_id, attachment_id)
);

COMMENT ON TABLE public.t_demo_leave_attachment_snapshot IS '每轮不可变附件引用，用于保留和精确授权';
COMMENT ON COLUMN public.t_demo_leave_attachment_snapshot.id IS 'ID';
COMMENT ON COLUMN public.t_demo_leave_attachment_snapshot.leave_id IS '请假单ID';
COMMENT ON COLUMN public.t_demo_leave_attachment_snapshot.instance_id IS '流程实例ID';
COMMENT ON COLUMN public.t_demo_leave_attachment_snapshot.attachment_id IS '附件ID';

CREATE INDEX idx_demo_leave_attachment_snapshot_file
    ON public.t_demo_leave_attachment_snapshot (leave_id, attachment_id);

INSERT INTO public.t_sys_app (id, name, number, icon, domain_id, seq) VALUES
(471000000000000001, '办公样板', 'office', 'CalendarOutlined', 430000000000000001, 20);
INSERT INTO public.t_sys_feature (id, feature_key, app_id, default_name, default_seq) VALUES
(471000000000000002, 'demo/office/leave', 471000000000000001, '请假申请', 10);
INSERT INTO public.t_sys_permission (id, name, number, feature_id) VALUES
(471000000000000010, '请假申请-入口', 'demo:office:leave', 471000000000000002),
(471000000000000011, '请假申请-列表', 'demo:office:leave:listPage', 471000000000000002),
(471000000000000012, '请假申请-详情', 'demo:office:leave:detail', 471000000000000002),
(471000000000000013, '请假申请-保存', 'demo:office:leave:save', 471000000000000002),
(471000000000000014, '请假申请-提交', 'demo:office:leave:submit', 471000000000000002),
(471000000000000015, '请假申请-删除', 'demo:office:leave:delete', 471000000000000002);
INSERT INTO public.t_sys_menu (id, number, name, level, app_id, permission_id, path, component, icon, sort, feature_id, target_type) VALUES
(471000000000000020, 'leave', '请假申请', 1, 471000000000000001, 471000000000000010,
 '/demo/office/leave', 'demo/office/leave', 'CalendarOutlined', 10, 471000000000000002, 'INTERNAL_PAGE');
INSERT INTO public.t_sys_number_reference (id, reference_key, feature_id, name, system_preset) VALUES
(471000000000000030, 'demo/office/leave.number', 471000000000000002, '请假申请编号', true);
INSERT INTO public.t_sys_number_rule (id, rule_key, name, pattern, scope_type, reset_period, reference_key, system_preset) VALUES
(471000000000000031, 'demo/office/leave', '请假申请编号', 'LV-{bill.bizDate:yyyyMMdd}-{seq:5}', 'ORG', 'DAY', 'demo/office/leave.number', true);
INSERT INTO public.t_sys_number_rule_segment (id, rule_key, sort, segment_type, value, format, length, separator)
VALUES (471000000000000041, 'demo/office/leave', 1, 'FIXED', 'LV', NULL, NULL, '-'),
       (471000000000000042, 'demo/office/leave', 2, 'DATE', 'bill.bizDate', 'yyyyMMdd', NULL, '-'),
       (471000000000000043, 'demo/office/leave', 3, 'SEQUENCE', NULL, NULL, 5, '');
UPDATE public.t_sys_number_reference SET default_rule_key = 'demo/office/leave' WHERE reference_key = 'demo/office/leave.number';

INSERT INTO public.t_sys_feature_data_object
    (id, feature_id, schema_name, object_name, object_type, object_role, display_name, seq)
VALUES
    (471000000000000051, 471000000000000002, 'public', 't_demo_leave', 'TABLE', 'PRIMARY', '请假申请', 10),
    (471000000000000052, 471000000000000002, 'public', 't_demo_leave_attachment_entry', 'TABLE', 'RELATION', '请假单附件', 20),
    (471000000000000053, 471000000000000002, 'public', 't_demo_leave_attachment_snapshot', 'TABLE', 'HISTORY', '请假审批材料', 30);
