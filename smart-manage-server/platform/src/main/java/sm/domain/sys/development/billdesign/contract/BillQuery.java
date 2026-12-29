package sm.domain.sys.development.billdesign.contract;

/** 按单头分页。可指定完整单号，不接受调用方提供的表达式或物理字段。 */
public record BillQuery(int pageNum, int pageSize, String number) {
}
