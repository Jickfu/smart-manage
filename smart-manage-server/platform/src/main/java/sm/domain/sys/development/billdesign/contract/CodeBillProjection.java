package sm.domain.sys.development.billdesign.contract;

import java.util.List;

/** 代码单据的批量查询只在当前用户事务中执行。提供方负责按组织和自身的数据范围裁剪整批来源。 */
public interface CodeBillProjection extends CodeBillOperations {
    List<BillDocument> project(BillProjection.Range range);
}
