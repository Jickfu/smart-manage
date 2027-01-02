-- 同一操作的诊断与站内通知共享执行标识。事务未提交时，其他实例无法领取。
CREATE TABLE t_sys_bill_operation_execution (
    execution_id varchar(36) PRIMARY KEY,
    object_key varchar(160) NOT NULL,
    published_version integer NOT NULL,
    org_id bigint NOT NULL,
    operator_id bigint NOT NULL,
    command_key varchar(100) NOT NULL,
    handler_key varchar(100) NOT NULL,
    elapsed_micros bigint NOT NULL,
    phases jsonb NOT NULL,
    outcome varchar(20) NOT NULL CHECK (outcome IN ('COMMITTED','ROLLED_BACK')),
    reason varchar(120),
    create_time timestamp NOT NULL DEFAULT localtimestamp,
    delivery varchar(20) NOT NULL CHECK (delivery IN ('NONE','PENDING','SENDING','SENT','FAILED')),
    attempts integer NOT NULL DEFAULT 0,
    next_attempt timestamp,
    delivery_reason varchar(120),
    CHECK (outcome = 'COMMITTED' OR delivery = 'NONE')
);

CREATE INDEX idx_bill_operation_execution_history ON t_sys_bill_operation_execution (org_id, object_key, published_version, create_time DESC);
CREATE INDEX idx_bill_operation_execution_pending ON t_sys_bill_operation_execution (next_attempt, execution_id) WHERE delivery IN ('PENDING', 'SENDING');
CREATE INDEX idx_bill_operation_execution_cleanup ON t_sys_bill_operation_execution (create_time);

COMMENT ON TABLE t_sys_bill_operation_execution IS '单据操作执行记录与提交后本人站内通知';
COMMENT ON COLUMN t_sys_bill_operation_execution.execution_id IS '执行标识，兼作通知幂等键';
COMMENT ON COLUMN t_sys_bill_operation_execution.object_key IS '业务对象键';
COMMENT ON COLUMN t_sys_bill_operation_execution.published_version IS '单据发布版本';
COMMENT ON COLUMN t_sys_bill_operation_execution.org_id IS '组织ID';
COMMENT ON COLUMN t_sys_bill_operation_execution.operator_id IS '操作人ID';
COMMENT ON COLUMN t_sys_bill_operation_execution.command_key IS '操作编码';
COMMENT ON COLUMN t_sys_bill_operation_execution.handler_key IS '处理器版本键';
COMMENT ON COLUMN t_sys_bill_operation_execution.elapsed_micros IS '耗时微秒';
COMMENT ON COLUMN t_sys_bill_operation_execution.phases IS '各阶段调用次数、耗时和结果，不含参数值';
COMMENT ON COLUMN t_sys_bill_operation_execution.outcome IS '业务事务结果';
COMMENT ON COLUMN t_sys_bill_operation_execution.reason IS '脱敏失败类别';
COMMENT ON COLUMN t_sys_bill_operation_execution.create_time IS '创建时间';
COMMENT ON COLUMN t_sys_bill_operation_execution.delivery IS '通知投递状态';
COMMENT ON COLUMN t_sys_bill_operation_execution.attempts IS '领取次数，同时用于拒绝过期回执';
COMMENT ON COLUMN t_sys_bill_operation_execution.next_attempt IS '下次可领取时间';
COMMENT ON COLUMN t_sys_bill_operation_execution.delivery_reason IS '最近一次投递失败类别';
