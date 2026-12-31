package sm.domain.sys.development.billdesign.contract;

import java.util.Map;
import java.util.Set;

/** 发布预检和执行在持有对象定义锁时校验已有业务关系，禁止新定义破坏仍在使用的字段约束。 */
public interface BillPublicationGuard {
    void validate(BillDescriptor next);

    /** 历次生成单据仍在使用的冻结字段标识，仅用于确定预检需读取的单头列。 */
    Set<String> frozenFields(String objectKey);

    /** 按暂存单主键批量查询实际冻结项，不把其他单据或当前版本的保护设置套用到该单。 */
    Map<Long, Set<String>> frozenFields(String objectKey, Set<Long> ids);
}
