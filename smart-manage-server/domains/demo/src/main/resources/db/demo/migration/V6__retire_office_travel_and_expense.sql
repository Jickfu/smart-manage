-- V5 已在开发库执行。退役两个样板并释放原表名，保留请假、采购和办公应用。
-- 其他环境如有样板业务数据，须在停机后单独处置，普通升级不自动清空用户单据。
LOCK TABLE public.t_demo_travel, public.t_demo_expense, public.t_demo_travel_cost IN ACCESS EXCLUSIVE MODE;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM public.t_demo_travel)
        OR EXISTS (SELECT 1 FROM public.t_demo_expense)
        OR EXISTS (SELECT 1 FROM public.t_demo_travel_cost)
        OR EXISTS (SELECT 1 FROM public.t_sys_biz_attachment WHERE biz_type IN ('demo.office.travel', 'demo.office.expense'))
    THEN
        RAISE EXCEPTION '出差申请或差旅报销仍有数据，请先按演示领域升级说明处置单据、流程和附件';
    END IF;
END $$;

-- 只处理 V5 预置项。额外挂接的权限、菜单等由功能外键阻止删除并回滚整个版本。
-- 菜单快速发起和自定义组织范围由各自的外键级联清理。
DELETE FROM public.t_sys_role_data_scope WHERE resource_type IN ('demo.office.travel', 'demo.office.expense');
DELETE FROM public.t_sys_role_perms AS grant_row
USING public.t_sys_permission AS permission
WHERE grant_row.permission_id = permission.id AND permission.source = 'SYSTEM'
  AND ((permission.feature_id = 472000000000000002 AND permission.id BETWEEN 472000000000000010 AND 472000000000000014)
    OR (permission.feature_id = 473000000000000002 AND permission.id BETWEEN 473000000000000010 AND 473000000000000013));
DELETE FROM public.t_sys_menu
WHERE (feature_id, id) IN ((472000000000000002, 472000000000000020), (473000000000000002, 473000000000000020));
DELETE FROM public.t_sys_permission
WHERE source = 'SYSTEM'
  AND ((feature_id = 472000000000000002 AND id BETWEEN 472000000000000010 AND 472000000000000014)
    OR (feature_id = 473000000000000002 AND id BETWEEN 473000000000000010 AND 473000000000000013));

-- 编号引用和默认规则互相引用，先解除默认规则，再按外键顺序移除样板配置。
UPDATE public.t_sys_number_reference SET default_rule_key = NULL
WHERE reference_key IN ('demo/office/travel.number', 'demo/office/expense.number');
DELETE FROM public.t_sys_number_counter WHERE rule_key IN ('demo/office/travel', 'demo/office/expense');
DELETE FROM public.t_sys_number_rule_segment WHERE rule_key IN ('demo/office/travel', 'demo/office/expense');
DELETE FROM public.t_sys_number_rule WHERE rule_key IN ('demo/office/travel', 'demo/office/expense');
DELETE FROM public.t_sys_number_reference WHERE reference_key IN ('demo/office/travel.number', 'demo/office/expense.number');
DELETE FROM public.t_sys_feature_data_object
WHERE (feature_id = 472000000000000002 AND id IN (472000000000000051, 472000000000000052))
   OR (feature_id = 473000000000000002 AND id IN (473000000000000051, 473000000000000052));
DELETE FROM public.t_sys_feature WHERE id IN (472000000000000002, 473000000000000002);

DROP TABLE public.t_demo_travel_cost, public.t_demo_expense, public.t_demo_travel;
