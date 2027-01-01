-- 既有明细没有原始选择量，不能按当前单据值回填。存量关联保留原语义，由执行端拦截同一规则中的混用。
ALTER TABLE public.t_sys_bill_push_row
    ADD COLUMN source_quantity_field varchar(120),
    ADD COLUMN target_quantity_field varchar(120),
    ADD COLUMN original_quantity numeric,
    ADD COLUMN quantity numeric,
    ADD CONSTRAINT ck_sys_bill_push_row_quantity CHECK (
        (source_quantity_field IS NULL AND target_quantity_field IS NULL AND original_quantity IS NULL AND quantity IS NULL)
        OR (source_quantity_field IS NOT NULL AND target_quantity_field IS NOT NULL
            AND original_quantity IS NOT NULL AND original_quantity > 0
            AND quantity IS NOT NULL AND quantity > 0)
    );

COMMENT ON COLUMN public.t_sys_bill_push_row.source_quantity_field IS '源分录的可下推数量字段标识';
COMMENT ON COLUMN public.t_sys_bill_push_row.target_quantity_field IS '目标分录的已占用数量字段标识';
COMMENT ON COLUMN public.t_sys_bill_push_row.original_quantity IS '首次生成时选择的数量，保留用于核对原请求';
COMMENT ON COLUMN public.t_sys_bill_push_row.quantity IS '该目标行最近一次保存的数量，删除后留作历史且不再占用额度';
