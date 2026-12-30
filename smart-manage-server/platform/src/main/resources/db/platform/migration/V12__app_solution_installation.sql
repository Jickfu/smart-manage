-- 已安装候选保留核准凭据，且与一次成功执行一一对应。已有草稿和核准记录仍需按当前环境复核。
ALTER TABLE public.t_sys_app_solution_candidate
    DROP CONSTRAINT t_sys_app_solution_candidate_status_check,
    DROP CONSTRAINT t_sys_app_solution_candidate_check,
    ADD COLUMN request_id varchar(36) UNIQUE REFERENCES public.t_sys_app_solution_run(request_id),
    ADD CONSTRAINT ck_solution_candidate_status CHECK (status IN ('DRAFT','APPROVED','DISCARDED','INSTALLED')),
    ADD CONSTRAINT ck_solution_candidate_review CHECK (
        (status IN ('APPROVED','INSTALLED') AND reviewer_id IS NOT NULL AND review_time IS NOT NULL AND review_id IS NOT NULL)
        OR (status IN ('DRAFT','DISCARDED') AND reviewer_id IS NULL AND review_time IS NULL AND review_id IS NULL)),
    ADD CONSTRAINT ck_solution_candidate_run CHECK ((status = 'INSTALLED') = (request_id IS NOT NULL));

COMMENT ON COLUMN public.t_sys_app_solution_candidate.status IS '候选状态，草稿、已核准、已安装或已放弃，核准有效性以复算为准';
COMMENT ON COLUMN public.t_sys_app_solution_candidate.request_id IS '已安装候选对应的执行请求号';

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000001337, '应用方案-安装已核准候选', 'sys:development:app-solution:installCandidate', 570000000000001300, true);
