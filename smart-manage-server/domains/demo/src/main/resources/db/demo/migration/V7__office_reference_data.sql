-- 差旅样板的共享资料归演示领域所有。业务单据表仍由设计包首次发布创建。
INSERT INTO public.t_sys_basic_data_category (id, domain_id, number, name, number_mode)
VALUES
    (541100000000000001, 430000000000000001, 'demo_trip_type', '出差类型', 'MANUAL'),
    (541100000000000002, 430000000000000001, 'demo_cost_item', '费用项目', 'MANUAL');

INSERT INTO public.t_sys_basic_data_item (id, category_id, number, name, sort, number_path, name_path)
VALUES
    (541100000000000011, 541100000000000001, 'VISIT', '客户拜访', 10, 'VISIT', '客户拜访'),
    (541100000000000012, 541100000000000001, 'MEETING', '会议培训', 20, 'MEETING', '会议培训'),
    (541100000000000013, 541100000000000001, 'PROJECT', '项目实施', 30, 'PROJECT', '项目实施'),
    (541100000000000021, 541100000000000002, 'TRAFFIC', '交通费', 10, 'TRAFFIC', '交通费'),
    (541100000000000022, 541100000000000002, 'HOTEL', '住宿费', 20, 'HOTEL', '住宿费'),
    (541100000000000023, 541100000000000002, 'MEAL', '餐费', 30, 'MEAL', '餐费');
