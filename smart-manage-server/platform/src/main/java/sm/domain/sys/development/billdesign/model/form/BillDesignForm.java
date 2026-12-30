package sm.domain.sys.development.billdesign.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "设计器对象操作参数")
public record BillDesignForm(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "保存、发布和预检采用的草稿版本") Integer version,
        @Schema(description = "保存时提交的单据设计") BillDefinitionForm definition,
        @Schema(description = "首次保存时所属的应用开发分组") Long workspaceGroupId) {

    public BillDesignForm(String objectKey, Integer version, BillDefinitionForm definition) {
        this(objectKey, version, definition, null);
    }
}
