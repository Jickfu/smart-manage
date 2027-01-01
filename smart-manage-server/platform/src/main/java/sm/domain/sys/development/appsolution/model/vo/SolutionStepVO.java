package sm.domain.sys.development.appsolution.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.contract.BillEvolution;

@Schema(description = "方案成员安装明细")
public record SolutionStepVO(
        @Schema(description = "成员类型 BILL 设计对象、RULE 转换规则、FLOW 流程、REPORT 报表或 HOME 首页") String kind,
        @Schema(description = "成员稳定编码") String key,
        @Schema(description = "成员名称") String name,
        @Schema(description = "计划操作 CREATE 新增、UPDATE 升级、KEEP 沿用、REVIEW 流程待核准") String action,
        @Schema(description = "来源发布版本") int sourceVersion,
        @Schema(description = "目标原发布版本，首次为0") int previousVersion,
        @Schema(description = "预计目标发布版本，流程待核准时为0") int version,
        @Schema(description = "预检结果及依赖") List<String> changes,
        @Schema(description = "设计对象种类 BILL 单据或 MASTER_DATA 基础资料，其他成员和历史执行记录为空") String objectKind,
        @Schema(description = "来源单据发布定义摘要，用于核验后续升级路径") String sourceDigest,
        @Schema(description = "单据迁移核对结果，不含数据样本") BillEvolution evolution) {
    public SolutionStepVO(String kind, String key, String name, String action, int sourceVersion, int previousVersion, int version, List<String> changes, String objectKind) {
        this(kind, key, name, action, sourceVersion, previousVersion, version, changes, objectKind, null, null);
    }
}
