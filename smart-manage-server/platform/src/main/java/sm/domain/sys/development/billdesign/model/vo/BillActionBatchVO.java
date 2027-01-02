package sm.domain.sys.development.billdesign.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.system.aop.log.BizLogOutcome;

@Schema(description = "批量操作结果，逐单方式允许部分失败")
public record BillActionBatchVO(
        @Schema(description = "按请求顺序返回的逐单结果") List<BillActionResultVO> records) implements BizLogOutcome {
    @Override
    public boolean logSuccessful() {
        return records.stream().allMatch(BillActionResultVO::success);
    }

    @Override
    public String logReference() {
        return records.getFirst().executionId();
    }
}
