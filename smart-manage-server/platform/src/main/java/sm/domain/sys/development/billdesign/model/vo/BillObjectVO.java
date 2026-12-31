package sm.domain.sys.development.billdesign.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.MasterDataSpec;

@Schema(description = "已登记的业务对象目录项")
public record BillObjectVO(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "对象名称") String name,
        @Schema(description = "领域编码") String domain,
        @Schema(description = "领域名称") String domainName,
        @Schema(description = "应用编码") String app,
        @Schema(description = "应用名称") String appName,
        @Schema(description = "有效定义版本") int version,
        @Schema(description = "定义来源，代码或已发布设计") String definitionSource,
        @Schema(description = "下推时能否返回必需的行回执") boolean supportsPushReceipt,
        @Schema(description = "对象声明的跨单据操作") List<BillDescriptor.Operation> operations,
        @Schema(description = "对象种类，单据 BILL 或基础资料 MASTER_DATA") String objectKind,
        @Schema(description = "已发布资料的结构和使用范围") MasterDataSpec masterData) {
}
