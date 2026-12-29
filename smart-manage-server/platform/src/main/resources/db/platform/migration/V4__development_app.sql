-- 开发平台与系统管理同属系统服务。仅迁移设计器入口，不改变草稿、发布快照和业务单据的归属。
INSERT INTO public.t_sys_app (id, name, number, icon, seq, description, domain_id, icon_color)
VALUES (570000000000001000, '开发平台', 'development', 'CodeOutlined', 6, '设计、预览和发布业务单据', 4, '#1677FF');

-- 沿用 V3 的功能、权限和菜单 ID，保留自定义名称、数据对象关联及管理员专属限制。
UPDATE public.t_sys_feature
SET app_id = 570000000000001000, feature_key = 'sys/development/bill-design',
    default_seq = 10, update_time = CURRENT_TIMESTAMP, version = version + 1
WHERE id = 570000000000000100;

UPDATE public.t_sys_permission
SET number = replace(number, 'sys:base:bill-design:', 'sys:development:bill-design:'),
    update_time = CURRENT_TIMESTAMP, version = version + 1
WHERE feature_id = 570000000000000100 AND source = 'SYSTEM' AND number LIKE 'sys:base:bill-design:%';

-- 菜单可能曾跨应用移动。只迁移当前所属应用的快速发起，保留系统首页和其他应用的历史偏好。
UPDATE public.t_sys_user_home_quick_launch AS shortcut
SET app_id = 570000000000001000, update_time = CURRENT_TIMESTAMP
FROM public.t_sys_menu AS menu
WHERE shortcut.menu_id = menu.id AND menu.feature_id = 570000000000000100
  AND shortcut.scope_type = 'APPLICATION' AND shortcut.app_id = menu.app_id;

-- 跨领域迁移不能绕过旧领域的停用状态。同属系统服务时仍受原领域控制，保留菜单自身的启停设置。
-- 旧应用或分组停用的入口保持停用。普通权限的分组子菜单失去父权限约束，先停用待管理员复核。
UPDATE public.t_sys_menu AS menu
SET app_id = 570000000000001000, parent_id = 0,
    enabled = menu.enabled AND old_app.enabled AND (old_domain.id = 4 OR old_domain.enabled) AND (menu.parent_id = 0 OR (
        permission.administrator_only AND EXISTS (
            SELECT 1 FROM public.t_sys_menu AS parent WHERE parent.id = menu.parent_id AND parent.enabled
        )
    )),
    path = CASE WHEN menu.component = 'sys/base/bill-design' THEN '/sys/development/bill-design' ELSE menu.path END,
    component = CASE WHEN menu.component = 'sys/base/bill-design' THEN 'sys/development/bill-design' ELSE menu.component END,
    update_time = CURRENT_TIMESTAMP, version = menu.version + 1
FROM public.t_sys_app AS old_app, public.t_sys_domain AS old_domain, public.t_sys_permission AS permission
WHERE menu.feature_id = 570000000000000100 AND menu.app_id = old_app.id
  AND old_app.domain_id = old_domain.id AND menu.permission_id = permission.id;
