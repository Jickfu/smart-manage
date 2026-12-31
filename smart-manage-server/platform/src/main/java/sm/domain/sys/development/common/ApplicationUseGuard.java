package sm.domain.sys.development.common;

/** 资源所属模块在目录事务内检查运行状态切换，不能在此发布资源或执行用户业务。 */
public interface ApplicationUseGuard {
    void verify(String application, boolean enable);
}
