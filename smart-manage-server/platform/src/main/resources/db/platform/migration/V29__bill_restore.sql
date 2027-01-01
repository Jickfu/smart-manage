-- 合入事实独立于草稿和不可变快照。仅登记已选路径，后续正常编辑仍可撤销个别属性。
CREATE TABLE public.t_sys_bill_restore (
    design_id bigint NOT NULL,
    draft_version integer NOT NULL CHECK (draft_version > 0),
    base_version integer NOT NULL,
    source_version integer NOT NULL CHECK (source_version > 0 AND source_version < base_version),
    paths jsonb NOT NULL CHECK (jsonb_typeof(paths) = 'array' AND jsonb_array_length(paths) > 0),
    create_user bigint NOT NULL,
    create_time timestamp NOT NULL DEFAULT now(),
    PRIMARY KEY (design_id, draft_version),
    FOREIGN KEY (design_id, base_version) REFERENCES public.t_sys_bill_release(design_id, published_version),
    FOREIGN KEY (design_id, source_version) REFERENCES public.t_sys_bill_release(design_id, published_version)
);
COMMENT ON TABLE public.t_sys_bill_restore IS '设计草稿采用历史显示属性的合入记录';
COMMENT ON COLUMN public.t_sys_bill_restore.design_id IS '单据或资料设计标识';
COMMENT ON COLUMN public.t_sys_bill_restore.draft_version IS '保存合入结果后的草稿修订号';
COMMENT ON COLUMN public.t_sys_bill_restore.base_version IS '合入时生效的发布版本';
COMMENT ON COLUMN public.t_sys_bill_restore.source_version IS '所选历史版本';
COMMENT ON COLUMN public.t_sys_bill_restore.paths IS '合入的显示属性路径列表';
COMMENT ON COLUMN public.t_sys_bill_restore.create_user IS '合入操作人';
COMMENT ON COLUMN public.t_sys_bill_restore.create_time IS '合入时间';

INSERT INTO public.t_sys_feature_data_object (id, feature_id, object_name, object_role, display_name, seq)
VALUES (570000000000002901, 570000000000000100, 't_sys_bill_restore', 'HISTORY', '历史设计合入记录', 90);
