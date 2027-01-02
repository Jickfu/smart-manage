package sm.domain.sys.development.billdesign.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "已发布资料的维护树或单据引用选择视图")
public record BillTreeForm(
        @Schema(description = "当前页面业务对象键") String objectKey,
        @Schema(description = "当前页面发布版本") Integer publishedVersion,
        @Schema(description = "引用字段标识，维护资料时不传") String fieldId,
        @Schema(description = "由列表查询条件发起时传 true") Boolean list,
        @Schema(description = "引用筛选来源，与同一选择框的候选表共用") Object filterValue) {
    public BillTreeForm(String objectKey, Integer publishedVersion, String fieldId, Boolean list) {
        this(objectKey, publishedVersion, fieldId, list, null);
    }
}
