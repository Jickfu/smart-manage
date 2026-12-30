-- 候选与安装指针分离，保存、核准和放弃均不接管正式资源。
CREATE TABLE public.t_sys_app_solution_candidate (
    id bigint PRIMARY KEY,
    version integer NOT NULL DEFAULT 0,
    number varchar(40) NOT NULL,
    name varchar(80) NOT NULL,
    release varchar(26) NOT NULL,
    application varchar(81) NOT NULL,
    lineage varchar(36) NOT NULL,
    digest varchar(64) NOT NULL,
    status varchar(16) NOT NULL CHECK (status IN ('DRAFT','APPROVED','DISCARDED')),
    reviewer_id bigint,
    review_time timestamp,
    update_time timestamp NOT NULL DEFAULT now(),
    content bytea NOT NULL CHECK (octet_length(content) BETWEEN 1 AND 2097152),
    settings text NOT NULL,
    review_id varchar(64),
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    update_user bigint NOT NULL,
    CHECK ((status = 'APPROVED' AND reviewer_id IS NOT NULL AND review_time IS NOT NULL AND review_id IS NOT NULL)
        OR (status <> 'APPROVED' AND reviewer_id IS NULL AND review_time IS NULL AND review_id IS NULL))
);
CREATE INDEX idx_app_solution_candidate_updated ON public.t_sys_app_solution_candidate (update_time DESC, id DESC);

COMMENT ON TABLE public.t_sys_app_solution_candidate IS '目标环境待审核的应用方案候选';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.id IS 'ID';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.version IS '候选并发版本';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.number IS '方案编码';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.name IS '方案名称';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.release IS '来源方案版本';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.application IS '所属领域和应用编码';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.lineage IS '来源方案跨环境身份';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.digest IS '不可变制品摘要';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.status IS '候选状态，草稿、已核准或已放弃，核准有效性以复算为准';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.reviewer_id IS '核准人标识';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.review_time IS '核准时间';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.update_time IS '最后修改时间';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.content IS '原始流程方案包';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.settings IS '本地映射、拟启用方案、试算和自动执行授权意图';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.review_id IS '核准时的制品、映射和环境依赖摘要';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.update_user IS '修改人';

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000001331, '应用方案-候选列表', 'sys:development:app-solution:candidatePage', 570000000000001300, true),
       (570000000000001332, '应用方案-候选详情', 'sys:development:app-solution:candidateDetail', 570000000000001300, true),
       (570000000000001333, '应用方案-试算候选', 'sys:development:app-solution:previewCandidate', 570000000000001300, true),
       (570000000000001334, '应用方案-保存候选', 'sys:development:app-solution:saveCandidate', 570000000000001300, true),
       (570000000000001335, '应用方案-核准候选', 'sys:development:app-solution:approveCandidate', 570000000000001300, true),
       (570000000000001336, '应用方案-放弃候选', 'sys:development:app-solution:discardCandidate', 570000000000001300, true);

INSERT INTO public.t_sys_feature_data_object (id, feature_id, object_name, object_role, display_name, seq)
VALUES (570000000000001330, 570000000000001300, 't_sys_app_solution_candidate', 'RELATION', '目标环境候选', 60);
