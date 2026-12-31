package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 发布对象提供给批量交换的事务参与入口。调用方持有事务，所有操作只在该次授权的作用域内使用。 */
public interface BillExchangeGateway {
    enum Purpose {
        IMPORT, EXPORT, COLUMNS, RECEIPT
    }

    record Query(String keyword, Long treeNodeId, boolean includeNode, boolean includeChildren, String filters, String sortField, String sortOrder, List<Long> ids) {
    }

    record Record(BillDocument bill, Boolean enabled, String parentNumber) {
    }

    record Existing(long id, Long parentId, boolean enabled, Map<String, Object> values) {
    }

    record Input(BillDraft data, String number, Long parentId) {
    }

    /** 初始化比较使用补齐默认值后可维护的单头字段，不携带受限值。 */
    record Preview(Map<String, Object> values, List<String> skipped) {
    }

    Session open(String objectKey, int version, long expectedOrgId, Purpose purpose);

    interface Session {
        BillDescriptor definition();

        boolean automaticNumber();

        BillFieldAccess fields();

        List<Record> export(Query query, Set<String> selected, int limit);

        /** 引用按有效编码转换。同行过滤和引用属性由正常新增命令继续复核。 */
        Map<String, String> references(String fieldId, Set<String> numbers);

        /** 只给出当前可维护且在列表可见的资料，包括比较所需的可写字段。 */
        Map<String, Existing> existing(Set<String> numbers);

        Preview preview(Input input);

        long create(Input input);
    }
}
