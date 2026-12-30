package sm.domain.sys.development.billconversion.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "保存转换规则草稿")
public record ConversionSaveForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "修改时的草稿版本") Integer version,
        @Schema(description = "唯一规则编码") String number,
        @Schema(description = "规则名称") String name,
        @Schema(description = "规则草稿") ConversionRuleForm rule,
        @Schema(description = "首次保存时所属的应用开发分组") Long workspaceGroupId) {

    public ConversionSaveForm(Long id, Integer version, String number, String name, ConversionRuleForm rule) {
        this(id, version, number, name, rule, null);
    }
}
