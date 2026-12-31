package sm.domain.sys.base.datascope.contract;

import sm.system.datascope.DataScope;

/** 只读解析指定人员在指定任职组织的当前角色范围。调用方另行核对运行目的、功能权限及资源是否可运行。 */
public interface UserDataScopeReader {
    DataScope resolveFor(long userId, long orgId, String resourceType, String action);
}
