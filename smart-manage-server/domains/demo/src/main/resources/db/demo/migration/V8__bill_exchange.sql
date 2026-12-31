-- 沿用原功能，不自动为已有角色授予批量读写能力。
INSERT INTO public.t_sys_permission (id, name, number, feature_id)
VALUES (471000000000000016, '请假申请-导入', 'demo:office:leave:import', 471000000000000002),
       (471000000000000017, '请假申请-导出', 'demo:office:leave:export', 471000000000000002),
       (430000000000000019, '采购申请-导入', 'demo:procurement:purchase-requisition:import', 450000000000000002);
