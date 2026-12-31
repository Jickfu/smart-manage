package sm.domain.sys.development.billdesign.contract;

import java.util.List;

/** 只接受引用声明公开的属性。ids 为 null 时不限制标识，空集合表示没有任何候选。 */
public record BillReferenceQuery(int pageNum, int pageSize, String keyword, List<Long> ids,
        String attribute, String operator, String expected) {
    /** 由服务端调用路径决定，不能由表单传入。 */
    public enum Purpose {
        SELECT, HISTORY, VALIDATE, RETAIN
    }

    public BillReferenceQuery {
        ids = ids == null ? null : List.copyOf(ids);
        keyword = keyword == null ? "" : keyword.strip();
    }

    /** 直接按 ID 批量回显时结果一定在一页内，无须额外查询总数。 */
    public boolean coversIds() {
        return ids != null && pageNum == 1 && ids.size() <= pageSize;
    }

    /** 批量校验时每个来源行可以有不同的期望值，比较规则与候选查询保持一致。 */
    public static boolean matches(String actual, String operator, String expected) {
        if (actual == null || expected == null) {
            return false;
        }
        return switch (operator) {
            case "EQ" -> actual.equals(expected);
            case "PREFIX" -> actual.startsWith(expected);
            case "CONTAINS" -> actual.contains(expected);
            default -> throw new IllegalArgumentException("未知的引用比较方式");
        };
    }
}
