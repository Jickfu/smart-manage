-- 草稿使用版本零，发布时随正式快照在同一事务转为不可变记录。
CREATE TABLE public.t_sys_bill_evolution (
    design_id bigint NOT NULL REFERENCES public.t_sys_bill_design(id),
    published_version integer NOT NULL CHECK (published_version >= 0),
    fills text NOT NULL,
    PRIMARY KEY (design_id, published_version)
);
COMMENT ON TABLE public.t_sys_bill_evolution IS '单据设计的存量数据处理声明';
COMMENT ON COLUMN public.t_sys_bill_evolution.design_id IS '设计标识';
COMMENT ON COLUMN public.t_sys_bill_evolution.published_version IS '发布版本，零表示当前草稿';
COMMENT ON COLUMN public.t_sys_bill_evolution.fills IS '按稳定字段标识保存的版本化回填规则';

CREATE TABLE public.t_sys_bill_publication (
    request_id uuid PRIMARY KEY,
    object_key varchar(180) NOT NULL,
    actor_id bigint NOT NULL,
    draft_version integer NOT NULL,
    fingerprint varchar(64) NOT NULL,
    receipt text NOT NULL,
    create_time timestamp NOT NULL DEFAULT now()
);
CREATE INDEX idx_sys_bill_publication_object ON public.t_sys_bill_publication(object_key, actor_id, create_time DESC);
COMMENT ON TABLE public.t_sys_bill_publication IS '单据设计单独发布执行回执';
COMMENT ON COLUMN public.t_sys_bill_publication.request_id IS '操作请求号';
COMMENT ON COLUMN public.t_sys_bill_publication.object_key IS '对象业务键';
COMMENT ON COLUMN public.t_sys_bill_publication.actor_id IS '执行用户';
COMMENT ON COLUMN public.t_sys_bill_publication.draft_version IS '申请发布的草稿修订号';
COMMENT ON COLUMN public.t_sys_bill_publication.fingerprint IS '服务端预检摘要';
COMMENT ON COLUMN public.t_sys_bill_publication.receipt IS '执行结果和脱敏计划';
COMMENT ON COLUMN public.t_sys_bill_publication.create_time IS '回执记录时间';

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000002801, '单据设计器-处理存量数据', 'sys:development:bill-design:backfill', 570000000000000100, true),
       (570000000000002802, '单据设计器-查看回填样例', 'sys:development:bill-design:samples', 570000000000000100, true);
