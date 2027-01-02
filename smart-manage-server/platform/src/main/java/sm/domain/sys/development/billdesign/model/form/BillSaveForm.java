package sm.domain.sys.development.billdesign.model.form;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "单据保存与提交命令")
public record BillSaveForm(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "页面所用的发布版本") Integer publishedVersion,
        @Schema(description = "编辑时所在组织，防止跨窗口切换组织后误写") Long expectedOrgId,
        @Schema(description = "ID") Long id,
        @Schema(description = "单据版本，修改时必传") Integer version,
        @Schema(description = "业务日期") LocalDate bizDate,
        @Schema(description = "业务字段键到字符串、布尔值或空值的映射") Map<String, Object> values,
        @Schema(description = "分录键到全量有序明细行的映射") Map<String, List<Row>> entries,
        @Schema(description = "新增或审批提交请求标识，重试保持不变") UUID requestId,
        // 只在有值时参与序列化，保证普通单据升级前后的审批重试指纹一致。
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "基础资料编码，保存后不可修改") String number,
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "树形基础资料上级标识，根节点为空") Long parentId,
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "整单附件ID，省略保留，空列表清空选择") List<Long> attachmentIds,
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "临时附件ID到本人上传会话的映射") Map<Long, String> attachmentUploadSessions) {
    public BillSaveForm(String objectKey, Integer publishedVersion, Long expectedOrgId, Long id, Integer version, LocalDate bizDate, Map<String, Object> values, Map<String, List<Row>> entries, UUID requestId, String number, Long parentId) {
        this(objectKey, publishedVersion, expectedOrgId, id, version, bizDate, values, entries, requestId, number, parentId, null, null);
    }

    public BillSaveForm(String objectKey, Integer publishedVersion, Long expectedOrgId, Long id, Integer version, LocalDate bizDate, Map<String, Object> values, Map<String, List<Row>> entries, UUID requestId) {
        this(objectKey, publishedVersion, expectedOrgId, id, version, bizDate, values, entries, requestId, null, null);
    }

    public BillSaveForm withData(Map<String, Object> fields, Map<String, List<Row>> rows) {
        return new BillSaveForm(objectKey, publishedVersion, expectedOrgId, id, version, bizDate, fields, rows, requestId, number, parentId, attachmentIds, attachmentUploadSessions);
    }

    public BillSaveForm(String objectKey, Integer publishedVersion, Long expectedOrgId, Long id, Integer version, LocalDate bizDate, Map<String, Object> values, Map<String, List<Row>> entries) {
        this(objectKey, publishedVersion, expectedOrgId, id, version, bizDate, values, entries, null);
    }
    @Schema(description = "单据分录写入项")
    public record Row(
            @Schema(description = "ID") Long id,
            @Schema(description = "业务字段键到字符串、布尔值或空值的映射") Map<String, Object> values,
            @JsonIgnore @Schema(hidden = true, description = "仅供内部建单回执识别的临时行键") String temporaryKey,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "新增分录行在本次编辑中的临时标识") String clientKey,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "已有父分录行ID") Long parentRowId,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "新增父分录行的临时标识") String parentRowKey) {
        public Row(Long id, Map<String, Object> values, String temporaryKey) {
            this(id, values, temporaryKey, null, null, null);
        }

        public Row(Long id, Map<String, Object> values) {
            this(id, values, null);
        }

        /** 分录补默认值、联动后仍保留原行身份，不能按内容或最终行序反推。 */
        public Row withValues(Map<String, Object> prepared) {
            return new Row(id, prepared, temporaryKey, clientKey, parentRowId, parentRowKey);
        }
    }
}
