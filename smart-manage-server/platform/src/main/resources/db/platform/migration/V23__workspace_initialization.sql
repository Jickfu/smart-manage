-- 资料初始化仅供内置管理员使用，目标资料的导入权限仍由业务入口独立检查。
INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000002301, '应用开发-资料初始化', 'sys:development:app-workspace:initialize', 570000000000001400, true);
