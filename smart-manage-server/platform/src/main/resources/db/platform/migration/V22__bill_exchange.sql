-- 已发布的设计对象增加独立交换授权。只登记操作，不继承保存或查看角色。
-- 与首次发布相同，已有同名权限必须先核对归属，不允许移交原授权。
INSERT INTO public.t_sys_permission (id, name, number, feature_id, source)
SELECT 570000000022000000 + row_number() OVER (ORDER BY design.id, operation.code),
       release.name || '-' || operation.label,
       replace(design.object_key, '.', ':') || ':' || operation.code,
       design.feature_id, 'SYSTEM'
FROM public.t_sys_bill_design design
JOIN public.t_sys_bill_release release ON release.design_id = design.id AND release.published_version = design.published_version
CROSS JOIN (VALUES ('import','导入'), ('export','导出')) operation(code, label)
WHERE design.feature_id IS NOT NULL;

CREATE TABLE public.t_sys_bill_import_receipt (
    org_id bigint NOT NULL,
    create_user bigint NOT NULL,
    request_id uuid NOT NULL,
    object_key varchar(120) NOT NULL,
    published_version integer NOT NULL,
    initialization boolean NOT NULL,
    digest varchar(64) NOT NULL,
    total integer NOT NULL,
    skipped integer NOT NULL,
    create_time timestamp NOT NULL DEFAULT LOCALTIMESTAMP,
    PRIMARY KEY (org_id, create_user, request_id)
);
COMMENT ON TABLE public.t_sys_bill_import_receipt IS '业务对象整批导入成功回执，不留存文件或单据内容';
COMMENT ON COLUMN public.t_sys_bill_import_receipt.org_id IS '导入组织ID';
COMMENT ON COLUMN public.t_sys_bill_import_receipt.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_bill_import_receipt.request_id IS '批次请求标识';
COMMENT ON COLUMN public.t_sys_bill_import_receipt.object_key IS '对象业务键';
COMMENT ON COLUMN public.t_sys_bill_import_receipt.published_version IS '导入使用的发布版本';
COMMENT ON COLUMN public.t_sys_bill_import_receipt.initialization IS '是否为应用资料初始化';
COMMENT ON COLUMN public.t_sys_bill_import_receipt.digest IS '模板和文件内容摘要';
COMMENT ON COLUMN public.t_sys_bill_import_receipt.total IS '导入的业务记录总数';
COMMENT ON COLUMN public.t_sys_bill_import_receipt.skipped IS '初始化复核相同后跳过的资料数';
COMMENT ON COLUMN public.t_sys_bill_import_receipt.create_time IS '创建时间';
