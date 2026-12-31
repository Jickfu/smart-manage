package sm.domain.sys.development.billdesign.contract;

/**
 * 强类型标准资料只提供引用能力，原模块继续维护业务表、功能权限和数据范围。
 * 用 BillDefinition 和 BillField 声明公开标量属性，未标注字段不参与投影。
 */
public interface CodeMasterDataProvider extends CodeBillProvider {
    enum Scope {
        ORGANIZATION, GLOBAL
    }

    Scope scope();

    /**
     * 在当前调用方事务中按实际授权和使用组织过滤。SELECT、VALIDATE 仅返回启用项，
     * HISTORY、RETAIN 可返回停用项。VALIDATE、RETAIN 时应锁定目标防止并发失效。
     * 停用项需设置 Item.disabled，名称和编码仍为原值。仅返回 ref 选取的属性，不能直接拼接客户端的属性标识。
     */
    BillReferencePage references(BillObjectRef ref, BillReferenceQuery query, BillReferenceQuery.Purpose purpose);
}
