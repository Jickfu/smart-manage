CREATE TABLE public.t_demo_travel_cost (
    id bigint PRIMARY KEY,
    parent_id bigint NOT NULL,
    bill_kind varchar(10) NOT NULL CHECK (bill_kind in ('TRAVEL', 'EXPENSE')),
    sort integer NOT NULL,
    cost_date date NOT NULL,
    item varchar(100) NOT NULL,
    amount numeric(16,2) NOT NULL CHECK (amount > 0),
    UNIQUE (bill_kind, parent_id, sort)
);

COMMENT ON TABLE public.t_demo_travel_cost IS '差旅费用明细';
COMMENT ON COLUMN public.t_demo_travel_cost.id IS 'ID';
COMMENT ON COLUMN public.t_demo_travel_cost.parent_id IS '所属单据 ID';
COMMENT ON COLUMN public.t_demo_travel_cost.bill_kind IS '费用所属单据类型，TRAVEL 为预计费用，EXPENSE 为实际费用';
COMMENT ON COLUMN public.t_demo_travel_cost.sort IS '单据内行序号，从一开始';
COMMENT ON COLUMN public.t_demo_travel_cost.cost_date IS '费用日期';
COMMENT ON COLUMN public.t_demo_travel_cost.item IS '费用项目';
COMMENT ON COLUMN public.t_demo_travel_cost.amount IS '金额，单位元，最多两位小数';

CREATE TABLE public.t_demo_travel (
    id bigint PRIMARY KEY,
    number varchar(100) NOT NULL,
    org_id bigint NOT NULL,
    applicant_id bigint NOT NULL,
    biz_date date NOT NULL,
    departure varchar(100) NOT NULL,
    destination varchar(100) NOT NULL,
    start_date date NOT NULL,
    end_date date NOT NULL,
    reason varchar(1000) NOT NULL,
    estimated_amount numeric(18,2) NOT NULL CHECK (estimated_amount > 0),
    bill_status char(1) NOT NULL DEFAULT 'A',
    version integer NOT NULL DEFAULT 0,
    client_key varchar(36) NOT NULL UNIQUE,
    current_instance_id bigint,
    last_outcome varchar(20),
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    UNIQUE (org_id, number),
    CHECK (end_date >= start_date),
    CHECK (bill_status IN ('A','B','C','D'))
);

COMMENT ON TABLE public.t_demo_travel IS '出差申请';
COMMENT ON COLUMN public.t_demo_travel.id IS 'ID';
COMMENT ON COLUMN public.t_demo_travel.number IS '编码';
COMMENT ON COLUMN public.t_demo_travel.org_id IS '所属组织 ID';
COMMENT ON COLUMN public.t_demo_travel.applicant_id IS '出差人用户 ID';
COMMENT ON COLUMN public.t_demo_travel.biz_date IS '业务日期';
COMMENT ON COLUMN public.t_demo_travel.departure IS '出发地';
COMMENT ON COLUMN public.t_demo_travel.destination IS '目的地';
COMMENT ON COLUMN public.t_demo_travel.start_date IS '出差开始日期';
COMMENT ON COLUMN public.t_demo_travel.end_date IS '出差结束日期';
COMMENT ON COLUMN public.t_demo_travel.reason IS '出差事由';
COMMENT ON COLUMN public.t_demo_travel.estimated_amount IS '申请预计费用合计，单位元，保留两位小数';
COMMENT ON COLUMN public.t_demo_travel.bill_status IS '单据状态，取值见标准单据状态';
COMMENT ON COLUMN public.t_demo_travel.version IS '乐观锁版本，修改时必需';
COMMENT ON COLUMN public.t_demo_travel.client_key IS '客户端生成的出差草稿 UUID';
COMMENT ON COLUMN public.t_demo_travel.current_instance_id IS '最近一轮的流程实例 ID，未发起为空';
COMMENT ON COLUMN public.t_demo_travel.last_outcome IS '最近一轮审批结果，未结束为空';
COMMENT ON COLUMN public.t_demo_travel.create_time IS '创建时间';
COMMENT ON COLUMN public.t_demo_travel.update_time IS '更新时间';
COMMENT ON COLUMN public.t_demo_travel.create_user IS '创建人';
COMMENT ON COLUMN public.t_demo_travel.update_user IS '修改人';

CREATE INDEX idx_t_demo_travel_applicant ON public.t_demo_travel (applicant_id, id DESC);
CREATE INDEX idx_t_demo_travel_org ON public.t_demo_travel (org_id, id DESC);

INSERT INTO public.t_sys_feature (id, feature_key, app_id, default_name, default_seq) VALUES
(472000000000000002, 'demo/office/travel', 471000000000000001, '出差申请', 20);
INSERT INTO public.t_sys_permission (id, name, number, feature_id) VALUES
(472000000000000010, '出差申请-入口', 'demo:office:travel', 472000000000000002),
(472000000000000011, '出差申请-列表', 'demo:office:travel:listPage', 472000000000000002),
(472000000000000012, '出差申请-详情', 'demo:office:travel:detail', 472000000000000002),
(472000000000000013, '出差申请-保存', 'demo:office:travel:save', 472000000000000002),
(472000000000000014, '出差申请-提交', 'demo:office:travel:submit', 472000000000000002);
INSERT INTO public.t_sys_menu (id, number, name, level, app_id, permission_id, path, component, icon, sort, feature_id, target_type) VALUES
(472000000000000020, 'travel', '出差申请', 1, 471000000000000001, 472000000000000010,
 '/demo/office/travel', 'demo/office/travel', 'CarOutlined', 20, 472000000000000002, 'INTERNAL_PAGE');
INSERT INTO public.t_sys_number_reference (id, reference_key, feature_id, name, system_preset) VALUES
(472000000000000030, 'demo/office/travel.number', 472000000000000002, '出差申请编号', true);
INSERT INTO public.t_sys_number_rule (id, rule_key, name, pattern, scope_type, reset_period, reference_key, system_preset) VALUES
(472000000000000031, 'demo/office/travel', '出差申请编号', 'TR-{bill.bizDate:yyyyMMdd}-{seq:5}', 'ORG', 'DAY', 'demo/office/travel.number', true);
INSERT INTO public.t_sys_number_rule_segment (id, rule_key, sort, segment_type, value, format, length, separator)
VALUES (472000000000000041, 'demo/office/travel', 1, 'FIXED', 'TR', NULL, NULL, '-'),
       (472000000000000042, 'demo/office/travel', 2, 'DATE', 'bill.bizDate', 'yyyyMMdd', NULL, '-'),
       (472000000000000043, 'demo/office/travel', 3, 'SEQUENCE', NULL, NULL, 5, '');
UPDATE public.t_sys_number_reference SET default_rule_key = 'demo/office/travel' WHERE reference_key = 'demo/office/travel.number';

INSERT INTO public.t_sys_feature_data_object
    (id, feature_id, schema_name, object_name, object_type, object_role, display_name, seq)
VALUES
    (472000000000000051, 472000000000000002, 'public', 't_demo_travel', 'TABLE', 'PRIMARY', '出差申请', 10),
    (472000000000000052, 472000000000000002, 'public', 't_demo_travel_cost', 'TABLE', 'DETAIL', '出差申请费用明细', 20);

CREATE TABLE public.t_demo_expense (
    id bigint PRIMARY KEY,
    number varchar(100) NOT NULL,
    org_id bigint NOT NULL,
    applicant_id bigint NOT NULL,
    biz_date date NOT NULL,
    departure varchar(100) NOT NULL,
    destination varchar(100) NOT NULL,
    start_date date NOT NULL,
    end_date date NOT NULL,
    reason varchar(1000) NOT NULL,
    estimated_amount numeric(18,2) NOT NULL CHECK (estimated_amount > 0),
    bill_status char(1) NOT NULL DEFAULT 'A',
    version integer NOT NULL DEFAULT 0,
    source_id bigint NOT NULL,
    source_number varchar(100) NOT NULL,
    source_instance_id bigint NOT NULL,
    trigger_id bigint,
    actual_amount numeric(18,2) NOT NULL DEFAULT 0 CHECK(actual_amount>=0),
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    UNIQUE (org_id, number),
    CHECK (end_date >= start_date),
    CHECK (bill_status IN ('A','B','C','D')),
    UNIQUE (source_id, source_instance_id)
);

COMMENT ON TABLE public.t_demo_expense IS '差旅报销单';
COMMENT ON COLUMN public.t_demo_expense.id IS 'ID';
COMMENT ON COLUMN public.t_demo_expense.number IS '编码';
COMMENT ON COLUMN public.t_demo_expense.org_id IS '所属组织 ID';
COMMENT ON COLUMN public.t_demo_expense.applicant_id IS '出差人用户 ID';
COMMENT ON COLUMN public.t_demo_expense.biz_date IS '业务日期';
COMMENT ON COLUMN public.t_demo_expense.departure IS '出发地';
COMMENT ON COLUMN public.t_demo_expense.destination IS '目的地';
COMMENT ON COLUMN public.t_demo_expense.start_date IS '出差开始日期';
COMMENT ON COLUMN public.t_demo_expense.end_date IS '出差结束日期';
COMMENT ON COLUMN public.t_demo_expense.reason IS '出差事由';
COMMENT ON COLUMN public.t_demo_expense.estimated_amount IS '申请预计费用合计，单位元，保留两位小数';
COMMENT ON COLUMN public.t_demo_expense.bill_status IS '单据状态，取值见标准单据状态';
COMMENT ON COLUMN public.t_demo_expense.version IS '乐观锁版本，修改时必需';
COMMENT ON COLUMN public.t_demo_expense.source_id IS '来源出差申请 ID';
COMMENT ON COLUMN public.t_demo_expense.source_number IS '来源出差申请编号';
COMMENT ON COLUMN public.t_demo_expense.source_instance_id IS '来源出差申请的本轮审批实例 ID';
COMMENT ON COLUMN public.t_demo_expense.trigger_id IS '触发生成的实际用户 ID，系统触发可为空';
COMMENT ON COLUMN public.t_demo_expense.actual_amount IS '实际费用合计，单位元，草稿未补录时为零';
COMMENT ON COLUMN public.t_demo_expense.create_time IS '创建时间';
COMMENT ON COLUMN public.t_demo_expense.update_time IS '更新时间';
COMMENT ON COLUMN public.t_demo_expense.create_user IS '创建人';
COMMENT ON COLUMN public.t_demo_expense.update_user IS '修改人';

CREATE INDEX idx_t_demo_expense_applicant ON public.t_demo_expense (applicant_id, id DESC);
CREATE INDEX idx_t_demo_expense_org ON public.t_demo_expense (org_id, id DESC);
CREATE INDEX idx_demo_expense_source ON public.t_demo_expense(source_number);
INSERT INTO public.t_sys_feature (id, feature_key, app_id, default_name, default_seq) VALUES
(473000000000000002, 'demo/office/expense', 471000000000000001, '差旅报销单', 30);
INSERT INTO public.t_sys_permission (id, name, number, feature_id) VALUES
(473000000000000010, '差旅报销单-入口', 'demo:office:expense', 473000000000000002),
(473000000000000011, '差旅报销单-列表', 'demo:office:expense:listPage', 473000000000000002),
(473000000000000012, '差旅报销单-详情', 'demo:office:expense:detail', 473000000000000002),
(473000000000000013, '差旅报销单-保存', 'demo:office:expense:save', 473000000000000002);
INSERT INTO public.t_sys_menu (id, number, name, level, app_id, permission_id, path, component, icon, sort, feature_id, target_type) VALUES
(473000000000000020, 'expense', '差旅报销单', 1, 471000000000000001, 473000000000000010,
 '/demo/office/expense', 'demo/office/expense', 'FileTextOutlined', 30, 473000000000000002, 'INTERNAL_PAGE');
INSERT INTO public.t_sys_number_reference (id, reference_key, feature_id, name, system_preset) VALUES
(473000000000000030, 'demo/office/expense.number', 473000000000000002, '差旅报销单编号', true);
INSERT INTO public.t_sys_number_rule (id, rule_key, name, pattern, scope_type, reset_period, reference_key, system_preset) VALUES
(473000000000000031, 'demo/office/expense', '差旅报销单编号', 'EX-{bill.bizDate:yyyyMMdd}-{seq:5}', 'ORG', 'DAY', 'demo/office/expense.number', true);
INSERT INTO public.t_sys_number_rule_segment (id, rule_key, sort, segment_type, value, format, length, separator)
VALUES (473000000000000041, 'demo/office/expense', 1, 'FIXED', 'EX', NULL, NULL, '-'),
       (473000000000000042, 'demo/office/expense', 2, 'DATE', 'bill.bizDate', 'yyyyMMdd', NULL, '-'),
       (473000000000000043, 'demo/office/expense', 3, 'SEQUENCE', NULL, NULL, 5, '');
UPDATE public.t_sys_number_reference SET default_rule_key = 'demo/office/expense' WHERE reference_key = 'demo/office/expense.number';

INSERT INTO public.t_sys_feature_data_object
    (id, feature_id, schema_name, object_name, object_type, object_role, display_name, seq)
VALUES
    (473000000000000051, 473000000000000002, 'public', 't_demo_expense', 'TABLE', 'PRIMARY', '差旅报销单', 10),
    (473000000000000052, 473000000000000002, 'public', 't_demo_travel_cost', 'TABLE', 'DETAIL', '差旅报销单费用明细', 20);
