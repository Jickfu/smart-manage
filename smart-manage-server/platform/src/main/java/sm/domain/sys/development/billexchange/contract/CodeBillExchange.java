package sm.domain.sys.development.billexchange.contract;

import java.util.List;

import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/**
 * 已接入业务对象网关的代码模块按需声明批量交换权限。由业务模块复核登录身份与操作授权，
 * 网关继续负责每张单据的读写范围。仅登记对象定义不会自动开放批量操作。
 */
public interface CodeBillExchange {
    String objectKey();

    void requireImport();

    void requireExport();

    /** 导入和回导格式导出共用列清单。同时开放导出的提供方可在此按任一操作权限核验。 */
    default void requireTemplateColumns() {
        requireImport();
    }

    /** 批量读取仍由业务提供方施加行范围，ids 为空引用时查询全部可见记录。 */
    default List<BillDocument> exportDocuments(List<Long> ids, int limit) {
        throw new BizException(ResultEnum.PERMISSION_ERROR, "该业务单据未开放通用导出");
    }
}
