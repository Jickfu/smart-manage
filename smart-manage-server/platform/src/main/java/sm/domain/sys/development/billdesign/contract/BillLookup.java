package sm.domain.sys.development.billdesign.contract;

import java.util.Map;

/** 一种单据的联查结果。仅包含当前可见的记录，编辑入口由单据提供方按照已有单据判断。 */
public record BillLookup(String name, Map<Long, Item> items) {
    public BillLookup {
        items = Map.copyOf(items);
    }

    public record Item(String number, boolean editable) {
    }
}
