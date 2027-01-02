package sm.domain.sys.development.billdesign.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.contract.BillEvolution;

@Schema(description = "设计器对象操作参数")
public record BillDesignForm(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "保存、发布和预检采用的草稿版本") Integer version,
        @Schema(description = "保存时提交的单据设计") BillDefinitionForm definition,
        @Schema(description = "首次保存时所属的应用开发分组") Long workspaceGroupId,
        @Schema(description = "当前草稿的存量数据处理声明") List<BillEvolution.Fill> fills,
        @Schema(description = "本次预检摘要") String fingerprint,
        @Schema(description = "发布请求号") String requestId,
        @Schema(description = "编辑器可完整读写的最高设计格式号") Integer supportedSchemaVersion) {
    public BillDesignForm(String objectKey, Integer version, BillDefinitionForm definition, Long workspaceGroupId, List<BillEvolution.Fill> fills, String fingerprint, String requestId) {
        this(objectKey, version, definition, workspaceGroupId, fills, fingerprint, requestId, null);
    }

    public BillDesignForm(String objectKey, Integer version, BillDefinitionForm definition, Long workspaceGroupId) {
        this(objectKey, version, definition, workspaceGroupId, null, null, null);
    }

    public BillDesignForm(String objectKey, Integer version, BillDefinitionForm definition) {
        this(objectKey, version, definition, null);
    }
}
