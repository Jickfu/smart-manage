package sm.domain.sys.development.billdesign.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.contract.BillEvolution;

/** 单发回执不包含业务单号、字段值或实际执行语句。 */
@Schema(description = "单据独立发布的执行回执")
public record BillPublicationVO(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "发布请求号") String requestId,
        @Schema(description = "执行前的正式版本，零为尚未发布") int previousVersion,
        @Schema(description = "本次执行结束时的正式版本") int publishedVersion,
        @Schema(description = "执行状态，区分执行前拒绝、已回滚和已提交") String status,
        @Schema(description = "执行结果或失败原因") String message,
        @Schema(description = "移除样例和回填值后的变更计划，预检前拒绝时为空") BillEvolution evolution) {
}
