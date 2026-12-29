package sm.domain.sys.development.billdesign.contract;

import java.util.List;

/** 只接收候选筛选所需的值。类别、过滤条件、可见范围来自目标字段与当前用户。 */
public record BillConstantQuery(int pageNum, int pageSize, String keyword, Object filterValue, List<Long> ids) {
    public BillConstantQuery {
        ids = ids == null ? null : List.copyOf(ids);
    }
}
