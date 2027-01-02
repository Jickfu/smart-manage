package sm.domain.sys.development.billdesign.model.vo;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.base.attachment.contract.AttachmentReference;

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
        @Schema(description = "树形基础资料上级标识") Long parentId,
        @Schema(description = "当前单据或指定审批轮次的整单附件") List<AttachmentReference> attachments,
        @Schema(description = "当前选材中已经留档的附件ID") List<Long> retainedAttachmentIds,
        @Schema(description = "受来源保护的只读字段标识") List<String> lockedFields,
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "当前行允许的保存、提交、删除与下推入口，空列表表示只读") List<String> rowActions) {
    public BillRecordVO(Long id, Integer version, String number, LocalDate bizDate, String billStatus, Map<String, Object> values, Map<String, List<Row>> entries, Map<String, String> labels, Long currentInstanceId, Boolean enabled, Long parentId) {
        this(id, version, number, bizDate, billStatus, values, entries, labels, currentInstanceId, enabled, parentId, null, null, null, null);
    }

    public BillRecordVO(Long id, Integer version, String number, LocalDate bizDate, String billStatus, Map<String, Object> values, Map<String, List<Row>> entries, Map<String, String> labels, Long currentInstanceId) {
        this(id, version, number, bizDate, billStatus, values, entries, labels, currentInstanceId, null, null);
    }

    public BillRecordVO withLabels(Map<String, List<Row>> rows, Map<String, String> names) {
        return new BillRecordVO(id, version, number, bizDate, billStatus, values, rows, names, currentInstanceId, enabled, parentId, attachments, retainedAttachmentIds, lockedFields, rowActions);
    }

    public BillRecordVO withLockedFields(List<String> fields) {
        return new BillRecordVO(id, version, number, bizDate, billStatus, values, entries, labels, currentInstanceId, enabled, parentId, attachments, retainedAttachmentIds, fields, rowActions);
    }

    public BillRecordVO withRowActions(List<String> actions) {
        return new BillRecordVO(id, version, number, bizDate, billStatus, values, entries, labels, currentInstanceId, enabled, parentId, attachments, retainedAttachmentIds, lockedFields, actions);
    }

    public BillRecordVO withAttachments(List<AttachmentReference> selected, List<Long> retained) {
        return new BillRecordVO(id, version, number, bizDate, billStatus, values, entries, labels, currentInstanceId, enabled, parentId, selected, retained, lockedFields, rowActions);
    }

    public BillRecordVO withCurrentInstance(Long instanceId) {
        return new BillRecordVO(id, version, number, bizDate, billStatus, values, entries, labels, instanceId, enabled, parentId, attachments, retainedAttachmentIds, lockedFields, rowActions);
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
            @Schema(description = "引用字段键与显示名的映射") Map<String, String> labels,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "所属父分录行ID") Long parentRowId) {
        public Row(Long id, Map<String, Object> values, Map<String, String> labels) {
            this(id, values, labels, null);
        }

        public Row(Long id, Map<String, Object> values) {
            this(id, values, Map.of());
        }
    }
}
