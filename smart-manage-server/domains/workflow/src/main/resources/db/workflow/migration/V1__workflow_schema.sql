CREATE TABLE t_workflow_design (
    id bigint PRIMARY KEY,
    code text NOT NULL,
    name text NOT NULL,
    business_type text NOT NULL,
    model text NOT NULL,
    published_version integer NOT NULL,
    create_user bigint NOT NULL,
    update_time timestamp NOT NULL,
    version integer NOT NULL DEFAULT 0,
    create_time timestamp,
    update_user bigint
);
COMMENT ON TABLE t_workflow_design IS '流程定义草稿';
COMMENT ON COLUMN t_workflow_design.id IS 'ID';
COMMENT ON COLUMN t_workflow_design.code IS '流程编码';
COMMENT ON COLUMN t_workflow_design.name IS '名称';
COMMENT ON COLUMN t_workflow_design.business_type IS '来源业务标识';
COMMENT ON COLUMN t_workflow_design.model IS '含节点、连线、变量及布局的流程图 JSON';
COMMENT ON COLUMN t_workflow_design.published_version IS '发布版本号，零表示尚未发布';
COMMENT ON COLUMN t_workflow_design.create_user IS '创建人';
COMMENT ON COLUMN t_workflow_design.update_time IS '修改时间';
COMMENT ON COLUMN t_workflow_design.version IS '乐观锁版本号';
COMMENT ON COLUMN t_workflow_design.create_time IS '创建时间';
COMMENT ON COLUMN t_workflow_design.update_user IS '修改人';

CREATE TABLE t_workflow_release (
    id bigint PRIMARY KEY,
    definition_id bigint NOT NULL,
    code text NOT NULL,
    name text NOT NULL,
    business_type text NOT NULL,
    model text NOT NULL,
    published_version integer NOT NULL,
    creator_id bigint NOT NULL,
    update_time timestamp NOT NULL,
    version integer NOT NULL DEFAULT 0,
    automation_authorized boolean,
    authorization_user_id bigint,
    authorization_time timestamp,
    authorization_reason text
);
COMMENT ON TABLE t_workflow_release IS '不可变发布版本';
COMMENT ON COLUMN t_workflow_release.id IS 'ID';
COMMENT ON COLUMN t_workflow_release.definition_id IS '流程定义标识';
COMMENT ON COLUMN t_workflow_release.code IS '流程编码';
COMMENT ON COLUMN t_workflow_release.name IS '名称';
COMMENT ON COLUMN t_workflow_release.business_type IS '来源业务标识';
COMMENT ON COLUMN t_workflow_release.model IS '含节点、连线、变量及布局的流程图 JSON';
COMMENT ON COLUMN t_workflow_release.published_version IS '发布版本号，零表示尚未发布';
COMMENT ON COLUMN t_workflow_release.creator_id IS '创建者标识';
COMMENT ON COLUMN t_workflow_release.update_time IS '修改时间';
COMMENT ON COLUMN t_workflow_release.version IS '乐观锁版本号';
COMMENT ON COLUMN t_workflow_release.automation_authorized IS '受限自动执行授权，普通版本为空';
COMMENT ON COLUMN t_workflow_release.authorization_user_id IS '变更授权的管理员';
COMMENT ON COLUMN t_workflow_release.authorization_time IS '授权变更时间';
COMMENT ON COLUMN t_workflow_release.authorization_reason IS '最近一次授权变更原因';

CREATE TABLE t_workflow_binding (
    id bigint PRIMARY KEY,
    definition_id bigint NOT NULL,
    release_id bigint NOT NULL,
    business_type text NOT NULL,
    name text NOT NULL,
    org_id bigint,
    org_name text,
    definition_name text NOT NULL,
    published_version integer NOT NULL,
    include_children boolean NOT NULL,
    priority integer NOT NULL,
    condition text,
    enabled boolean NOT NULL,
    update_time timestamp NOT NULL,
    version integer NOT NULL DEFAULT 0,
    create_time timestamp,
    create_user bigint,
    update_user bigint
);
COMMENT ON TABLE t_workflow_binding IS '组织流程方案';
COMMENT ON COLUMN t_workflow_binding.id IS 'ID';
COMMENT ON COLUMN t_workflow_binding.definition_id IS '流程定义标识';
COMMENT ON COLUMN t_workflow_binding.release_id IS '不可变发布版本标识';
COMMENT ON COLUMN t_workflow_binding.business_type IS '来源业务标识';
COMMENT ON COLUMN t_workflow_binding.name IS '名称';
COMMENT ON COLUMN t_workflow_binding.org_id IS '业务组织标识，方案为空时适用于全部组织';
COMMENT ON COLUMN t_workflow_binding.org_name IS '组织名称';
COMMENT ON COLUMN t_workflow_binding.definition_name IS '流程名称';
COMMENT ON COLUMN t_workflow_binding.published_version IS '发布版本号，零表示尚未发布';
COMMENT ON COLUMN t_workflow_binding.include_children IS '是否包含下级组织';
COMMENT ON COLUMN t_workflow_binding.priority IS '匹配优先级，数值越大优先级越高';
COMMENT ON COLUMN t_workflow_binding.condition IS '启动条件树 JSON，空表示不限制';
COMMENT ON COLUMN t_workflow_binding.enabled IS '是否启用';
COMMENT ON COLUMN t_workflow_binding.update_time IS '修改时间';
COMMENT ON COLUMN t_workflow_binding.version IS '乐观锁版本号';
COMMENT ON COLUMN t_workflow_binding.create_time IS '创建时间';
COMMENT ON COLUMN t_workflow_binding.create_user IS '创建人';
COMMENT ON COLUMN t_workflow_binding.update_user IS '修改人';

CREATE TABLE t_workflow_binding_history (
    id bigint PRIMARY KEY,
    binding_id bigint NOT NULL,
    revision integer NOT NULL,
    operation text NOT NULL CHECK (operation IN ('CREATE', 'EDIT', 'ENABLE', 'DISABLE')),
    actor_id bigint NOT NULL,
    change_time timestamp NOT NULL,
    name text NOT NULL,
    definition_id bigint NOT NULL,
    release_id bigint NOT NULL,
    business_type text NOT NULL,
    definition_name text NOT NULL,
    published_version integer NOT NULL,
    org_id bigint,
    org_name text,
    include_children boolean NOT NULL,
    priority integer NOT NULL,
    condition text,
    enabled boolean NOT NULL,
    UNIQUE (binding_id, revision)
);
COMMENT ON TABLE t_workflow_binding_history IS '组织流程方案变更历史';
COMMENT ON COLUMN t_workflow_binding_history.id IS 'ID';
COMMENT ON COLUMN t_workflow_binding_history.binding_id IS '组织流程方案标识';
COMMENT ON COLUMN t_workflow_binding_history.revision IS '变更后的方案版本号';
COMMENT ON COLUMN t_workflow_binding_history.operation IS '操作类型，CREATE 新建，EDIT 修改，ENABLE 启用，DISABLE 停用';
COMMENT ON COLUMN t_workflow_binding_history.actor_id IS '操作人标识';
COMMENT ON COLUMN t_workflow_binding_history.change_time IS '变更时间';
COMMENT ON COLUMN t_workflow_binding_history.name IS '名称';
COMMENT ON COLUMN t_workflow_binding_history.definition_id IS '流程定义标识';
COMMENT ON COLUMN t_workflow_binding_history.release_id IS '不可变发布版本标识';
COMMENT ON COLUMN t_workflow_binding_history.business_type IS '来源业务标识';
COMMENT ON COLUMN t_workflow_binding_history.definition_name IS '发布时的流程名称';
COMMENT ON COLUMN t_workflow_binding_history.published_version IS '发布版本号';
COMMENT ON COLUMN t_workflow_binding_history.org_id IS '适用组织标识，空表示全部组织';
COMMENT ON COLUMN t_workflow_binding_history.org_name IS '方案保存时的组织名称';
COMMENT ON COLUMN t_workflow_binding_history.include_children IS '是否包含下级组织';
COMMENT ON COLUMN t_workflow_binding_history.priority IS '匹配优先级，数值越大优先级越高';
COMMENT ON COLUMN t_workflow_binding_history.condition IS '启动条件树 JSON，空表示不限制';
COMMENT ON COLUMN t_workflow_binding_history.enabled IS '是否启用';

CREATE TABLE t_workflow_instance (
    id bigint PRIMARY KEY,
    business_type text NOT NULL,
    business_id bigint NOT NULL,
    number text NOT NULL,
    org_id bigint NOT NULL,
    applicant_id bigint NOT NULL,
    applicant_name text NOT NULL,
    submitter_id bigint NOT NULL,
    round integer NOT NULL,
    definition_id bigint NOT NULL,
    release_id bigint NOT NULL,
    definition_name text NOT NULL,
    published_version integer NOT NULL,
    binding_id bigint NOT NULL,
    binding_revision text NOT NULL,
    status text NOT NULL,
    outcome text,
    current_node_id text NOT NULL,
    current_node_name text NOT NULL,
    reason text,
    snapshot text NOT NULL,
    variables text NOT NULL,
    request_id text NOT NULL,
    digest text NOT NULL,
    pending text NOT NULL,
    trigger_id bigint NOT NULL,
    receipt text,
    create_time timestamp NOT NULL,
    update_time timestamp NOT NULL,
    version integer NOT NULL DEFAULT 0,
    script_claim_until timestamp
);
COMMENT ON TABLE t_workflow_instance IS '审批实例';
COMMENT ON COLUMN t_workflow_instance.id IS 'ID';
COMMENT ON COLUMN t_workflow_instance.business_type IS '来源业务标识';
COMMENT ON COLUMN t_workflow_instance.business_id IS '来源单据标识';
COMMENT ON COLUMN t_workflow_instance.number IS '提交时的单据编号';
COMMENT ON COLUMN t_workflow_instance.org_id IS '业务组织标识';
COMMENT ON COLUMN t_workflow_instance.applicant_id IS '申请人标识';
COMMENT ON COLUMN t_workflow_instance.applicant_name IS '申请人名称';
COMMENT ON COLUMN t_workflow_instance.submitter_id IS '实际提交人标识';
COMMENT ON COLUMN t_workflow_instance.round IS '提交轮次';
COMMENT ON COLUMN t_workflow_instance.definition_id IS '流程定义标识';
COMMENT ON COLUMN t_workflow_instance.release_id IS '不可变发布版本标识';
COMMENT ON COLUMN t_workflow_instance.definition_name IS '流程名称';
COMMENT ON COLUMN t_workflow_instance.published_version IS '发布版本号，零表示尚未发布';
COMMENT ON COLUMN t_workflow_instance.binding_id IS '命中方案标识';
COMMENT ON COLUMN t_workflow_instance.binding_revision IS '启动时适用的方案及条件 JSON';
COMMENT ON COLUMN t_workflow_instance.status IS '运行、办理或投递状态';
COMMENT ON COLUMN t_workflow_instance.outcome IS '通过、驳回、撤回或终止结果';
COMMENT ON COLUMN t_workflow_instance.current_node_id IS '活动节点标识';
COMMENT ON COLUMN t_workflow_instance.current_node_name IS '活动节点名称';
COMMENT ON COLUMN t_workflow_instance.reason IS '挂起或干预原因';
COMMENT ON COLUMN t_workflow_instance.snapshot IS '业务方冻结的本轮材料 JSON';
COMMENT ON COLUMN t_workflow_instance.variables IS '当前变量值 JSON';
COMMENT ON COLUMN t_workflow_instance.request_id IS '请求唯一标识';
COMMENT ON COLUMN t_workflow_instance.digest IS '请求意图摘要';
COMMENT ON COLUMN t_workflow_instance.pending IS '等待自动推进的工作类型';
COMMENT ON COLUMN t_workflow_instance.script_claim_until IS '后台脚本计算领取到期时间';
COMMENT ON COLUMN t_workflow_instance.trigger_id IS '最近一次实际触发人标识';
COMMENT ON COLUMN t_workflow_instance.receipt IS '下游业务回执';
COMMENT ON COLUMN t_workflow_instance.create_time IS '创建时间';
COMMENT ON COLUMN t_workflow_instance.update_time IS '修改时间';
COMMENT ON COLUMN t_workflow_instance.version IS '乐观锁版本号';

CREATE TABLE t_workflow_task (
    approved boolean,
    id bigint PRIMARY KEY,
    instance_id bigint NOT NULL,
    number text NOT NULL,
    business_id bigint NOT NULL,
    business_type text NOT NULL,
    org_id bigint NOT NULL,
    node_id text NOT NULL,
    node_name text NOT NULL,
    node_type text NOT NULL,
    applicant_name text NOT NULL,
    assignee_id bigint,
    assignee_name text,
    status text NOT NULL,
    opinion text,
    create_time timestamp NOT NULL,
    update_time timestamp NOT NULL,
    version integer NOT NULL DEFAULT 0
);
COMMENT ON TABLE t_workflow_task IS '办理任务';
COMMENT ON COLUMN t_workflow_task.approved IS '是否同意，未投票时为空';
COMMENT ON COLUMN t_workflow_task.id IS 'ID';
COMMENT ON COLUMN t_workflow_task.instance_id IS '流程实例标识';
COMMENT ON COLUMN t_workflow_task.number IS '提交时的单据编号';
COMMENT ON COLUMN t_workflow_task.business_id IS '来源单据标识';
COMMENT ON COLUMN t_workflow_task.business_type IS '来源业务标识';
COMMENT ON COLUMN t_workflow_task.org_id IS '业务组织标识';
COMMENT ON COLUMN t_workflow_task.node_id IS '节点标识';
COMMENT ON COLUMN t_workflow_task.node_name IS '节点名称';
COMMENT ON COLUMN t_workflow_task.node_type IS '节点类型';
COMMENT ON COLUMN t_workflow_task.applicant_name IS '申请人名称';
COMMENT ON COLUMN t_workflow_task.assignee_id IS '办理人标识，空表示无人';
COMMENT ON COLUMN t_workflow_task.assignee_name IS '办理人名称';
COMMENT ON COLUMN t_workflow_task.status IS '运行、办理或投递状态';
COMMENT ON COLUMN t_workflow_task.opinion IS '本轮意见或处理说明';
COMMENT ON COLUMN t_workflow_task.create_time IS '创建时间';
COMMENT ON COLUMN t_workflow_task.update_time IS '修改时间';
COMMENT ON COLUMN t_workflow_task.version IS '乐观锁版本号';

CREATE TABLE t_workflow_event (
    id bigint PRIMARY KEY,
    instance_id bigint NOT NULL,
    number text NOT NULL,
    org_id bigint NOT NULL,
    node_id text NOT NULL,
    node_name text NOT NULL,
    actor_id bigint NOT NULL,
    actor_name text NOT NULL,
    action text NOT NULL,
    opinion text,
    edge_id text,
    create_time timestamp NOT NULL,
    version integer NOT NULL DEFAULT 0,
    business_type text NOT NULL,
    business_id bigint NOT NULL
);
COMMENT ON TABLE t_workflow_event IS '流转事件';
COMMENT ON COLUMN t_workflow_event.id IS 'ID';
COMMENT ON COLUMN t_workflow_event.instance_id IS '流程实例标识';
COMMENT ON COLUMN t_workflow_event.number IS '提交时的单据编号';
COMMENT ON COLUMN t_workflow_event.org_id IS '业务组织标识';
COMMENT ON COLUMN t_workflow_event.node_id IS '节点标识';
COMMENT ON COLUMN t_workflow_event.node_name IS '节点名称';
COMMENT ON COLUMN t_workflow_event.actor_id IS '办理或操作人标识';
COMMENT ON COLUMN t_workflow_event.actor_name IS '办理或操作人姓名';
COMMENT ON COLUMN t_workflow_event.action IS '操作类型';
COMMENT ON COLUMN t_workflow_event.opinion IS '本轮意见或处理说明';
COMMENT ON COLUMN t_workflow_event.edge_id IS '实际命中的连线标识';
COMMENT ON COLUMN t_workflow_event.create_time IS '创建时间';
COMMENT ON COLUMN t_workflow_event.version IS '乐观锁版本号';
COMMENT ON COLUMN t_workflow_event.business_type IS '来源业务标识';
COMMENT ON COLUMN t_workflow_event.business_id IS '来源单据标识';

CREATE TABLE t_workflow_notice (
    org_id bigint NOT NULL,
    number text NOT NULL,
    recipient_name text NOT NULL,
    id bigint PRIMARY KEY,
    instance_id bigint NOT NULL,
    task_id bigint,
    recipient_id bigint NOT NULL,
    message text NOT NULL,
    status text NOT NULL,
    attempts integer NOT NULL,
    next_time timestamp NOT NULL,
    create_time timestamp NOT NULL,
    version integer NOT NULL DEFAULT 0,
    business_type text NOT NULL,
    business_id bigint NOT NULL
);
COMMENT ON TABLE t_workflow_notice IS '站内消息投递记录';
COMMENT ON COLUMN t_workflow_notice.org_id IS '业务组织标识';
COMMENT ON COLUMN t_workflow_notice.number IS '提交时的单据编号';
COMMENT ON COLUMN t_workflow_notice.recipient_name IS '收件人名称';
COMMENT ON COLUMN t_workflow_notice.id IS 'ID';
COMMENT ON COLUMN t_workflow_notice.instance_id IS '流程实例标识';
COMMENT ON COLUMN t_workflow_notice.task_id IS '关联任务标识';
COMMENT ON COLUMN t_workflow_notice.recipient_id IS '收件人标识';
COMMENT ON COLUMN t_workflow_notice.message IS '纯文本通知内容';
COMMENT ON COLUMN t_workflow_notice.status IS '运行、办理或投递状态';
COMMENT ON COLUMN t_workflow_notice.attempts IS '已尝试投递次数';
COMMENT ON COLUMN t_workflow_notice.next_time IS '下次投递时间';
COMMENT ON COLUMN t_workflow_notice.create_time IS '创建时间';
COMMENT ON COLUMN t_workflow_notice.version IS '乐观锁版本号';
COMMENT ON COLUMN t_workflow_notice.business_type IS '来源业务标识';
COMMENT ON COLUMN t_workflow_notice.business_id IS '来源单据标识';

CREATE TABLE t_workflow_command (
    id bigint PRIMARY KEY,
    actor_id bigint NOT NULL,
    request_id text NOT NULL,
    digest text NOT NULL,
    create_time timestamp NOT NULL,
    version integer NOT NULL DEFAULT 0
);
COMMENT ON TABLE t_workflow_command IS '流程命令回执';
COMMENT ON COLUMN t_workflow_command.id IS 'ID';
COMMENT ON COLUMN t_workflow_command.actor_id IS '办理或操作人标识';
COMMENT ON COLUMN t_workflow_command.request_id IS '请求唯一标识';
COMMENT ON COLUMN t_workflow_command.digest IS '请求意图摘要';
COMMENT ON COLUMN t_workflow_command.create_time IS '创建时间';
COMMENT ON COLUMN t_workflow_command.version IS '乐观锁版本号';

CREATE UNIQUE INDEX ux_workflow_design_code ON t_workflow_design(code);
CREATE UNIQUE INDEX ux_workflow_release_version ON t_workflow_release(definition_id,published_version);
CREATE INDEX ix_workflow_binding_active ON t_workflow_binding(business_type,priority DESC) WHERE enabled;
CREATE UNIQUE INDEX ux_workflow_instance_round ON t_workflow_instance(business_type,business_id,round);
CREATE UNIQUE INDEX ux_workflow_instance_active ON t_workflow_instance(business_type,business_id) WHERE status <> 'ENDED';
CREATE UNIQUE INDEX ux_workflow_instance_request ON t_workflow_instance(submitter_id,request_id);
CREATE INDEX ix_workflow_instance_pending ON t_workflow_instance(update_time) WHERE pending <> '' AND status='RUNNING';
CREATE UNIQUE INDEX ux_workflow_task_seat ON t_workflow_task(instance_id,node_id,assignee_id) WHERE status <> 'CANCELLED';
CREATE INDEX ix_workflow_task_inbox ON t_workflow_task(assignee_id,status,id DESC);
CREATE INDEX ix_workflow_event_instance ON t_workflow_event(instance_id,id);
CREATE INDEX ix_workflow_task_business ON t_workflow_task(business_type,business_id);
CREATE INDEX ix_workflow_event_business ON t_workflow_event(business_type,business_id);
CREATE INDEX ix_workflow_notice_business ON t_workflow_notice(business_type,business_id);
CREATE UNIQUE INDEX ux_workflow_command_request ON t_workflow_command(actor_id,request_id);
CREATE INDEX ix_workflow_notice_queue ON t_workflow_notice(next_time) WHERE status='WAITING';
ALTER TABLE t_workflow_instance ADD CONSTRAINT ck_workflow_state CHECK ((status='ENDED' AND outcome IN ('APPROVED','REJECTED','WITHDRAWN','TERMINATED') AND outcome IS NOT NULL) OR (status IN ('RUNNING','SUSPENDED') AND outcome IS NULL));
ALTER TABLE t_workflow_task ADD CONSTRAINT ck_workflow_task CHECK (status IN ('TODO','DONE','CANCELLED'));
