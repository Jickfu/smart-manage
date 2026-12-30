-- 组织范围和任职集合都允许插入新行。统一按固定顺序锁定审核所依赖的表，锁随安装事务释放。
-- 使用调用者权限，不接受表名参数。客户端执行 CALL，避免连接池在聚合 LOCK TABLE 语句时解析失败。
CREATE PROCEDURE public.sm_lock_workflow_review()
LANGUAGE sql SECURITY INVOKER SET search_path = pg_catalog AS $$
    LOCK TABLE public.t_sys_org, public.t_sys_user, public.t_sys_role,
        public.t_sys_user_assignment, public.t_sys_user_role IN SHARE MODE NOWAIT;
$$;
COMMENT ON PROCEDURE public.sm_lock_workflow_review() IS '安装审批方案前稳定组织、人员、角色及任职集合，遇并发维护立即退出';
