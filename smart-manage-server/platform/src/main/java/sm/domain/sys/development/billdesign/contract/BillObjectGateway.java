package sm.domain.sys.development.billdesign.contract;

/**
 * 跨单据操作的事务参与契约。调用方开启事务并负责业务日志、幂等和失败回滚。
 * 每次调用核对当前定义版本、应用和授权，读取整单时持有单头共享锁。
 */
public interface BillObjectGateway {
    BillPage query(String objectKey, int definitionVersion, BillQuery query);

    BillDocument read(String objectKey, int definitionVersion, long id);

    long createDraft(String objectKey, int definitionVersion, BillDraft draft);
}
