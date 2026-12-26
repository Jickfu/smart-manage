package sm.domain.sys.base.org.contract;

import java.util.Collection;
import java.util.List;

/** 已装配模块按组织批量统计业务引用，只返回影响提示，不参与组织状态写入。 */
public interface OrgImpactContributor {
    List<OrgReferenceCount> countReferences(Collection<Long> orgIds);
}
