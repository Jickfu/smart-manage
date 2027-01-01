CREATE TABLE public.t_sys_application_release_plan (
    id bigint PRIMARY KEY,
    application varchar(81) NOT NULL,
    owner_id bigint NOT NULL,
    version integer NOT NULL CHECK (version > 0),
    status varchar(12) NOT NULL CHECK (status IN ('DRAFT', 'CHECKED', 'SUCCESS', 'FAILED')),
    content text NOT NULL,
    evidence varchar(64),
    update_time timestamp NOT NULL DEFAULT localtimestamp
);
COMMENT ON TABLE public.t_sys_application_release_plan IS '应用复制及本地协同发布计划';
COMMENT ON COLUMN public.t_sys_application_release_plan.id IS '计划ID';
COMMENT ON COLUMN public.t_sys_application_release_plan.application IS '来源应用';
COMMENT ON COLUMN public.t_sys_application_release_plan.owner_id IS '计划创建人ID';
COMMENT ON COLUMN public.t_sys_application_release_plan.version IS '编辑版本';
COMMENT ON COLUMN public.t_sys_application_release_plan.status IS '计划状态';
COMMENT ON COLUMN public.t_sys_application_release_plan.content IS '映射选择及预检摘要，不含业务数据';
COMMENT ON COLUMN public.t_sys_application_release_plan.evidence IS '已核对的来源与目标版本依据';
COMMENT ON COLUMN public.t_sys_application_release_plan.update_time IS '最后修改时间';
CREATE INDEX idx_sys_application_release_owner ON public.t_sys_application_release_plan (owner_id, application, update_time DESC);
CREATE TABLE public.t_sys_application_release_run (
    request_id varchar(36) PRIMARY KEY,
    plan_id bigint NOT NULL REFERENCES public.t_sys_application_release_plan(id),
    version integer NOT NULL,
    receipt text NOT NULL,
    create_time timestamp NOT NULL DEFAULT localtimestamp,
    UNIQUE (plan_id, version)
);
COMMENT ON TABLE public.t_sys_application_release_run IS '应用发布执行回执';
COMMENT ON COLUMN public.t_sys_application_release_run.request_id IS '幂等请求号';
COMMENT ON COLUMN public.t_sys_application_release_run.plan_id IS '计划ID';
COMMENT ON COLUMN public.t_sys_application_release_run.version IS '确认执行时的计划版本';
COMMENT ON COLUMN public.t_sys_application_release_run.receipt IS '本次执行结果';
COMMENT ON COLUMN public.t_sys_application_release_run.create_time IS '执行时间';
INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000002701, '应用开发-查看发布计划', 'sys:development:app-workspace:releasePlan', 570000000000001400, true),
       (570000000000002702, '应用开发-维护发布计划', 'sys:development:app-workspace:saveReleasePlan', 570000000000001400, true),
       (570000000000002703, '应用开发-执行发布计划', 'sys:development:app-workspace:executeRelease', 570000000000001400, true);
