-- 业务对象目录只展示公开结构，不授予任何业务记录的读写能力。
INSERT INTO public.t_sys_feature (id, feature_key, app_id, default_name, default_seq, description)
VALUES (570000000000001100, 'sys/development/bill-object', 570000000000001000, '业务对象目录', 20,
        '查看代码单据和已发布单据的字段、分录、引用及操作');

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000001101, '业务对象目录-列表', 'sys:development:bill-object:list', 570000000000001100, true),
       (570000000000001102, '业务对象目录-详情', 'sys:development:bill-object:detail', 570000000000001100, true);

INSERT INTO public.t_sys_menu (id, number, name, level, parent_id, app_id, permission_id, path, component, icon, sort, feature_id, target_type)
VALUES (570000000000001110, 'bill_object', '业务对象目录', 1, 0, 570000000000001000, 570000000000001101,
        '/sys/development/bill-object', 'sys/development/bill-object', 'DatabaseOutlined', 60, 570000000000001100, 'INTERNAL_PAGE');
