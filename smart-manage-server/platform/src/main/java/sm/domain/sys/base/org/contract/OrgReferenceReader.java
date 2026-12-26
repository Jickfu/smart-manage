package sm.domain.sys.base.org.contract;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 组织引用读取与有效性校验契约。 */
public interface OrgReferenceReader {

    OrgReference require(Long orgId);

    OrgReference requireAvailable(Long orgId);

    /** 在用户写事务中按 ID 顺序共享锁定任职组织，与组织停用和封存互斥。 */
    boolean lockAvailableForAssignment(Collection<Long> orgIds);

    /** 按 ID 升序共享锁定已有组织，保留停用和封存项，交由任职写入方区分历史保留和新任职。 */
    Map<Long, OrgReference> lockForAssignment(Collection<Long> orgIds);

    Map<Long, OrgReference> findByIds(Collection<Long> orgIds);

    /** 返回根组织和可选的后代 ID，包含已停用、封存的组织。根组织不存在时拒绝查询。 */
    List<Long> requireScopeIds(Long orgId, boolean includeDescendants);

    List<OrgReference> findAll();
}
