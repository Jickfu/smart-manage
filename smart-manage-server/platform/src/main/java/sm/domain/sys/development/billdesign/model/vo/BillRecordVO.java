package sm.domain.sys.development.billdesign.model.vo;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "单据业务数据")
public record BillRecordVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "单据版本，修改时必传") Integer version,
        @Schema(description = "单据编号") String number,
        @Schema(description = "业务日期") LocalDate bizDate,
        @Schema(description = "单据状态，A暂存、B已提交、C已审核") String billStatus,
        @Schema(description = "业务字段键到字符串、布尔值或空值的映射") Map<String, Object> values,
        @Schema(description = "分录键到全量有序明细行的映射") Map<String, List<Row>> entries,
        @Schema(description = "引用字段键与显示名的映射") Map<String, String> labels,
        @Schema(description = "最近一次审批实例标识") Long currentInstanceId,
        @Schema(description = "基础资料启用状态") Boolean enabled,
        @Schema(description = "树形基础资料上级标识") Long parentId) {
    public BillRecordVO(Long id, Integer version, String number, LocalDate bizDate, String billStatus, Map<String, Object> values, Map<String, List<Row>> entries, Map<String, String> labels, Long currentInstanceId) {
        this(id, version, number, bizDate, billStatus, values, entries, labels, currentInstanceId, null, null);
    }

    public BillRecordVO withLabels(Map<String, List<Row>> rows, Map<String, String> names) {
        return new BillRecordVO(id, version, number, bizDate, billStatus, values, rows, names, currentInstanceId, enabled, parentId);
    }

    public BillRecordVO(Long id, Integer version, String number, LocalDate bizDate, String billStatus, Map<String, Object> values, Map<String, List<Row>> entries, Map<String, String> labels) {
        this(id, version, number, bizDate, billStatus, values, entries, labels, null);
    }

    public BillRecordVO(Long id, Integer version, String number, LocalDate bizDate, String billStatus, Map<String, Object> values, Map<String, List<Row>> entries) {
        this(id, version, number, bizDate, billStatus, values, entries, Map.of());
    }
    @Schema(description = "单据明细数据")
    public record Row(
            @Schema(description = "ID") Long id,
            @Schema(description = "业务字段键到字符串、布尔值或空值的映射") Map<String, Object> values,
            @Schema(description = "引用字段键与显示名的映射") Map<String, String> labels) {
        public Row(Long id, Map<String, Object> values) {
            this(id, values, Map.of());
        }
    }
}
