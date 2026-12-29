package sm.domain.sys.development.billdesign.contract;

/**
 * 显式登记为引用目标。所属模块在调用方事务中复核列表与详情权限，按组织和数据范围分页。
 * 只允许按已校验的单头属性投影和过滤，不得将字段标识直接用作数据库列名。
 */
public interface CodeBillReferences extends CodeBillOperations {
    BillReferencePage references(BillObjectRef ref, BillReferenceQuery query);
}
