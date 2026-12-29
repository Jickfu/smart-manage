package sm.domain.sys.development.billdesign.contract;

/** 代码单据显式提供新增前的无写入校验。必须与创建草稿复用业务权限、输入处理和数据范围校验。 */
public interface CodeBillPreparation extends CodeBillOperations {
    BillPreparation prepareDraft(BillDraft draft);
}
